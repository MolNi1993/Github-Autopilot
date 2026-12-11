package app.githubautopilot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.githubautopilot.Phase
import app.githubautopilot.R
import app.githubautopilot.RunState
import app.githubautopilot.ZipInfo
import app.githubautopilot.core.FormState
import app.githubautopilot.core.Problem
import app.githubautopilot.core.ProgressTracker
import app.githubautopilot.core.Rules
import app.githubautopilot.core.StepId
import app.githubautopilot.core.StepStatus
import app.githubautopilot.core.WarnCode

enum class Screen { MAIN, SETTINGS, LOG, HELP }

/** Everything the main screen can ask the activity to do. */
class MainActions(
    val onForm: (FormState) -> Unit,
    val onPickZip: () -> Unit,
    val problems: () -> List<Problem>,
    val onStart: () -> Unit,
    val onCancel: () -> Unit,
    val onReset: () -> Unit,
    val onExit: () -> Unit,
    val onNavigate: (Screen) -> Unit,
    val onOpenUrl: (String) -> Unit,
    val onCopy: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    appName: String,
    form: FormState,
    zip: ZipInfo?,
    run: RunState,
    loading: Boolean,
    hasToken: Boolean,
    actions: MainActions,
) {
    val running = run.phase == Phase.RUNNING
    val editable = !running && !loading
    var menuOpen by remember { mutableStateOf(false) }
    var problems by remember { mutableStateOf<List<Problem>?>(null) }
    var confirmStart by rememberSaveable { mutableStateOf(false) }
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()

    // Bring the progress card into view as soon as a run starts.
    LaunchedEffect(running) { if (running) scroll.animateScrollTo(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.menu_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_settings)) },
                                onClick = { menuOpen = false; actions.onNavigate(Screen.SETTINGS) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_log)) },
                                onClick = { menuOpen = false; actions.onNavigate(Screen.LOG) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.menu_help)) },
                                onClick = { menuOpen = false; actions.onNavigate(Screen.HELP) },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            BottomBar(
                run = run,
                onPrimary = {
                    if (running) {
                        actions.onCancel()
                    } else {
                        val found = actions.problems()
                        if (found.isEmpty()) confirmStart = true else problems = found
                    }
                },
                onReset = actions.onReset,
                onExit = { if (running) confirmExit = true else actions.onExit() },
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .consumeWindowInsets(inner)
                .imePadding()
                .verticalScroll(scroll)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (run.phase != Phase.IDLE) ProgressCard(run, actions)
            if (!hasToken) TokenBanner { actions.onNavigate(Screen.SETTINGS) }
            ZipCard(zip, loading, editable, actions.onPickZip)
            RepositoryCard(form, editable, actions.onForm)
            UploadCard(form, zip, editable, actions.onForm)
            TopicsCard(form, editable, actions.onForm)
            ReleaseCard(form, zip, editable, actions.onForm)
            Spacer(Modifier.height(4.dp))
        }
    }

    problems?.let { list ->
        AlertDialog(
            onDismissRequest = { problems = null },
            confirmButton = { TextButton(onClick = { problems = null }) { Text(stringResource(R.string.action_ok)) } },
            title = { Text(stringResource(R.string.problems_title)) },
            text = {
                val context = LocalContext.current
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    list.forEach { Text("• " + Texts.problem(context, it)) }
                }
            },
        )
    }
    if (confirmStart) {
        AlertDialog(
            onDismissRequest = { confirmStart = false },
            confirmButton = {
                Button(onClick = { confirmStart = false; actions.onStart() }) { Text(stringResource(R.string.action_start)) }
            },
            dismissButton = { TextButton(onClick = { confirmStart = false }) { Text(stringResource(R.string.action_cancel)) } },
            title = { Text(stringResource(R.string.confirm_title)) },
            text = { ConfirmText(form, zip) },
        )
    }
    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            confirmButton = { TextButton(onClick = { confirmExit = false; actions.onExit() }) { Text(stringResource(R.string.action_exit)) } },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(stringResource(R.string.action_back)) } },
            title = { Text(stringResource(R.string.exit_running_title)) },
            text = { Text(stringResource(R.string.exit_running_text)) },
        )
    }
}

@Composable
private fun ConfirmText(form: FormState, zip: ZipInfo?) {
    val owner = form.owner.trim()
    val fullName = if (owner.isEmpty()) form.name.trim() else "$owner/${form.name.trim()}"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(if (form.private) R.string.confirm_repo_private else R.string.confirm_repo_public, fullName))
        if (form.doUpload) Text(stringResource(R.string.confirm_files, (zip?.repoFiles ?: 0).toString()))
        if (form.doTopics && form.topicList.isNotEmpty()) Text(stringResource(R.string.confirm_topics, form.topicList.size.toString()))
        if (form.doRelease) {
            Text(stringResource(R.string.confirm_release, form.tag.trim(), (zip?.assets?.size ?: 0).toString()))
            if (form.draft) Text(stringResource(R.string.opt_draft))
        }
    }
}

@Composable
private fun BottomBar(run: RunState, onPrimary: () -> Unit, onReset: () -> Unit, onExit: () -> Unit) {
    val running = run.phase == Phase.RUNNING
    val padding = PaddingValues(horizontal = 8.dp)
    Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val primaryText = when (run.phase) {
                Phase.RUNNING -> R.string.action_cancel
                Phase.FAILED, Phase.CANCELLED -> R.string.action_resume
                else -> R.string.action_start
            }
            Button(
                onClick = onPrimary,
                modifier = Modifier.weight(1.15f),
                contentPadding = padding,
                colors = if (running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
            ) { Text(stringResource(primaryText), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            OutlinedButton(onClick = onReset, enabled = !running, modifier = Modifier.weight(1f), contentPadding = padding) {
                Text(stringResource(R.string.action_reset), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = onExit, modifier = Modifier.weight(1f), contentPadding = padding) {
                Text(stringResource(R.string.action_exit), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TokenBanner(onOpen: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.token_missing), color = MaterialTheme.colorScheme.onTertiaryContainer)
            Button(onClick = onOpen) { Text(stringResource(R.string.token_open_settings)) }
        }
    }
}

// ------------------------------------------------------------------ progress

@Composable
private fun ProgressCard(run: RunState, actions: MainActions) {
    val context = LocalContext.current
    val status = LocalStatusColors.current
    val barColor = when (run.phase) {
        Phase.SUCCESS -> status.success
        Phase.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    val title = when (run.phase) {
        Phase.SUCCESS -> R.string.progress_title_success
        Phase.FAILED -> R.string.progress_title_failed
        Phase.CANCELLED -> R.string.progress_title_cancelled
        else -> R.string.progress_title_running
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${run.percent} %", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(
                progress = { run.percent / 100f },
                modifier = Modifier.fillMaxWidth().height(10.dp),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                drawStopIndicator = {},
            )
            Row {
                Text(
                    stringResource(R.string.progress_elapsed, ProgressTracker.formatDuration(run.elapsedMs)),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (run.phase == Phase.RUNNING) {
                    val remaining = run.remainingMs
                    Text(
                        if (remaining == null) stringResource(R.string.progress_remaining_unknown)
                        else stringResource(R.string.progress_remaining, ProgressTracker.formatDuration(remaining)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            val line = run.transient ?: run.message
            if (run.phase == Phase.RUNNING && line != null) {
                Text(
                    Texts.message(context, line),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (run.transient != null) status.warning else MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StepId.entries.forEach { id -> StepRow(id, run.steps[id] ?: StepStatus.PENDING) }
            }

            val result = run.result
            if (run.phase == Phase.SUCCESS && result != null) {
                Text(stringResource(R.string.result_summary, result.filesUploaded.toString(), result.assetsUploaded.toString()))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (result.repoUrl.isNotEmpty()) {
                        Button(onClick = { actions.onOpenUrl(result.repoUrl) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(stringResource(R.string.result_open_repo), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (result.releaseUrl.isNotEmpty()) {
                        OutlinedButton(onClick = { actions.onOpenUrl(result.releaseUrl) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(stringResource(R.string.result_open_release), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            val code = run.errorCode
            if (run.phase == Phase.FAILED && code != null) {
                val text = Texts.error(context, code, run.errorDetail)
                val detail = if (Texts.detailIsInText(code)) "" else run.errorDetail
                Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
                if (detail.isNotEmpty()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
                Text(stringResource(R.string.err_resume_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { actions.onCopy(listOf(text, detail).filter { it.isNotEmpty() }.joinToString("\n")) }) {
                    Text(stringResource(R.string.err_copy_details))
                }
            }
        }
    }
}

@Composable
private fun StepRow(id: StepId, status: StepStatus) {
    val context = LocalContext.current
    val colors = LocalStatusColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            when (status) {
                StepStatus.DONE -> Icon(Icons.Default.Check, contentDescription = null, tint = colors.success, modifier = Modifier.size(18.dp))
                StepStatus.FAILED -> Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                StepStatus.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                StepStatus.SKIPPED -> Text("–", color = MaterialTheme.colorScheme.onSurfaceVariant)
                StepStatus.PENDING -> Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            Texts.step(context, id),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            fontWeight = if (status == StepStatus.RUNNING) FontWeight.SemiBold else FontWeight.Normal,
        )
        Text(Texts.status(context, status), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------ form

@Composable
private fun ZipCard(zip: ZipInfo?, loading: Boolean, editable: Boolean, onPick: () -> Unit) {
    val context = LocalContext.current
    SectionCard(title = stringResource(R.string.zip_title)) {
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.zip_loading))
            }
            zip == null -> Text(stringResource(R.string.zip_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            zip.error != null -> {
                Text(zip.displayName, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.zip_error, zip.error), color = MaterialTheme.colorScheme.error)
            }
            else -> {
                Text(zip.displayName, style = MaterialTheme.typography.titleSmall)
                val kind = when {
                    zip.hasManifest -> R.string.zip_kind_autopilot
                    zip.structured -> R.string.zip_kind_folders
                    else -> R.string.zip_kind_plain
                }
                Text(stringResource(kind), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.zip_repo_files, zip.repoFiles.toString(), fileSize(zip.repoBytes)), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.zip_release_files, zip.assets.size.toString(), fileSize(zip.assetBytes)), style = MaterialTheme.typography.bodyMedium)
                zip.warnings.forEach { warn ->
                    val serious = warn.code == WarnCode.REPO_FILE_TOO_LARGE || warn.code == WarnCode.ASSET_TOO_LARGE || warn.code == WarnCode.MANIFEST_INVALID
                    WarningLine(Texts.warning(context, warn), serious = serious)
                }
            }
        }
        Button(onClick = onPick, enabled = editable) {
            Text(stringResource(if (zip == null) R.string.zip_pick else R.string.zip_pick_other))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RepositoryCard(form: FormState, editable: Boolean, onForm: (FormState) -> Unit) {
    SectionCard(
        title = stringResource(R.string.sec_repo),
        checked = form.doRepo,
        onCheckedChange = { onForm(form.copy(doRepo = it)) },
        enabled = editable,
    ) {
        RepoIdentity(form, editable, onForm)
        Field(
            value = form.description,
            onChange = { onForm(form.copy(description = it.replace('\n', ' '))) },
            label = stringResource(R.string.field_description),
            enabled = editable,
            singleLine = false,
            maxLines = 5,
            supporting = "${form.description.trim().length} / ${Rules.MAX_DESCRIPTION}",
            isError = form.description.trim().length > Rules.MAX_DESCRIPTION,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Field(
            value = form.homepage,
            onChange = { onForm(form.copy(homepage = it.trim())) },
            label = stringResource(R.string.field_homepage),
            enabled = editable,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !form.private,
                onClick = { onForm(form.copy(private = false)) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                enabled = editable,
            ) { Text(stringResource(R.string.vis_public), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            SegmentedButton(
                selected = form.private,
                onClick = { onForm(form.copy(private = true)) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                enabled = editable,
            ) { Text(stringResource(R.string.vis_private), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        SwitchRow(stringResource(R.string.opt_issues), form.hasIssues, { onForm(form.copy(hasIssues = it)) }, enabled = editable)
        SwitchRow(stringResource(R.string.opt_projects), form.hasProjects, { onForm(form.copy(hasProjects = it)) }, enabled = editable)
        SwitchRow(stringResource(R.string.opt_wiki), form.hasWiki, { onForm(form.copy(hasWiki = it)) }, enabled = editable)
        SwitchRow(stringResource(R.string.opt_discussions), form.hasDiscussions, { onForm(form.copy(hasDiscussions = it)) }, enabled = editable)
        SwitchRow(
            label = stringResource(R.string.opt_update_existing),
            checked = form.updateIfExists,
            onChange = { onForm(form.copy(updateIfExists = it)) },
            enabled = editable,
            hint = stringResource(R.string.opt_update_existing_hint),
        )
    }
    // Name and owner are needed for every part, so they stay visible when part A is switched off.
    if (!form.doRepo) {
        SectionCard(title = stringResource(R.string.field_name)) {
            RepoIdentity(form, editable, onForm)
        }
    }
}

@Composable
private fun RepoIdentity(form: FormState, editable: Boolean, onForm: (FormState) -> Unit) {
    val name = form.name.trim()
    Field(
        value = form.name,
        // Like on the website: anything that is not allowed in a name becomes a hyphen.
        onChange = { onForm(form.copy(name = it.replace(Regex("[^A-Za-z0-9._-]"), "-").take(Rules.MAX_REPO_NAME))) },
        label = stringResource(R.string.field_name),
        enabled = editable,
        isError = name.isNotEmpty() && !Rules.isValidRepoName(name),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
    )
    Field(
        value = form.owner,
        onChange = { onForm(form.copy(owner = it.trim())) },
        label = stringResource(R.string.field_owner),
        enabled = editable,
        isError = !Rules.isValidOwner(form.owner.trim()),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
    )
}

@Composable
private fun UploadCard(form: FormState, zip: ZipInfo?, editable: Boolean, onForm: (FormState) -> Unit) {
    SectionCard(
        title = stringResource(R.string.sec_upload),
        checked = form.doUpload,
        onCheckedChange = { onForm(form.copy(doUpload = it)) },
        enabled = editable,
    ) {
        if (zip != null && zip.error == null) {
            Text(stringResource(R.string.zip_repo_files, zip.repoFiles.toString(), fileSize(zip.repoBytes)), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.upload_info), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Field(
            value = form.commitMessage,
            onChange = { onForm(form.copy(commitMessage = it)) },
            label = stringResource(R.string.field_commit),
            enabled = editable,
        )
    }
}

@Composable
private fun TopicsCard(form: FormState, editable: Boolean, onForm: (FormState) -> Unit) {
    val topics = form.topicList
    val invalid = topics.size > Rules.MAX_TOPICS || topics.any { !Rules.isValidTopic(it) }
    SectionCard(
        title = stringResource(R.string.sec_topics),
        checked = form.doTopics,
        onCheckedChange = { onForm(form.copy(doTopics = it)) },
        enabled = editable,
    ) {
        Field(
            value = form.topics,
            onChange = { onForm(form.copy(topics = it.lowercase())) },
            label = stringResource(R.string.field_topics),
            enabled = editable,
            singleLine = false,
            maxLines = 6,
            supporting = stringResource(R.string.topics_count, topics.size.toString()),
            isError = invalid,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
    }
}

@Composable
private fun ReleaseCard(form: FormState, zip: ZipInfo?, editable: Boolean, onForm: (FormState) -> Unit) {
    val tag = form.tag.trim()
    SectionCard(
        title = stringResource(R.string.sec_release),
        checked = form.doRelease,
        onCheckedChange = { onForm(form.copy(doRelease = it)) },
        enabled = editable,
    ) {
        Field(
            value = form.tag,
            onChange = { onForm(form.copy(tag = it.trim())) },
            label = stringResource(R.string.field_tag),
            enabled = editable,
            isError = tag.isNotEmpty() && !Rules.isValidTag(tag),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
        Field(
            value = form.title,
            onChange = { onForm(form.copy(title = it.replace('\n', ' '))) },
            label = stringResource(R.string.field_release_title),
            enabled = editable,
        )
        Field(
            value = form.body,
            onChange = { onForm(form.copy(body = it)) },
            label = stringResource(R.string.field_release_body),
            enabled = editable,
            singleLine = false,
            minLines = 4,
            maxLines = 12,
            isError = form.body.length > FormState.MAX_RELEASE_BODY,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Text(stringResource(R.string.release_files), style = MaterialTheme.typography.titleSmall)
        val assets = zip?.assets.orEmpty()
        if (assets.isEmpty()) {
            Text(stringResource(R.string.release_no_files), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            assets.forEach { (name, size) ->
                Row {
                    Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(fileSize(size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        SwitchRow(stringResource(R.string.opt_draft), form.draft, { onForm(form.copy(draft = it)) }, enabled = editable)
        SwitchRow(stringResource(R.string.opt_prerelease), form.prerelease, { onForm(form.copy(prerelease = it)) }, enabled = editable)
        SwitchRow(
            stringResource(R.string.opt_latest),
            form.makeLatest && !form.prerelease && !form.draft,
            { onForm(form.copy(makeLatest = it)) },
            enabled = editable && !form.prerelease && !form.draft,
        )
    }
}
