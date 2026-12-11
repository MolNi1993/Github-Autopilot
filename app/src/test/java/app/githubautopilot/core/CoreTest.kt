package app.githubautopilot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun open(entries: Map<String, ByteArray>): ZipBundle = ZipAnalyzer.open(TestZips.write(tmp.newFile(), entries))
    private fun text(value: String) = value.toByteArray()

    @Test fun repoName_isNormalisedLikeOnGitHub() {
        assertEquals("Simple-PDF-Merger", Rules.normalizeRepoName("  Simple PDF Merger "))
        assertEquals("TXT-to-PDF-batch-converter", Rules.normalizeRepoName("TXT → PDF batch converter".replace("→ PDF", "to PDF")))
        assertEquals("a-b", Rules.normalizeRepoName("a → b"))
        assertTrue(Rules.isValidRepoName("my.repo_1-x"))
        assertFalse(Rules.isValidRepoName(""))
        assertFalse(Rules.isValidRepoName(".."))
        assertFalse(Rules.isValidRepoName("has space"))
        assertFalse(Rules.isValidRepoName("name.git"))
    }

    @Test fun topics_areSplitCleanedAndChecked() {
        assertEquals(listOf("android", "pdf-tools", "kotlin"), Rules.parseTopics("Android  #pdf-tools,kotlin;android\n"))
        assertTrue(Rules.isValidTopic("jetpack-compose"))
        assertFalse(Rules.isValidTopic("-leading"))
        assertFalse(Rules.isValidTopic("with_underscore"))
        assertFalse(Rules.isValidTopic("a".repeat(51)))
    }

    @Test fun tags_followGitRules() {
        assertTrue(Rules.isValidTag("v1.0"))
        assertTrue(Rules.isValidTag("release/2026-12"))
        assertFalse(Rules.isValidTag("v 1.0"))
        assertFalse(Rules.isValidTag("v1..0"))
        assertFalse(Rules.isValidTag("-v1"))
        assertFalse(Rules.isValidTag("v1.lock"))
        assertFalse(Rules.isValidTag("v1:0"))
        assertFalse(Rules.isValidTag(""))
    }

    @Test fun manifest_acceptsAliasesAndNulls() {
        val m = ManifestParser.parse(
            """{"repo":{"name":"My App","private":true,"description":null,"wiki":false,"if_exists":"update","topics":"one two"},
               "release":{"tag_name":"v2","name":"Two","notes":"line1\nline2","latest":"false","prerelease":true}}""",
        )
        assertEquals("My-App", m.repo.name)
        assertTrue(m.repo.private)
        assertEquals("", m.repo.description)
        assertFalse(m.repo.hasWiki)
        assertTrue(m.repo.hasIssues)
        assertTrue(m.repo.updateIfExists)
        assertEquals(listOf("one", "two"), m.topics)
        assertEquals("v2", m.release.tag)
        assertEquals("Two", m.release.title)
        assertEquals("line1\nline2", m.release.body)
        assertFalse(m.release.makeLatest)
        assertTrue(m.release.prerelease)
    }

    @Test fun structuredZip_insideWrappingFolder() {
        open(
            linkedMapOf(
                "My App release/autopilot.json" to text("""{"repository":{"name":"x"},"release":{"tag":"v1","body_file":"notes/EN.md"}}"""),
                "My App release/notes/EN.md" to text("\uFEFFHello\r\nWorld\r\n"),
                "My App release/repo/README.md" to text("# x"),
                "My App release/repo/src/a.kt" to text("a"),
                "My App release/repo/.git/config" to text("secret"),
                "My App release/repo/.DS_Store" to text("junk"),
                "My App release/release/app.apk" to text("apk"),
                "My App release/release/sub/ignored.bin" to text("x"),
                "My App release/release/My App (1).apk" to text("apk2"),
                "__MACOSX/._x" to text("junk"),
                "My App release/../evil.txt" to text("evil"),
            ),
        ).use { b ->
            assertTrue(b.structured)
            assertEquals(listOf("README.md", "src/a.kt"), b.repoFiles.map { it.path })
            assertEquals(listOf("app.apk", "My App (1).apk"), b.assets.map { it.name })
            assertEquals("Hello\nWorld", b.manifest!!.release.body)
            val codes = b.warnings.map { it.code }.toSet()
            assertTrue(WarnCode.GIT_DIR_SKIPPED in codes)
            assertTrue(WarnCode.JUNK_SKIPPED in codes)
            assertTrue(WarnCode.UNSAFE_PATH_SKIPPED in codes)
            assertTrue(WarnCode.ASSET_SUBFOLDER_IGNORED in codes)
            assertTrue(b.warnings.contains(Warn(WarnCode.ASSET_NAME_CHANGED, "My App (1).apk")))
            assertFalse(WarnCode.NO_MANIFEST in codes)
            assertTrue(b.blocking.isEmpty())
            assertEquals("# x", b.open(b.repoFiles[0].entryName).use { it.readBytes().toString(Charsets.UTF_8) })
        }
    }

    @Test fun plainZip_becomesRepositoryContent() {
        open(linkedMapOf("project/README.md" to text("r"), "project/gradlew" to text("g"), "project/app/build.sh" to text("s"), "project/a/b/c.txt" to text("c"))).use { b ->
            assertFalse(b.structured)
            assertNull(b.manifest)
            assertEquals(listOf("README.md", "gradlew", "app/build.sh", "a/b/c.txt"), b.repoFiles.map { it.path })
            assertTrue(b.repoFiles[1].executable)
            assertTrue(b.repoFiles[2].executable)
            assertFalse(b.repoFiles[0].executable)
            assertTrue(b.assets.isEmpty())
            assertTrue(b.warnings.contains(Warn(WarnCode.NO_MANIFEST)))
        }
    }

    @Test fun brokenManifest_isReportedButZipStaysUsable() {
        open(linkedMapOf("autopilot.json" to text("{ not json"), "repo/a.txt" to text("a"), "release/x.zip" to text("z"), ".github/x" to text("x"))).use { b ->
            assertNull(b.manifest)
            assertTrue(b.structured)
            assertEquals(1, b.repoFiles.size)
            assertEquals(1, b.assets.size)
            assertNotNull(b.warnings.firstOrNull { it.code == WarnCode.MANIFEST_INVALID })
            assertNotNull(b.warnings.firstOrNull { it.code == WarnCode.NO_README })
        }
    }

    @Test fun workflowFilesAndDefaultNotes() {
        open(
            linkedMapOf(
                "autopilot.json" to text("""{"repository":{"name":"x"},"release":{"tag":"v1"}}"""),
                "RELEASE_NOTES.md" to text("Notes"),
                "repo/readme.txt" to text("r"),
                "repo/.github/workflows/ci.yml" to text("on: push"),
            ),
        ).use { b ->
            assertTrue(b.hasWorkflowFiles)
            assertEquals("Notes", b.manifest!!.release.body)
            assertNotNull(b.warnings.firstOrNull { it.code == WarnCode.WORKFLOW_FILES })
            assertNull(b.warnings.firstOrNull { it.code == WarnCode.NO_README })
        }
    }

    @Test fun plainText_detection() {
        assertTrue(Pipeline.isPlainText("hello äöü 中文\r\n".toByteArray()))
        assertFalse(Pipeline.isPlainText(ByteArray(0)))
        assertFalse(Pipeline.isPlainText(byteArrayOf(0x41, 0, 0x42)))
        assertFalse(Pipeline.isPlainText(byteArrayOf(0xC3.toByte(), 0x28)))
        assertFalse(Pipeline.isPlainText(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41, 0x00)))
    }

    @Test fun gitChecksum_matchesGit() {
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", Pipeline.gitBlobSha(ByteArray(0)))
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", Pipeline.gitBlobSha("hello\n".toByteArray()))
    }

    @Test fun progress_percentAndRemainingTime() {
        var now = 0L
        val t = ProgressTracker { now }
        t.start(1000)
        assertEquals(0, t.snapshot().percent)
        assertNull(t.snapshot().remainingMs)
        now = 10_000
        t.add(250)
        val s = t.snapshot()
        assertEquals(25, s.percent)
        assertEquals(10_000L, s.elapsedMs)
        assertEquals(30_000L, s.remainingMs)
        t.replan(3000) // the plan grows: the bar must not jump back
        assertEquals(25, t.snapshot().percent)
        val mark = t.mark()
        t.add(500)
        t.resetTo(mark)
        assertEquals(mark, t.mark())
        now = 20_000
        t.finish()
        assertEquals(ProgressTracker.Snapshot(100, 20_000, 0), t.snapshot())
        assertEquals("01:05", ProgressTracker.formatDuration(65_000))
        assertEquals("1:01:01", ProgressTracker.formatDuration(3_661_000))
    }

    @Test fun errorTexts_areReadable() {
        val r = ApiResponse(422, """{"message":"Validation Failed","errors":[{"resource":"Release","code":"already_exists","field":"tag_name"},{"message":"custom"}]}""", okhttp3.Headers.headersOf())
        assertEquals("HTTP 422: Validation Failed – Release tag_name already_exists; custom", GitHubApi.describe(r))
        assertEquals("HTTP 502", GitHubApi.describe(ApiResponse(502, "<html>bad</html>", okhttp3.Headers.headersOf())))
        assertEquals("a%20b/c%2B", GitHubApi.encode("a b/c+", keepSlash = true))
    }

    @Test fun streamedBase64Body_isExact() {
        for (size in listOf(0, 1, 2, 3, 4, 49_151, 49_152, 49_153, 150_000)) {
            val bytes = TestZips.random(size, size.toLong())
            var reported = 0L
            val body = Base64JsonBody(size.toLong(), { bytes.inputStream() }) { reported += it }
            val buffer = okio.Buffer()
            body.writeTo(buffer)
            assertEquals(body.contentLength(), buffer.size)
            val json = org.json.JSONObject(buffer.readUtf8())
            assertEquals("base64", json.getString("encoding"))
            assertTrue(bytes.contentEquals(java.util.Base64.getDecoder().decode(json.getString("content"))))
            assertEquals(size.toLong(), reported)
        }
    }
}
