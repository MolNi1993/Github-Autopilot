package app.githubautopilot.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.githubautopilot.Phase
import app.githubautopilot.RunState
import app.githubautopilot.ZipInfo
import app.githubautopilot.core.FormState
import app.githubautopilot.core.Msg
import app.githubautopilot.core.MsgKey
import app.githubautopilot.core.RunResult
import app.githubautopilot.core.StepId
import app.githubautopilot.core.StepStatus
import app.githubautopilot.data.Settings
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures for the README: four screens in each README language, all of exactly the same size.
 * Output: app/build/outputs/readme-screens/<language>/. Copy them to docs/screenshots/ afterwards.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ReadmeScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val noActions = MainActions({}, {}, { emptyList() }, {}, {}, {}, {}, {}, {}, {})

    private val sampleForm = FormState(
        name = "Sample-App",
        description = "Example project: a small Android app published with one ZIP.",
        topics = "android kotlin offline",
        commitMessage = "Version 1.0",
        tag = "v1.0",
        title = "Sample App 1.0",
        body = "First public version.",
        hasProjects = false,
        hasWiki = false,
    )

    private val sampleZip = ZipInfo(
        displayName = "Sample-App-autopilot.zip",
        structured = true,
        hasManifest = true,
        repoFiles = 153,
        repoBytes = 1_840_000,
        assets = listOf("Sample-App-v1.0.apk" to 3_400_000L),
        assetBytes = 3_400_000,
    )

    private val running = RunState(
        phase = Phase.RUNNING,
        percent = 42,
        elapsedMs = 35_000,
        remainingMs = 48_000,
        steps = mapOf(
            StepId.PREFLIGHT to StepStatus.DONE, StepId.REPO to StepStatus.DONE, StepId.UPLOAD to StepStatus.RUNNING,
            StepId.TOPICS to StepStatus.PENDING, StepId.RELEASE to StepStatus.PENDING,
        ),
        message = Msg(MsgKey.CREATE_TREE, listOf("1", "1")),
    )

    private val done = running.copy(
        phase = Phase.SUCCESS, percent = 100, elapsedMs = 83_000, remainingMs = 0, message = null,
        steps = StepId.entries.associateWith { StepStatus.DONE },
        result = RunResult("https://github.com/example/Sample-App", "https://github.com/example/Sample-App/releases/tag/v1.0", 153, 1, ""),
    )

    @Composable
    private fun main(run: RunState = RunState()) =
        MainScreen("Github Autopilot", sampleForm, sampleZip, run, false, true, noActions)

    @Composable
    private fun form() = main()

    /** The language row shows the language of the picture. */
    @Composable
    private fun settings(language: String) = SettingsScreen(Settings(context).also { it.language = language }, {}, {}, {}, {})

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { AppTheme { Surface(color = MaterialTheme.colorScheme.background) { content() } } }
        compose.onRoot().captureRoboImage("build/outputs/readme-screens/$name.png")
    }

    @Config(qualifiers = "en-w412dp-h915dp-420dpi")
    @Test fun en_form() = shot("en/01-form") { form() }

    @Config(qualifiers = "en-w412dp-h915dp-420dpi")
    @Test fun en_running() = shot("en/02-running") { main(run = running) }

    @Config(qualifiers = "en-w412dp-h915dp-420dpi")
    @Test fun en_done() = shot("en/03-done") { main(run = done) }

    @Config(qualifiers = "en-w412dp-h915dp-420dpi")
    @Test fun en_settings() = shot("en/04-settings") { settings("en") }

    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    @Test fun de_form() = shot("de/01-form") { form() }

    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    @Test fun de_running() = shot("de/02-running") { main(run = running) }

    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    @Test fun de_done() = shot("de/03-done") { main(run = done) }

    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    @Test fun de_settings() = shot("de/04-settings") { settings("de") }

    @Config(qualifiers = "fr-w412dp-h915dp-420dpi")
    @Test fun fr_form() = shot("fr/01-form") { form() }

    @Config(qualifiers = "fr-w412dp-h915dp-420dpi")
    @Test fun fr_running() = shot("fr/02-running") { main(run = running) }

    @Config(qualifiers = "fr-w412dp-h915dp-420dpi")
    @Test fun fr_done() = shot("fr/03-done") { main(run = done) }

    @Config(qualifiers = "fr-w412dp-h915dp-420dpi")
    @Test fun fr_settings() = shot("fr/04-settings") { settings("fr") }

    @Config(qualifiers = "ru-w412dp-h915dp-420dpi")
    @Test fun ru_form() = shot("ru/01-form") { form() }

    @Config(qualifiers = "ru-w412dp-h915dp-420dpi")
    @Test fun ru_running() = shot("ru/02-running") { main(run = running) }

    @Config(qualifiers = "ru-w412dp-h915dp-420dpi")
    @Test fun ru_done() = shot("ru/03-done") { main(run = done) }

    @Config(qualifiers = "ru-w412dp-h915dp-420dpi")
    @Test fun ru_settings() = shot("ru/04-settings") { settings("ru") }

    @Config(qualifiers = "zh-w412dp-h915dp-420dpi")
    @Test fun zh_form() = shot("zh/01-form") { form() }

    @Config(qualifiers = "zh-w412dp-h915dp-420dpi")
    @Test fun zh_running() = shot("zh/02-running") { main(run = running) }

    @Config(qualifiers = "zh-w412dp-h915dp-420dpi")
    @Test fun zh_done() = shot("zh/03-done") { main(run = done) }

    @Config(qualifiers = "zh-w412dp-h915dp-420dpi")
    @Test fun zh_settings() = shot("zh/04-settings") { settings("zh") }

    @Config(qualifiers = "hi-w412dp-h915dp-420dpi")
    @Test fun hi_form() = shot("hi/01-form") { form() }

    @Config(qualifiers = "hi-w412dp-h915dp-420dpi")
    @Test fun hi_running() = shot("hi/02-running") { main(run = running) }

    @Config(qualifiers = "hi-w412dp-h915dp-420dpi")
    @Test fun hi_done() = shot("hi/03-done") { main(run = done) }

    @Config(qualifiers = "hi-w412dp-h915dp-420dpi")
    @Test fun hi_settings() = shot("hi/04-settings") { settings("hi") }
}
