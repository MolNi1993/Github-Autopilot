package app.githubautopilot.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.githubautopilot.R
import app.githubautopilot.data.DebugLog
import app.githubautopilot.data.Settings

// ------------------------------------------------------------------ debug log

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogScreen(onBack: () -> Unit, onShare: () -> Unit, onSave: () -> Unit, onDeleted: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val content = remember(version) { DebugLog.tail() }
    val lines = remember(content) { content.first.lines().filter { it.isNotEmpty() } }
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.scrollToItem(lines.size - 1) }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.menu_log), onBack) }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).padding(horizontal = 12.dp)) {
            Text(
                stringResource(if (DebugLog.isActive()) R.string.set_debug_active else R.string.set_debug_inactive) +
                    "  ·  " + fileSize(DebugLog.sizeBytes()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { version++ }) { Text(stringResource(R.string.action_refresh)) }
                OutlinedButton(onClick = onShare, enabled = lines.isNotEmpty()) { Text(stringResource(R.string.action_share)) }
                OutlinedButton(onClick = onSave, enabled = lines.isNotEmpty()) { Text(stringResource(R.string.log_save_file)) }
                TextButton(
                    onClick = {
                        DebugLog.clear()
                        version++
                        onDeleted()
                    },
                    enabled = lines.isNotEmpty(),
                ) { Text(stringResource(R.string.action_delete)) }
            }
            if (content.second) {
                Text(stringResource(R.string.log_truncated), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            if (lines.isEmpty()) {
                Text(stringResource(R.string.log_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                // The log itself is technical English text: always left to right.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SelectionContainer {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            items(lines) { line ->
                                Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ help

private const val STRUCTURE = """my-project-github.zip
├── autopilot.json
├── RELEASE_NOTES.md
├── repo/
│   ├── README.md
│   ├── LICENSE
│   └── …
└── release/
    ├── My-App-v1.0.apk
    └── My-App-v1.0-source.zip"""

@Composable
fun HelpScreen(onBack: () -> Unit, onCopy: (String) -> Unit) {
    val context = LocalContext.current
    val example = remember { context.assets.open("autopilot-example.json").use { it.readBytes().toString(Charsets.UTF_8) } }
    val prompt = remember { context.assets.open("universal-prompt.md").use { it.readBytes().toString(Charsets.UTF_8) } }
    Scaffold(topBar = { BackTopBar(stringResource(R.string.menu_help), onBack) }) { inner ->
        Column(
            modifier = Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.help_intro), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 4.dp))
            SectionCard(title = stringResource(R.string.help_structure_title)) {
                CodeBlock(STRUCTURE)
                Text(stringResource(R.string.help_structure_text))
                Text(stringResource(R.string.help_plain_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard(title = stringResource(R.string.help_example_title)) {
                CodeBlock(example.trim())
                OutlinedButton(onClick = { onCopy(example) }) { Text(stringResource(R.string.help_copy_example)) }
            }
            SectionCard(title = stringResource(R.string.help_prompt_title)) {
                Text(stringResource(R.string.help_prompt_text))
                Button(onClick = { onCopy(prompt) }) { Text(stringResource(R.string.help_copy_prompt)) }
            }
            SectionCard(title = stringResource(R.string.help_limits_title)) {
                Text(stringResource(R.string.help_limits_text))
            }
        }
    }
}

@Composable
private fun CodeBlock(text: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest), modifier = Modifier.fillMaxWidth()) {
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                softWrap = false,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ first start: language

@Composable
fun LanguageScreen(current: String, onPick: (String) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.lang_choose), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 12.dp))
            Settings.LANGUAGES.forEach { (tag, name) ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onPick(tag) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (tag == current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                }
            }
        }
    }
}
