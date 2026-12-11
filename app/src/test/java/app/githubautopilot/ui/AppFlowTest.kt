package app.githubautopilot.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.githubautopilot.BuildConfig
import app.githubautopilot.MainActivity
import app.githubautopilot.Phase
import app.githubautopilot.RunState
import app.githubautopilot.Session
import app.githubautopilot.core.FakeGitHub
import app.githubautopilot.core.FormState
import app.githubautopilot.core.StepId
import app.githubautopilot.core.StepStatus
import app.githubautopilot.core.TestZips
import app.githubautopilot.core.ZipAnalyzer
import app.githubautopilot.data.Settings
import app.githubautopilot.service.UploadService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Starts the real activity and the real service inside a simulated Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppFlowTest {
    @get:Rule(order = 0) val tmp = TemporaryFolder()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun clean() {
        Session.reset(context)
    }

    @After fun restore() {
        UploadService.apiBase = "https://api.github.com"
        Session.reset(context)
    }

    /** The public edition asks for the language once and starts in English; a local edition may differ. */
    private fun passFirstStart() {
        if (BuildConfig.LANGUAGE_PICKER_ON_FIRST_START) {
            assertEquals("en", BuildConfig.DEFAULT_LANGUAGE)
            compose.onNodeWithText("Choose your language").assertIsDisplayed()
            compose.onNodeWithText("Deutsch").performClick()
            compose.waitForIdle()
        }
    }

    @Test fun firstStart_languageChoice_thenGermanMainScreen() {
        val settings = Settings(context)
        assertEquals(BuildConfig.DEFAULT_LANGUAGE, settings.language)
        assertFalse(settings.languageChosen)
        passFirstStart()
        if (BuildConfig.LANGUAGE_PICKER_ON_FIRST_START) {
            assertTrue(settings.languageChosen)
            assertEquals("de", settings.language)
        }
        if (settings.language == "de") {
            compose.onNodeWithText("ZIP auswählen").assertIsDisplayed()
            compose.onNodeWithText("Zurücksetzen").assertIsDisplayed()
            compose.onNodeWithText("Beenden").assertIsDisplayed()
            compose.onNodeWithText("Noch kein GitHub-Token hinterlegt.").assertIsDisplayed()
        }
    }

    @Test fun settings_languageListIsCollapsed_andSwitchingWorks() {
        passFirstStart()
        if (Settings(context).language != "de") return
        compose.onNodeWithContentDescription("Menü").performClick()
        compose.onNodeWithText("Einstellungen").performClick()
        compose.onNodeWithText("GitHub-Token").assertIsDisplayed()
        // collapsed: only the current language is visible
        assertEquals(0, compose.onAllNodesWithText("Русский").fetchSemanticsNodes().size)
        compose.onNodeWithText("Deutsch").performScrollTo().performClick()
        compose.onNodeWithText("Русский").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("ru", Settings(context).language)
        // the activity was created again and still shows the settings, now in Russian
        compose.onNodeWithText("Токен GitHub").performScrollTo().assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithText("Настройки").fetchSemanticsNodes().size)
    }

    @Test fun start_withoutZipAndToken_showsWhatIsMissing() {
        passFirstStart()
        if (Settings(context).language != "de") return
        compose.onNodeWithText("Start").performClick()
        compose.onNodeWithText("Bitte zuerst prüfen").assertIsDisplayed()
        compose.onNodeWithText("• Eine ZIP-Datei auswählen.").assertIsDisplayed()
        compose.onNodeWithText("• In den Einstellungen ein GitHub-Token hinterlegen.").assertIsDisplayed()
    }

    @Test fun reset_clearsTheEntries() {
        Session.form.value = FormState(name = "Something", tag = "v9")
        Session.run.value = RunState(phase = Phase.FAILED)
        Session.reset(context)
        assertEquals(FormState(), Session.form.value)
        assertEquals(Phase.IDLE, Session.run.value.phase)
        assertEquals(null, Session.zip.value)
    }

    @Test fun service_runsTheWholeJobInTheBackground() {
        val fake = FakeGitHub()
        try {
            val zip = TestZips.write(
                tmp.newFile("in.zip"),
                linkedMapOf(
                    "autopilot.json" to """{"repository":{"name":"Service Test","description":"From the service"},"topics":["one","two"],
                        "release":{"tag":"v1.0","title":"First","body":"Notes"}}""".toByteArray(),
                    "repo/README.md" to "# Hello\n".toByteArray(),
                    "repo/bin/data.bin" to TestZips.random(2000, 9),
                    "release/Service-Test-v1.0.apk" to TestZips.random(50_000, 10),
                ),
            )
            val bundle = ZipAnalyzer.open(zip)
            Session.bundle = bundle
            Session.form.value = FormState.from(bundle)
            Settings(context).writePauseMs = 0
            UploadService.apiBase = fake.baseUrl
            UploadService.tokenSource = { fake.token }
            Session.uiVisible = false // as if another app were in front

            val controller = Robolectric.buildService(UploadService::class.java, Intent(context, UploadService::class.java).setAction(UploadService.ACTION_START))
            controller.create().startCommand(0, 1)
            val notifications = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            assertNotNull("foreground notification", notifications.getNotification(1))

            val deadline = System.currentTimeMillis() + 60_000
            while (Session.run.value.phase == Phase.RUNNING && System.currentTimeMillis() < deadline) Thread.sleep(50)
            val state = Session.run.value
            assertEquals("${state.errorCode} ${state.errorDetail}", Phase.SUCCESS, state.phase)
            assertEquals(100, state.percent)
            assertEquals(0L, state.remainingMs)
            assertTrue(StepId.entries.all { state.steps[it] == StepStatus.DONE })
            assertEquals(2, state.result!!.filesUploaded)
            assertEquals(1, state.result!!.assetsUploaded)

            val repo = fake.repos["octo-test/service-test"]!!
            assertEquals("From the service", repo.description)
            assertEquals(listOf("one", "two"), repo.topics)
            assertFalse(repo.releases.single().draft)
            assertEquals(50_000, repo.releases.single().assets.single().bytes.size)
            // the app is not in front, so a result notification is shown
            Thread.sleep(300)
            assertNotNull("result notification", notifications.getNotification(2))
        } finally {
            UploadService.tokenSource = { null }
            fake.stop()
        }
    }
}
