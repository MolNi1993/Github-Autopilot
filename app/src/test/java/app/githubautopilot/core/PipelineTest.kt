package app.githubautopilot.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PipelineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val fake = FakeGitHub()
    private val env = FakeEnv()
    private val listener = RecordingListener()

    @After fun tearDown() = fake.stop()

    private val manifest = """
        {
          "autopilot": 1,
          "repository": {
            "name": "Sample App",
            "description": "A sample project used by the tests",
            "homepage": "https://example.org",
            "visibility": "public",
            "has_wiki": false,
            "has_discussions": true
          },
          "topics": ["android", "kotlin", "Sample-App"],
          "commit": { "message": "Version 1.0", "executable": ["tools/run"] },
          "release": { "tag": "v1.0", "title": "Sample App 1.0", "body_file": "RELEASE_NOTES.md" }
        }
    """.trimIndent()

    /** More than 100 files of every awkward kind. */
    private fun repoFiles(): LinkedHashMap<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        files["README.md"] = "# Sample\n\nHello – with umlauts äöü and 中文.\n".toByteArray()
        files["LICENSE"] = "MIT\n".toByteArray()
        files["gradlew"] = "#!/bin/sh\necho hi\n".toByteArray()
        files["tools/run"] = "#!/bin/sh\n".toByteArray()
        files["windows/crlf.bat"] = "@echo off\r\necho hi\r\n".toByteArray()
        files["docs/bom.txt"] = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "with bom\n".toByteArray()
        files["docs/übersicht/Über uns.md"] = "Ünïcödé path\n".toByteArray()
        files["empty/.gitkeep"] = ByteArray(0)
        files["empty/also-empty.txt"] = ByteArray(0)
        files["assets/logo.png"] = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 1, 2, 3) + TestZips.random(5000, 1)
        files["assets/latin1.txt"] = byteArrayOf(0x47, 0x72, 0xFC.toByte(), 0xDF.toByte(), 0x65) // not UTF-8
        files["assets/big.txt"] = ("0123456789abcdef".repeat(4096) + "\n").repeat(10).toByteArray() // > 512 KiB of text
        files["gradle/wrapper/gradle-wrapper.jar"] = TestZips.random(40_000, 2)
        for (i in 1..140) files["app/src/main/java/demo/File$i.kt"] = "package demo\n\nval value$i = $i\n".toByteArray()
        return files
    }

    private fun zip(files: Map<String, ByteArray> = repoFiles(), manifestText: String? = manifest): ZipBundle {
        val entries = LinkedHashMap<String, ByteArray>()
        if (manifestText != null) entries["autopilot.json"] = manifestText.toByteArray()
        entries["RELEASE_NOTES.md"] = "## New\r\n\r\n- first release\r\n".toByteArray()
        for ((path, bytes) in files) entries["repo/$path"] = bytes
        entries["release/Sample-App-v1.0.apk"] = TestZips.random(300_000, 3)
        entries["release/Sample-App-v1.0-source.zip"] = TestZips.random(120_000, 4)
        return ZipAnalyzer.open(TestZips.write(tmp.newFile(), entries))
    }

    private fun planOf(bundle: ZipBundle, change: (Plan) -> Plan = { it }): Plan {
        val m = bundle.manifest!!
        return change(Plan(repo = m.repo, topics = m.topics, commitMessage = m.commitMessage, release = m.release))
    }

    private fun pipeline(bundle: ZipBundle, plan: Plan, state: PipelineState = PipelineState(), tracker: ProgressTracker = ProgressTracker(env::now)): Pipeline {
        val api = GitHubApi(GitHubApi.defaultClient(), fake.token, env, apiBase = fake.baseUrl, writePauseMs = 1000)
        return Pipeline(api, bundle, plan, state, env, tracker, listener)
    }

    private fun assertRepoMatches(repo: FakeGitHub.Repo, files: Map<String, ByteArray>) {
        val head = repo.refs["heads/main"]!!
        val tree = repo.trees[repo.commits[head]!!.tree]!!
        assertEquals(files.keys.toSortedSet(), tree.keys.toSortedSet())
        for ((path, bytes) in files) {
            val sha = tree[path]!!.second
            assertEquals("checksum of $path", Pipeline.gitBlobSha(bytes), sha)
            assertArrayEquals("content of $path", bytes, repo.blobs[sha])
        }
    }

    @Test fun freshRepository_runsAllFourParts() {
        val files = repoFiles()
        zip(files).use { bundle ->
            assertTrue(bundle.structured)
            assertEquals(153, bundle.repoFiles.size)
            val tracker = ProgressTracker(env::now)
            val result = pipeline(bundle, planOf(bundle), tracker = tracker).run()

            val repo = fake.repos["octo-test/sample-app"]!!
            // A: repository page
            assertEquals("Sample-App", repo.name)
            assertEquals("A sample project used by the tests", repo.description)
            assertEquals("https://example.org", repo.homepage)
            assertFalse(repo.private)
            assertFalse(repo.hasWiki)
            assertTrue(repo.hasDiscussions)
            // B: every file identical, one clean root commit
            assertRepoMatches(repo, files)
            val head = repo.commits[repo.refs["heads/main"]!!]!!
            assertTrue(head.parents.isEmpty())
            assertEquals("Version 1.0", head.message)
            assertEquals(1, repo.forcedUpdates)
            val tree = repo.trees[head.tree]!!
            assertEquals("100755", tree["gradlew"]!!.first)
            assertEquals("100755", tree["tools/run"]!!.first)
            assertEquals("100644", tree["README.md"]!!.first)
            // Only files that cannot travel as text need a request of their own.
            assertEquals(5, fake.count("POST /repos/octo-test/Sample-App/git/blobs"))
            assertEquals(1, fake.count("POST /repos/octo-test/Sample-App/git/trees"))
            // C: topics
            assertEquals(listOf("android", "kotlin", "sample-app"), repo.topics)
            // D: release
            val release = repo.releases.single()
            assertEquals("v1.0", release.tag)
            assertEquals("Sample App 1.0", release.name)
            assertEquals("## New\n\n- first release", release.body)
            assertFalse(release.draft)
            assertEquals("true", release.makeLatest)
            assertEquals("main", release.target)
            assertEquals(listOf("Sample-App-v1.0.apk", "Sample-App-v1.0-source.zip"), release.assets.map { it.name })
            assertArrayEquals(TestZips.random(300_000, 3), release.assets[0].bytes)
            assertArrayEquals(TestZips.random(120_000, 4), release.assets[1].bytes)

            assertEquals("https://github.example/octo-test/Sample-App", result.repoUrl)
            assertEquals("https://github.example/octo-test/Sample-App/releases/tag/v1.0", result.releaseUrl)
            assertEquals(153, result.filesUploaded)
            assertEquals(2, result.assetsUploaded)
            assertEquals(StepStatus.DONE, listener.steps[StepId.RELEASE])
            assertEquals(100, tracker.snapshot().percent)
            // The pause between writing requests was kept.
            assertTrue("slept ${env.slept}", env.slept >= 10_000)
            assertTrue(env.lines.none { it.contains(fake.token) })
        }
    }

    @Test fun existingRepository_stopsBeforeAnyChange() {
        fake.addRepo("octo-test", "Sample-App", mapOf("old.txt" to "old".toByteArray()))
        zip().use { bundle ->
            try {
                pipeline(bundle, planOf(bundle)).run()
                fail("expected failure")
            } catch (e: PipelineException) {
                assertEquals(ErrCode.REPO_EXISTS, e.code)
            }
            assertEquals(0, fake.count("POST"))
            assertEquals(0, fake.count("PATCH"))
            assertEquals(0, fake.count("PUT"))
            assertEquals(StepStatus.FAILED, listener.steps[StepId.PREFLIGHT])
        }
    }

    @Test fun updateMode_putsOneCommitOnTopAndSkipsKnownFiles() {
        val files = repoFiles()
        val old = fake.addRepo(
            "octo-test", "Sample-App",
            mapOf("README.md" to "old readme".toByteArray(), "LICENSE" to files["LICENSE"]!!, "assets/logo.png" to files["assets/logo.png"]!!, "gone.txt" to "x".toByteArray()),
        )
        val oldHead = old.refs["heads/main"]!!
        zip(files).use { bundle ->
            val plan = planOf(bundle) { it.copy(repo = it.repo.copy(updateIfExists = true, description = "New text")) }
            pipeline(bundle, plan).run()
            val repo = fake.repos["octo-test/sample-app"]!!
            assertRepoMatches(repo, files) // gone.txt is removed, everything else replaced
            val head = repo.commits[repo.refs["heads/main"]!!]!!
            assertEquals(listOf(oldHead), head.parents)
            assertEquals(0, repo.forcedUpdates)
            assertEquals("New text", repo.description)
            assertEquals(0, fake.count("POST /user/repos"))
            // logo.png is already in the repository: only 4 instead of 5 blobs
            assertEquals(4, fake.count("POST /repos/octo-test/Sample-App/git/blobs"))
        }
    }

    @Test fun updateMode_withoutChanges_createsNoCommit() {
        val files = repoFiles()
        val old = fake.addRepo("octo-test", "Sample-App", files)
        val oldHead = old.refs["heads/main"]!!
        // The fake stores every file as 100644; use the same modes here.
        val manifestNoExec = manifest.replace("\"executable\": [\"tools/run\"]", "\"executable\": []")
        val plain = LinkedHashMap(files).apply { remove("gradlew"); remove("tools/run") }
        old.trees.clear(); old.commits.clear(); old.refs.clear(); fake.repos.clear()
        val again = fake.addRepo("octo-test", "Sample-App", plain)
        val head = again.refs["heads/main"]!!
        zip(plain, manifestNoExec).use { bundle ->
            val plan = planOf(bundle) { it.copy(repo = it.repo.copy(updateIfExists = true), doRelease = false) }
            val result = pipeline(bundle, plan).run()
            assertEquals(head, again.refs["heads/main"])
            assertEquals(head, result.commitSha)
            assertEquals(0, fake.count("POST /repos/octo-test/Sample-App/git/commits"))
            assertEquals(0, fake.count("POST /repos/octo-test/Sample-App/git/blobs"))
            assertTrue(listener.messages.any { it.key == MsgKey.NO_CHANGES })
        }
        assertNotNull(oldHead)
    }

    @Test fun tagThatAlreadyExists_stopsBeforeAnyChange() {
        val repo = fake.addRepo("octo-test", "Sample-App", mapOf("a" to "a".toByteArray()))
        repo.releases.add(FakeGitHub.Release(7, "v1.0", "old", "", draft = false, prerelease = false, target = "main"))
        zip().use { bundle ->
            val plan = planOf(bundle) { it.copy(repo = it.repo.copy(updateIfExists = true)) }
            try {
                pipeline(bundle, plan).run()
                fail("expected failure")
            } catch (e: PipelineException) {
                assertEquals(ErrCode.TAG_EXISTS, e.code)
            }
            assertEquals(0, fake.count("POST"))
            assertEquals(0, fake.count("PATCH"))
        }
    }

    @Test fun rateLimit_isWaitedOut() {
        var hits = 0
        fake.intercept = { _, line ->
            if (line.endsWith("/git/trees") && line.startsWith("POST") && hits++ == 0) {
                okhttp3.mockwebserver.MockResponse().setResponseCode(403).setHeader("retry-after", "30")
                    .setBody("{\"message\":\"You have exceeded a secondary rate limit.\"}")
            } else null
        }
        zip().use { bundle ->
            pipeline(bundle, planOf(bundle)).run()
            assertTrue(env.slept >= 31_000)
            assertTrue(env.statuses.any { it.key == MsgKey.WAIT_RATE_LIMIT })
            assertRepoMatches(fake.repos["octo-test/sample-app"]!!, repoFiles())
        }
    }

    @Test fun failedRun_canBeContinuedWithoutRepeatingFinishedParts() {
        var failing = true
        fake.intercept = { _, line ->
            if (failing && line.startsWith("POST /upload/")) okhttp3.mockwebserver.MockResponse().setResponseCode(502).setBody("bad gateway") else null
        }
        val state = PipelineState()
        zip().use { bundle ->
            val plan = planOf(bundle)
            try {
                pipeline(bundle, plan, state).run()
                fail("expected failure")
            } catch (e: PipelineException) {
                assertEquals(ErrCode.SERVER, e.code)
            }
            assertEquals(StepStatus.FAILED, listener.steps[StepId.RELEASE])
            assertTrue(state.uploadDone)
            val commitsBefore = fake.count("POST /repos/octo-test/Sample-App/git/commits")

            failing = false
            val result = pipeline(bundle, plan, state).run()
            assertEquals(1, fake.count("POST /user/repos"))
            assertEquals(commitsBefore, fake.count("POST /repos/octo-test/Sample-App/git/commits"))
            assertEquals(1, fake.count("POST /repos/octo-test/Sample-App/releases"))
            val release = fake.repos["octo-test/sample-app"]!!.releases.single()
            assertFalse(release.draft)
            assertEquals(2, release.assets.size)
            assertEquals(2, result.assetsUploaded)
        }
    }

    @Test fun editsMadeAfterAFailure_areUsedWhenContinuing() {
        var failing = true
        fake.intercept = { _, line ->
            if (failing && line.startsWith("POST /upload/")) okhttp3.mockwebserver.MockResponse().setResponseCode(502).setBody("bad gateway") else null
        }
        val state = PipelineState()
        zip().use { bundle ->
            val first = planOf(bundle)
            try {
                pipeline(bundle, first, state).run()
                fail("expected failure")
            } catch (e: PipelineException) {
                assertEquals(ErrCode.SERVER, e.code)
            }
            failing = false
            val edited = first.copy(
                repo = first.repo.copy(description = "Corrected description"),
                topics = listOf("corrected"),
                release = first.release.copy(title = "Corrected title", body = "Corrected notes"),
            )
            pipeline(bundle, edited, state).run()
            val repo = fake.repos["octo-test/sample-app"]!!
            assertEquals("Corrected description", repo.description)
            assertEquals(listOf("corrected"), repo.topics)
            val release = repo.releases.single()
            assertEquals("Corrected title", release.name)
            assertEquals("Corrected notes", release.body)
            assertFalse(release.draft)
            assertEquals(1, fake.count("POST /user/repos"))
            assertEquals(1, fake.count("POST /repos/octo-test/Sample-App/git/commits"))
        }
    }

    @Test fun lostAnswerWhenCreatingTheRepository_isRecognised() {
        var first = true
        fake.intercept = { request, line ->
            if (line == "POST /user/repos" && first) {
                first = false
                // The repository is created, but the answer never arrives.
                fake.addRepo("octo-test", org.json.JSONObject(request.body.clone().readUtf8()).getString("name"), mapOf("README.md" to "# x\n".toByteArray()))
                    .createdAt = java.time.Instant.now()
                fake.disconnect()
            } else null
        }
        zip().use { bundle ->
            val result = pipeline(bundle, planOf(bundle)).run()
            assertEquals(2, fake.count("POST /user/repos"))
            assertRepoMatches(fake.repos["octo-test/sample-app"]!!, repoFiles())
            assertTrue(result.releaseUrl.endsWith("/v1.0"))
        }
    }

    @Test fun nameTakenByAnOlderRepository_isNotAdopted() {
        var first = true
        fake.intercept = { _, line ->
            // Somebody else's repository appears between the check and the creation.
            if (line == "POST /user/repos" && first) {
                first = false
                fake.addRepo("octo-test", "Sample-App", mapOf("theirs.txt" to "keep me".toByteArray()))
            }
            null
        }
        zip().use { bundle ->
            try {
                pipeline(bundle, planOf(bundle)).run()
                fail("expected failure")
            } catch (e: PipelineException) {
                assertEquals(ErrCode.VALIDATION, e.code)
            }
            val repo = fake.repos["octo-test/sample-app"]!!
            assertEquals(setOf("theirs.txt"), repo.trees[repo.commits[repo.refs["heads/main"]!!]!!.tree]!!.keys)
        }
    }

    @Test fun textChangedByTheServer_isDetectedAndRepaired() {
        fake.corruptInlineText = true
        val files = repoFiles()
        zip(files).use { bundle ->
            pipeline(bundle, planOf(bundle)).run()
            assertRepoMatches(fake.repos["octo-test/sample-app"]!!, files)
            assertEquals(2, fake.count("POST /repos/octo-test/Sample-App/git/trees"))
            assertEquals(6, fake.count("POST /repos/octo-test/Sample-App/git/blobs")) // crlf.bat sent again as blob
        }
    }

    @Test fun emptyExistingRepository_isInitialisedFirst() {
        fake.addRepo("octo-test", "Sample-App", null)
        val files = repoFiles()
        zip(files).use { bundle ->
            val plan = planOf(bundle) { it.copy(repo = it.repo.copy(updateIfExists = true)) }
            pipeline(bundle, plan).run()
            val repo = fake.repos["octo-test/sample-app"]!!
            assertRepoMatches(repo, files)
            assertTrue(repo.commits[repo.refs["heads/main"]!!]!!.parents.isEmpty())
            assertEquals(1, fake.count("PUT /repos/octo-test/Sample-App/contents/README.md"))
        }
    }

    @Test fun cancel_stopsTheRun() {
        env.cancelWhen = { fake.count("POST /repos/octo-test/Sample-App/git/blobs") >= 2 }
        zip().use { bundle ->
            try {
                pipeline(bundle, planOf(bundle)).run()
                fail("expected cancel")
            } catch (e: CancelledException) {
                // expected
            }
            assertEquals(0, fake.count("POST /repos/octo-test/Sample-App/releases"))
            assertEquals(StepStatus.PENDING, listener.steps[StepId.UPLOAD])
        }
    }

    @Test fun wrongToken_isReportedAsSuch() {
        fake.token = "another"
        zip().use { bundle ->
            val api = GitHubApi(GitHubApi.defaultClient(), "wrong", env, apiBase = fake.baseUrl)
            try {
                Pipeline(api, bundle, planOf(bundle), PipelineState(), env, ProgressTracker(env::now), listener).run()
                fail("expected failure")
            } catch (e: PipelineException) {
                assertEquals(ErrCode.TOKEN_INVALID, e.code)
            }
        }
    }

    @Test fun classicTokenWithoutRepoScope_isRejectedEarly() {
        fake.scopes = "gist, read:user"
        zip().use { bundle ->
            try {
                pipeline(bundle, planOf(bundle)).run()
                fail("expected failure")
            } catch (e: PipelineException) {
                assertEquals(ErrCode.NO_PERMISSION, e.code)
            }
            assertEquals(0, fake.count("POST"))
        }
    }

    @Test fun onlyReleasePart_worksOnExistingRepository() {
        fake.addRepo("octo-test", "Sample-App", mapOf("a.txt" to "a".toByteArray()))
        zip().use { bundle ->
            val plan = planOf(bundle) { it.copy(doRepo = false, doUpload = false, doTopics = false, release = it.release.copy(draft = true)) }
            val result = pipeline(bundle, plan).run()
            val repo = fake.repos["octo-test/sample-app"]!!
            assertTrue(repo.releases.single().draft)
            assertEquals(2, repo.releases.single().assets.size)
            assertEquals(0, fake.count("POST /repos/octo-test/Sample-App/git"))
            assertEquals(StepStatus.SKIPPED, listener.steps[StepId.UPLOAD])
            assertEquals(0, result.filesUploaded)
        }
    }

    @Test fun progress_neverMovesBackwards() {
        zip().use { bundle ->
            val tracker = ProgressTracker(env::now)
            var last = 0
            var monotonic = true
            val watching = object : Pipeline.Listener {
                override fun onStep(id: StepId, status: StepStatus) = check()
                override fun onMessage(msg: Msg) = check()
                fun check() {
                    val now = tracker.snapshot().percent
                    if (now < last) monotonic = false
                    last = now
                }
            }
            val api = GitHubApi(GitHubApi.defaultClient(), fake.token, env, apiBase = fake.baseUrl)
            Pipeline(api, bundle, planOf(bundle), PipelineState(), env, tracker, watching).run()
            assertTrue(monotonic)
            val end = tracker.snapshot()
            assertEquals(100, end.percent)
            assertEquals(0L, end.remainingMs)
        }
    }
}
