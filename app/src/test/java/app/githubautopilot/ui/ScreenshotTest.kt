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
import app.githubautopilot.core.ErrCode
import app.githubautopilot.core.FormState
import app.githubautopilot.core.Msg
import app.githubautopilot.core.MsgKey
import app.githubautopilot.core.RunResult
import app.githubautopilot.core.StepId
import app.githubautopilot.core.StepStatus
import app.githubautopilot.core.Warn
import app.githubautopilot.core.WarnCode
import app.githubautopilot.data.Settings
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every screen to a picture under app/build/outputs/roborazzi, in several languages. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val noActions = MainActions({}, {}, { emptyList() }, {}, {}, {}, {}, {}, {}, {})

    private val form = FormState(
        name = "Sample-App",
        description = "Example project that shows how the form looks when a control file was read.",
        topics = "android kotlin offline material-design",
        commitMessage = "Version 1.0",
        tag = "v1.0",
        title = "Sample App 1.0",
        body = "## New\n\n- first public version\n- eleven languages",
        hasWiki = false,
    )

    private val zip = ZipInfo(
        displayName = "Sample-App-autopilot.zip",
        structured = true,
        hasManifest = true,
        repoFiles = 153,
        repoBytes = 1_840_000,
        assets = listOf("Sample-App-v1.0.apk" to 3_400_000L, "Sample-App-v1.0-source.zip" to 420_000L),
        assetBytes = 3_820_000,
        warnings = listOf(Warn(WarnCode.JUNK_SKIPPED, "2")),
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
        message = Msg(MsgKey.UPLOAD_BLOB, listOf("3", "5", "gradle/wrapper/gradle-wrapper.jar")),
    )

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { AppTheme { Surface(color = MaterialTheme.colorScheme.background) { content() } } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun main(run: RunState = RunState(), zipInfo: ZipInfo? = zip, formState: FormState = form, token: Boolean = true) =
        @Composable { MainScreen("Github Autopilot", formState, zipInfo, run, false, token, noActions) }

    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    @Test fun de_start() = shot("01-de-start", main(zipInfo = null, formState = FormState(), token = false))

    @Config(qualifiers = "de-w412dp-h2500dp-320dpi")
    @Test fun de_form() = shot("02-de-formular", main())

    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    @Test fun de_running() = shot("03-de-laeuft", main(run = running))

    @Config(qualifiers = "de-w412dp-h915dp-night-420dpi")
    @Test fun de_success_dark() = shot(
        "04-de-fertig-dunkel",
        main(
            run = running.copy(
                phase = Phase.SUCCESS, percent = 100, elapsedMs = 83_000, remainingMs = 0, message = null,
                steps = StepId.entries.associateWith { StepStatus.DONE },
                result = RunResult("https://github.com/x/y", "https://github.com/x/y/releases/tag/v1.0", 153, 2, "abc"),
            ),
        ),
    )

    @Config(qualifiers = "en-w412dp-h915dp-420dpi")
    @Test fun en_failed() = shot(
        "05-en-failed",
        main(
            run = running.copy(
                phase = Phase.FAILED, percent = 61, remainingMs = null, message = null,
                steps = running.steps + (StepId.UPLOAD to StepStatus.DONE) + (StepId.TOPICS to StepStatus.DONE) + (StepId.RELEASE to StepStatus.FAILED),
                errorCode = ErrCode.NETWORK, errorDetail = "SocketTimeoutException: timeout",
            ),
        ),
    )

    @Config(qualifiers = "de-w412dp-h2100dp-320dpi")
    @Test fun de_settings() = shot("06-de-einstellungen") { SettingsScreen(Settings(context), {}, {}, {}, {}) }

    @Config(qualifiers = "en-w412dp-h915dp-420dpi")
    @Test fun en_language() = shot("07-en-language") { LanguageScreen("en") {} }

    @Config(qualifiers = "en-w412dp-h1700dp-320dpi")
    @Test fun en_help() = shot("08-en-help") { HelpScreen({}, {}) }

    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    @Test fun de_log() = shot("09-de-protokoll") { LogScreen({}, {}, {}, {}) }

    @Config(qualifiers = "ar-w412dp-h915dp-420dpi")
    @Test fun ar_running() = shot("10-ar", main(run = running))

    @Config(qualifiers = "ru-w412dp-h915dp-420dpi")
    @Test fun ru_running() = shot("11-ru", main(run = running))

    @Config(qualifiers = "fr-w360dp-h800dp-420dpi")
    @Test fun fr_small() = shot("12-fr-schmal", main(zipInfo = null, formState = FormState(), token = false))

    @Config(qualifiers = "zh-w412dp-h915dp-420dpi")
    @Test fun zh_start() = shot("13-zh", main(run = running))

    @Config(qualifiers = "hi-w412dp-h915dp-420dpi")
    @Test fun hi_start() = shot("14-hi", main(run = running))

    @Config(qualifiers = "bn-w412dp-h915dp-420dpi")
    @Test fun bn_start() = shot("15-bn", main(run = running))

    @Config(qualifiers = "ur-w412dp-h915dp-420dpi")
    @Test fun ur_start() = shot("16-ur", main(run = running))

    @Config(qualifiers = "es-w412dp-h915dp-420dpi")
    @Test fun es_start() = shot("17-es", main(run = running))

    @Config(qualifiers = "pt-w412dp-h915dp-420dpi")
    @Test fun pt_start() = shot("18-pt", main(run = running))
}
