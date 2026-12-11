package app.githubautopilot.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.githubautopilot.BuildConfig
import app.githubautopilot.R
import app.githubautopilot.Session
import app.githubautopilot.core.Env
import app.githubautopilot.core.GitHubApi
import app.githubautopilot.core.Msg
import app.githubautopilot.core.PipelineException
import app.githubautopilot.data.DebugLog
import app.githubautopilot.data.Settings
import app.githubautopilot.data.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val CLASSIC_TOKEN_URL = "https://github.com/settings/tokens/new?description=Github%20Autopilot&scopes=repo,workflow"
private const val FINE_GRAINED_TOKEN_URL = "https://github.com/settings/personal-access-tokens/new"

/** Asks GitHub who the token belongs to. Returns the login name or throws [PipelineException]. */
private suspend fun checkToken(token: String): String = withContext(Dispatchers.IO) {
    val env = object : Env {
        override fun log(line: String) = DebugLog.d("TokenCheck", line)
        override fun now(): Long = System.currentTimeMillis()
        override fun sleep(ms: Long) = Thread.sleep(ms)
        override fun checkCancelled() = Unit
        override fun status(msg: Msg) = Unit
    }
    val api = GitHubApi(GitHubApi.defaultClient(), token, env, userAgent = "Github-Autopilot-Android/${BuildConfig.VERSION_NAME}")
    val response = api.call("GET", "/user", null, retrySafe = false)
    response.json().getString("login")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    onBack: () -> Unit,
    onLanguage: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenLog: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { BackTopBar(stringResource(R.string.menu_settings), onBack) }) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .consumeWindowInsets(inner)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---------------------------------------------------- token
            SectionCard(title = stringResource(R.string.set_token_title)) {
                var hasToken by remember { mutableStateOf(TokenStore.hasToken(context)) }
                var input by remember { mutableStateOf("") }
                var show by remember { mutableStateOf(false) }
                var checking by remember { mutableStateOf(false) }
                var checkResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

                Text(
                    stringResource(if (hasToken) R.string.set_token_saved else R.string.set_token_none),
                    color = if (hasToken) LocalStatusColors.current.success else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.trim(); checkResult = null },
                    label = { Text(stringResource(R.string.set_token_field)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                Row(
                    modifier = Modifier.clickable(role = Role.Checkbox) { show = !show },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = show, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp))
                    Text(stringResource(R.string.set_token_show))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = input.isNotEmpty(),
                        onClick = {
                            TokenStore.save(context, input)
                            DebugLog.d("Settings", "token saved (${input.length} characters)")
                            input = ""
                            show = false
                            hasToken = true
                            Session.tokenVersion.value++
                        },
                    ) { Text(stringResource(R.string.action_save)) }
                    OutlinedButton(
                        enabled = !checking && (input.isNotEmpty() || hasToken),
                        onClick = {
                            val token = input.ifEmpty { TokenStore.load(context).orEmpty() }
                            checking = true
                            checkResult = null
                            scope.launch {
                                checkResult = try {
                                    true to resources.getString(R.string.set_token_ok, checkToken(token))
                                } catch (e: PipelineException) {
                                    false to (Texts.error(context, e.code, e.detail) + "\n" + e.detail)
                                } catch (e: Exception) {
                                    false to (e.message ?: e.javaClass.simpleName)
                                }
                                checking = false
                            }
                        },
                    ) { Text(stringResource(if (checking) R.string.set_token_checking else R.string.set_token_check)) }
                    TextButton(
                        enabled = hasToken,
                        onClick = {
                            TokenStore.clear(context)
                            DebugLog.d("Settings", "token removed")
                            hasToken = false
                            checkResult = null
                            Session.tokenVersion.value++
                        },
                    ) { Text(stringResource(R.string.action_delete)) }
                }
                checkResult?.let { (ok, text) ->
                    Text(text, color = if (ok) LocalStatusColors.current.success else MaterialTheme.colorScheme.error)
                }
                Text(stringResource(R.string.set_token_rights), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onOpenUrl(CLASSIC_TOKEN_URL) }) { Text(stringResource(R.string.set_token_create_classic)) }
                    OutlinedButton(onClick = { onOpenUrl(FINE_GRAINED_TOKEN_URL) }) { Text(stringResource(R.string.set_token_create_fine)) }
                }
            }

            // ---------------------------------------------------- language (collapsed by default)
            SectionCard(title = stringResource(R.string.set_language_title)) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                val current = settings.language
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        Settings.LANGUAGES.firstOrNull { it.first == current }?.second ?: current,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null)
                }
                AnimatedVisibility(visible = expanded) {
                    Column {
                        Settings.LANGUAGES.forEach { (tag, name) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(selected = tag == current, role = Role.RadioButton) { if (tag != current) onLanguage(tag) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = tag == current, onClick = null)
                                Text(name, modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------- debug log
            SectionCard(title = stringResource(R.string.set_debug_title)) {
                var active by remember { mutableStateOf(DebugLog.isActive()) }
                var minutesText by remember { mutableStateOf(settings.debugMinutes.toString()) }
                var permanent by remember { mutableStateOf(settings.debugPermanent) }
                var manual by remember { mutableStateOf(DebugLog.manual) }
                var tick by remember { mutableIntStateOf(0) }
                LaunchedEffect(tick, permanent, manual, minutesText) {
                    active = DebugLog.isActive()
                    delay(1000)
                    tick++
                }
                Text(
                    stringResource(if (active) R.string.set_debug_active else R.string.set_debug_inactive),
                    color = if (active) LocalStatusColors.current.success else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(stringResource(R.string.set_debug_explain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = { text ->
                        minutesText = text.filter { it.isDigit() }.take(6)
                        minutesText.toIntOrNull()?.takeIf { it >= 1 }?.let {
                            settings.debugMinutes = it
                            DebugLog.minutes = settings.debugMinutes
                        }
                    },
                    label = { Text(stringResource(R.string.set_debug_minutes)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !permanent,
                    isError = (minutesText.toIntOrNull() ?: 0) < 1,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                SwitchRow(
                    label = stringResource(R.string.set_debug_permanent),
                    checked = permanent,
                    onChange = {
                        permanent = it
                        settings.debugPermanent = it
                        DebugLog.permanent = it
                        DebugLog.d("Settings", "permanent logging: $it")
                    },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !manual,
                        onClick = {
                            DebugLog.activateNow()
                            manual = true
                        },
                    ) { Text(stringResource(if (manual) R.string.set_debug_now_done else R.string.set_debug_now)) }
                    OutlinedButton(onClick = onOpenLog) { Text(stringResource(R.string.menu_log)) }
                }
            }

            // ---------------------------------------------------- upload
            SectionCard(title = stringResource(R.string.set_upload_title)) {
                var pause by remember { mutableFloatStateOf(settings.writePauseMs.toFloat()) }
                Text(stringResource(R.string.set_pause, String.format(Locale.ROOT, "%.1f", pause / 1000f)))
                Slider(
                    value = pause,
                    onValueChange = { pause = (it / 500f).toInt() * 500f },
                    onValueChangeFinished = { settings.writePauseMs = pause.toInt() },
                    valueRange = 0f..3000f,
                    steps = 5,
                )
                Text(stringResource(R.string.set_pause_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text(
                stringResource(R.string.set_about, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, bottom = 16.dp),
            )
        }
    }
}
