package app.githubautopilot.core

import app.githubautopilot.data.DebugPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FormTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun bundle(entries: Map<String, ByteArray>) = ZipAnalyzer.open(TestZips.write(tmp.newFile(), entries))
    private fun codes(form: FormState, bundle: ZipBundle?, token: Boolean = true) = FormCheck.problems(form, bundle, token).map { it.code }

    @Test fun form_isFilledFromTheControlFile() {
        bundle(
            linkedMapOf(
                "autopilot.json" to """{"repository":{"name":"Simple PDF Merger","description":"Merges PDFs","visibility":"private","has_wiki":false},
                    "topics":["pdf","android"],"commit":{"message":"V5"},"release":{"tag":"v5.0","title":"Five","body":"Notes"}}""".toByteArray(),
                "repo/README.md" to "x".toByteArray(),
                "release/app.apk" to "y".toByteArray(),
            ),
        ).use { b ->
            val form = FormState.from(b)
            assertEquals("Simple-PDF-Merger", form.name)
            assertEquals("Merges PDFs", form.description)
            assertTrue(form.private)
            assertFalse(form.hasWiki)
            assertEquals("pdf android", form.topics)
            assertEquals("V5", form.commitMessage)
            assertEquals("v5.0", form.tag)
            assertTrue(form.doRepo && form.doUpload && form.doTopics && form.doRelease)
            assertTrue(codes(form, b).isEmpty())
            val plan = form.toPlan()
            assertEquals(listOf("pdf", "android"), plan.topics)
            assertEquals("Notes", plan.release.body)
        }
    }

    @Test fun plainZip_switchesOffWhatItCannotFill() {
        bundle(linkedMapOf("a.txt" to "a".toByteArray())).use { b ->
            val form = FormState.from(b)
            assertTrue(form.doRepo && form.doUpload)
            assertFalse(form.doTopics)
            assertFalse(form.doRelease)
            assertEquals(listOf(ProblemCode.NAME_EMPTY), codes(form, b))
        }
    }

    @Test fun problems_areFoundBeforeAnythingIsSent() {
        assertEquals(listOf(ProblemCode.NO_TOKEN, ProblemCode.NO_ZIP, ProblemCode.NAME_EMPTY, ProblemCode.TAG_EMPTY), codes(FormState(), null, token = false))
        bundle(linkedMapOf("autopilot.json" to "{}".toByteArray(), "release/x.zip" to "x".toByteArray())).use { b ->
            val form = FormState(
                name = "bad name", owner = "-x", description = "d".repeat(351), homepage = "example.org",
                topics = "ok Bad_Topic " + (1..25).joinToString(" ") { "t$it" }, tag = "v 1", body = "b".repeat(125_001),
            )
            assertEquals(
                setOf(
                    ProblemCode.NAME_INVALID, ProblemCode.OWNER_INVALID, ProblemCode.DESCRIPTION_LONG, ProblemCode.HOMEPAGE_INVALID,
                    ProblemCode.NO_FILES, ProblemCode.TOPICS_MANY, ProblemCode.TOPIC_INVALID, ProblemCode.TAG_INVALID, ProblemCode.BODY_LONG,
                ),
                codes(form, b).toSet(),
            )
            assertEquals("bad_topic", FormCheck.problems(form, b, true).first { it.code == ProblemCode.TOPIC_INVALID }.arg)
            assertEquals(listOf(ProblemCode.NO_STEP), codes(FormState(name = "ok", doRepo = false, doUpload = false, doTopics = false, doRelease = false), b))
        }
    }

    @Test fun debugLog_followsTheRequestedSchedule() {
        val hour = 3_600_000L
        val install = 1_000_000_000_000L
        fun active(now: Long, start: Long, minutes: Int = 1, permanent: Boolean = false, manual: Boolean = false) =
            DebugPolicy.isActive(now, install, start, minutes, permanent, manual)

        // first installation: 24 hours, no matter when the app was started
        assertTrue(active(install + 23 * hour, install))
        assertFalse(active(install + 25 * hour, install))
        // afterwards: only the first minute after a start
        val start = install + 100 * hour
        assertTrue(active(start + 59_000, start))
        assertFalse(active(start + 61_000, start))
        // adjustable in minutes, permanent, or switched on by hand
        assertTrue(active(start + 29 * 60_000, start, minutes = 30))
        assertFalse(active(start + 31 * 60_000, start, minutes = 30))
        assertTrue(active(start + 500 * hour, start, permanent = true))
        assertTrue(active(start + 500 * hour, start, manual = true))
    }
}
