package app.githubautopilot.core

import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** What has already been achieved. Survives a failed run so that "continue" does not start over. */
class PipelineState {
    var key = ""
    var login = ""
    var owner = ""
    var repoName = ""
    var existed = false
    var createdNow = false

    /** True while the branch only holds a placeholder commit that may be replaced. */
    var fresh = false
    var defaultBranch = "main"
    var repoUrl = ""
    /** The repository settings and topics that were last sent, to notice edits made before "continue". */
    var appliedRepo: RepoSettings? = null
    var appliedTopics: List<String>? = null
    val uploadedBlobs = HashSet<String>()
    var commitSha = ""
    var uploadDone = false
    var filesUploaded = 0
    var releaseId = 0L
    var uploadUrl = ""
    var releaseUrl = ""
    val assetsDone = HashSet<String>()
    var releaseDone = false
}

/**
 * The complete job: A repository, B files, C topics, D release.
 *
 * Files are written through the Git database API, so there is no limit of 100 files per
 * upload: text files travel inside the tree requests, everything else as base64 blobs.
 * Before the commit is created the finished tree is read back and compared with the
 * checksums calculated on the device.
 */
class Pipeline(
    private val api: GitHubApi,
    private val bundle: ZipBundle,
    private val plan: Plan,
    private val state: PipelineState,
    private val env: Env,
    private val tracker: ProgressTracker,
    private val listener: Listener,
) {
    interface Listener {
        fun onStep(id: StepId, status: StepStatus)
        fun onMessage(msg: Msg)
    }

    private class FileInfo(val file: RepoFile, val sha: String, val inline: Boolean)

    private val owner get() = state.owner
    private val name get() = state.repoName
    private val repoPath get() = "/repos/${GitHubApi.encode(owner)}/${GitHubApi.encode(name)}"

    private fun say(key: MsgKey, vararg args: Any) {
        val msg = Msg(key, args.map { it.toString() })
        env.log("status: $key ${msg.args}")
        listener.onMessage(msg)
    }

    fun run(): RunResult {
        val key = "${plan.repo.owner.trim().lowercase()}/${plan.repo.name.lowercase()}"
        if (state.key != key) {
            check(state.key.isEmpty()) { "state belongs to another repository" }
            state.key = key
        }
        tracker.start(estimate())
        env.log(
            "run: repo=${plan.doRepo} upload=${plan.doUpload} topics=${plan.doTopics} release=${plan.doRelease}" +
                " files=${bundle.repoFiles.size} (${bundle.repoBytes} B) assets=${bundle.assets.size} (${bundle.assetBytes} B)",
        )
        try {
            step(StepId.PREFLIGHT, true) { preflight() }
            step(StepId.REPO, plan.doRepo) { repoStep() }
            step(StepId.UPLOAD, plan.doUpload && bundle.repoFiles.isNotEmpty()) { uploadStep() }
            step(StepId.TOPICS, plan.doTopics && plan.topics.isNotEmpty()) { topicsStep() }
            step(StepId.RELEASE, plan.doRelease) { releaseStep() }
        } catch (e: Throwable) {
            tracker.stop()
            throw e
        }
        tracker.finish()
        return RunResult(
            repoUrl = state.repoUrl,
            releaseUrl = state.releaseUrl,
            filesUploaded = state.filesUploaded,
            assetsUploaded = state.assetsDone.size,
            commitSha = state.commitSha,
        )
    }

    private inline fun step(id: StepId, enabled: Boolean, block: () -> Unit) {
        if (!enabled) {
            listener.onStep(id, StepStatus.SKIPPED)
            return
        }
        listener.onStep(id, StepStatus.RUNNING)
        try {
            block()
            listener.onStep(id, StepStatus.DONE)
        } catch (e: CancelledException) {
            listener.onStep(id, StepStatus.PENDING)
            throw e
        } catch (e: Throwable) {
            listener.onStep(id, StepStatus.FAILED)
            throw e
        }
    }

    // ---------------------------------------------------------------- planning

    /** First guess from the file sizes alone; refined as soon as the files have been read. */
    private fun estimate(): Long {
        var units = ProgressTracker.REQ_READ * 3
        if (plan.doRepo && state.appliedRepo != plan.repo) units += ProgressTracker.REQ_WRITE + ProgressTracker.REQ_READ
        if (plan.doUpload && bundle.repoFiles.isNotEmpty() && !state.uploadDone) {
            val asBlob = bundle.repoFiles.filter { it.size > INLINE_MAX_BYTES || it.size == 0L }
            val blobBytes = asBlob.sumOf { it.size }
            units += ProgressTracker.REQ_READ * 3 + bundle.repoBytes / HASH_DIVISOR
            units += transferUnits(blobBytes, asBlob.size, bundle.repoBytes - blobBytes, bundle.repoFiles.size / TREE_BATCH_ENTRIES + 1)
        }
        return units + tailUnits()
    }

    private fun transferUnits(blobBytes: Long, blobCount: Int, inlineBytes: Long, treeRequests: Int): Long =
        blobBytes + inlineBytes + (blobCount + treeRequests) * ProgressTracker.REQ_WRITE +
            ProgressTracker.REQ_READ + ProgressTracker.REQ_WRITE * 2

    /** Everything that follows the upload of the files. */
    private fun tailUnits(): Long {
        var units = 0L
        if (plan.doTopics && plan.topics.isNotEmpty() && state.appliedTopics != plan.topics) units += ProgressTracker.REQ_WRITE
        if (plan.doRelease && !state.releaseDone) units += releaseUnits()
        return units
    }

    private fun releaseUnits(): Long {
        val open = bundle.assets.filter { it.name !in state.assetsDone }
        return ProgressTracker.REQ_READ * 3 + ProgressTracker.REQ_WRITE * 2 +
            open.sumOf { it.size } + open.size * ProgressTracker.REQ_WRITE
    }

    // ---------------------------------------------------------------- preflight

    private fun preflight() {
        say(MsgKey.CHECK_TOKEN)
        val user = api.get("/user")
        state.login = user.json().getString("login")
        state.owner = plan.repo.owner.trim().ifEmpty { state.login }
        state.repoName = plan.repo.name
        tracker.add(ProgressTracker.REQ_READ)

        // Classic tokens list their scopes; fine-grained tokens do not.
        val scopeHeader = user.header("x-oauth-scopes")
        if (!scopeHeader.isNullOrBlank()) {
            val scopes = scopeHeader.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            env.log("token scopes: $scopes")
            val canWrite = "repo" in scopes || (!plan.repo.private && "public_repo" in scopes)
            if (!canWrite) throw PipelineException(ErrCode.NO_PERMISSION, "scopes: ${scopes.joinToString(", ")}")
            if (bundle.hasWorkflowFiles && plan.doUpload && "workflow" !in scopes) {
                throw PipelineException(ErrCode.WORKFLOW_PERMISSION, "scopes: ${scopes.joinToString(", ")}")
            }
        }

        say(MsgKey.CHECK_REPO, "$owner/$name")
        val repo = api.get(repoPath, allow = setOf(404))
        tracker.add(ProgressTracker.REQ_READ)
        val found = repo.code == 200 &&
            repo.json().optString("full_name").equals("$owner/$name", ignoreCase = true)
        if (found) {
            val json = repo.json()
            adopt(json)
            val permissions = json.optJSONObject("permissions")
            if (permissions != null && !permissions.optBoolean("push", true)) {
                throw PipelineException(ErrCode.NO_PERMISSION, "$owner/$name: push = false")
            }
            if (plan.doRepo && !plan.repo.updateIfExists && !state.createdNow) {
                throw PipelineException(ErrCode.REPO_EXISTS, "$owner/$name")
            }
        } else {
            state.existed = false
            if (!plan.doRepo) throw PipelineException(ErrCode.REPO_MISSING, "$owner/$name")
        }

        if (plan.doRelease && found && state.releaseId == 0L && !state.releaseDone) {
            val release = api.get("$repoPath/releases/tags/${GitHubApi.encode(plan.release.tag, keepSlash = true)}", allow = setOf(404))
            if (release.code == 200) throw PipelineException(ErrCode.TAG_EXISTS, plan.release.tag)
        }
        tracker.add(ProgressTracker.REQ_READ)
    }

    private fun adopt(json: JSONObject) {
        state.existed = true
        state.defaultBranch = json.optString("default_branch", "main").ifEmpty { "main" }
        state.repoUrl = json.optString("html_url", "https://github.com/$owner/$name")
        // GitHub answers with the stored spelling of owner and name.
        json.optJSONObject("owner")?.optString("login", "")?.takeIf { it.isNotEmpty() }?.let { state.owner = it }
        json.optString("name", "").takeIf { it.isNotEmpty() }?.let { state.repoName = it }
    }

    // ---------------------------------------------------------------- A: repository

    private fun repoStep() {
        val settings = plan.repo
        if (state.appliedRepo == settings) return
        if (!state.existed) {
            say(MsgKey.CREATE_REPO, "$owner/$name")
            val isOrg = !owner.equals(state.login, ignoreCase = true)
            val body = JSONObject()
                .put("name", name)
                .put("description", settings.description)
                .put("homepage", settings.homepage)
                .put("private", settings.private)
                .put("has_issues", settings.hasIssues)
                .put("has_projects", settings.hasProjects)
                .put("has_wiki", settings.hasWiki)
                .put("auto_init", true)
            if (!isOrg) body.put("has_discussions", settings.hasDiscussions)
            var retried = false
            val path = if (isOrg) "/orgs/${GitHubApi.encode(owner)}/repos" else "/user/repos"
            val created = api.post(path, body, allow = setOf(422), onRetry = { retried = true })
            if (created.code == 422) {
                // "Name already exists" directly after the check above found nothing: our own request got
                // through and only the answer was lost (the connection is repeated automatically).
                val again = api.get(repoPath, allow = setOf(404))
                if (again.code != 200 || !(retried || createdJustNow(again))) throw api.error(created)
                env.log("repository exists although the answer was lost: continuing with it")
                adopt(again.json())
            } else {
                adopt(created.json())
            }
            state.createdNow = true
            state.fresh = true
            tracker.add(ProgressTracker.REQ_WRITE)
            if (isOrg && settings.hasDiscussions) {
                api.patch(repoPath, JSONObject().put("has_discussions", true))
            }
            say(MsgKey.WAIT_REPO_READY)
            var ready = false
            for (i in 0 until 20) {
                if (headSha(state.defaultBranch) != null) {
                    ready = true
                    break
                }
                env.sleep(1000)
            }
            env.log("initial commit visible: $ready")
            tracker.add(ProgressTracker.REQ_READ)
        } else if (!state.createdNow || state.appliedRepo != null) {
            // An existing repository, or one created by an earlier attempt whose values were edited since.
            say(MsgKey.UPDATE_REPO_SETTINGS, "$owner/$name")
            val body = JSONObject()
                .put("description", settings.description)
                .put("homepage", settings.homepage)
                .put("has_issues", settings.hasIssues)
                .put("has_projects", settings.hasProjects)
                .put("has_wiki", settings.hasWiki)
                .put("has_discussions", settings.hasDiscussions)
            adopt(api.patch(repoPath, body).json())
            tracker.add(ProgressTracker.REQ_WRITE + ProgressTracker.REQ_READ)
        }
        state.appliedRepo = settings
    }

    /** True if the repository was created within the last minutes, measured with GitHub's own clock. */
    private fun createdJustNow(response: ApiResponse): Boolean = try {
        val created = java.time.Instant.parse(response.json().optString("created_at")).toEpochMilli()
        val serverNow = response.headers.getDate("Date")?.time ?: System.currentTimeMillis()
        serverNow - created in -60_000..300_000
    } catch (e: Exception) {
        false
    }

    private fun headSha(branch: String): String? {
        val ref = api.get("$repoPath/git/ref/heads/${GitHubApi.encode(branch, keepSlash = true)}", allow = setOf(404, 409))
        if (ref.code != 200) return null
        return ref.json().optJSONObject("object")?.optString("sha", "")?.takeIf { it.isNotEmpty() }
    }

    // ---------------------------------------------------------------- B: files

    private fun uploadStep() {
        if (state.uploadDone) return
        val branch = state.defaultBranch
        val head = headSha(branch) ?: initEmptyRepository(branch)
        tracker.add(ProgressTracker.REQ_READ)

        // What the repository already contains does not have to be sent again.
        val known = HashSet<String>()
        var headTree = ""
        if (!state.fresh) {
            headTree = api.get("$repoPath/git/commits/$head").json().getJSONObject("tree").getString("sha")
            val tree = api.get("$repoPath/git/trees/$headTree?recursive=1").json()
            if (!tree.optBoolean("truncated", false)) {
                val items = tree.optJSONArray("tree") ?: JSONArray()
                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    if (item.optString("type") == "blob") known.add(item.optString("sha"))
                }
            }
            env.log("existing blobs in repository: ${known.size}")
        }
        tracker.add(ProgressTracker.REQ_READ * 2)

        say(MsgKey.HASHING, bundle.repoFiles.size)
        val infos = bundle.repoFiles.map { file ->
            env.checkCancelled()
            classify(file).also { tracker.add(file.size / HASH_DIVISOR) }
        }
        val present: (String) -> Boolean = { it in known || it in state.uploadedBlobs }
        val needBlob = infos.filter { !it.inline && !present(it.sha) }.distinctBy { it.sha }
        val inlineNew = infos.filter { it.inline && !present(it.sha) }
        val batches = batch(infos, present)
        tracker.replan(
            transferUnits(needBlob.sumOf { it.file.size }, needBlob.size, inlineNew.sumOf { it.file.size }, batches.size) + tailUnits(),
        )
        env.log(
            "files: ${infos.size}, as blob: ${needBlob.size}, inside trees: ${inlineNew.size}, " +
                "already there: ${infos.count { present(it.sha) }}, tree requests: ${batches.size}",
        )

        needBlob.forEachIndexed { index, info ->
            say(MsgKey.UPLOAD_BLOB, index + 1, needBlob.size, info.file.path)
            uploadBlob(info)
        }

        var treeSha = ""
        for ((index, part) in batches.withIndex()) {
            say(MsgKey.CREATE_TREE, index + 1, batches.size)
            var inlineBytes = 0L
            val entries = JSONArray()
            for (info in part) {
                val item = entry(info)
                if (info.inline && !present(info.sha)) {
                    // Read only now, so that never more than one request worth of text is in memory.
                    item.put("content", bundle.open(info.file.entryName).use { it.readBytes() }.toString(Charsets.UTF_8))
                    inlineBytes += info.file.size
                } else {
                    item.put("sha", info.sha)
                }
                entries.put(item)
            }
            val body = JSONObject().put("tree", entries)
            if (treeSha.isNotEmpty()) body.put("base_tree", treeSha)
            treeSha = api.post("$repoPath/git/trees", body).json().getString("sha")
            tracker.add(ProgressTracker.REQ_WRITE + inlineBytes)
        }
        if (treeSha.isEmpty()) throw PipelineException(ErrCode.UNKNOWN, "no tree")

        // Read the result back and compare every file with the checksum from the device.
        say(MsgKey.VERIFY, infos.size)
        var wrong = verify(treeSha, infos)
        if (wrong.isNotEmpty()) {
            env.log("verify: ${wrong.size} files differ, sending them again as blobs: ${wrong.take(5).map { it.file.path }}")
            val repair = JSONArray()
            for (info in wrong) {
                if (info.sha !in state.uploadedBlobs) uploadBlob(info)
                repair.put(entry(info).put("sha", info.sha))
            }
            treeSha = api.post("$repoPath/git/trees", JSONObject().put("base_tree", treeSha).put("tree", repair))
                .json().getString("sha")
            wrong = verify(treeSha, infos)
            if (wrong.isNotEmpty()) {
                throw PipelineException(ErrCode.VERIFY_FAILED, wrong.take(5).joinToString(", ") { it.file.path })
            }
        }
        tracker.add(ProgressTracker.REQ_READ)

        if (!state.fresh && headTree == treeSha) {
            say(MsgKey.NO_CHANGES)
            state.commitSha = head
        } else {
            say(MsgKey.CREATE_COMMIT)
            val parents = JSONArray()
            if (!state.fresh) parents.put(head)
            val commit = api.post(
                "$repoPath/git/commits",
                JSONObject()
                    .put("message", plan.commitMessage.ifBlank { Plan.DEFAULT_COMMIT_MESSAGE })
                    .put("tree", treeSha)
                    .put("parents", parents),
            ).json().getString("sha")
            tracker.add(ProgressTracker.REQ_WRITE)

            say(MsgKey.UPDATE_BRANCH, branch)
            api.patch(
                "$repoPath/git/refs/heads/${GitHubApi.encode(branch, keepSlash = true)}",
                JSONObject().put("sha", commit).put("force", state.fresh),
            )
            state.commitSha = commit
            state.fresh = false
        }
        tracker.add(ProgressTracker.REQ_WRITE)
        state.filesUploaded = infos.size
        state.uploadDone = true
    }

    /** A repository without any commit: the Git database only works after a first commit. */
    private fun initEmptyRepository(branch: String): String {
        say(MsgKey.INIT_REPO)
        val content = java.util.Base64.getEncoder().encodeToString("# $name\n".toByteArray())
        api.put("$repoPath/contents/README.md", JSONObject().put("message", "Initialize repository").put("content", content))
        state.fresh = true
        for (i in 0 until 20) {
            headSha(branch)?.let { return it }
            env.sleep(1000)
        }
        throw PipelineException(ErrCode.CONFLICT, "branch $branch not available")
    }

    private fun uploadBlob(info: FileInfo) {
        val mark = tracker.mark()
        val body = Base64JsonBody(info.file.size, { bundle.open(info.file.entryName) }) { tracker.add(it) }
        val response = api.call("POST", "$repoPath/git/blobs", body, onRetry = { tracker.resetTo(mark) })
        val sha = response.json().getString("sha")
        if (!sha.equals(info.sha, ignoreCase = true)) {
            throw PipelineException(ErrCode.VERIFY_FAILED, "${info.file.path} (blob $sha != ${info.sha})")
        }
        state.uploadedBlobs.add(info.sha)
        tracker.add(ProgressTracker.REQ_WRITE)
    }

    private fun entry(info: FileInfo): JSONObject = JSONObject()
        .put("path", info.file.path)
        .put("mode", if (info.file.executable) "100755" else "100644")
        .put("type", "blob")

    /** Groups the files so that no tree request becomes too large. */
    private fun batch(infos: List<FileInfo>, present: (String) -> Boolean): List<List<FileInfo>> {
        val result = ArrayList<List<FileInfo>>()
        var current = ArrayList<FileInfo>()
        var bytes = 0L
        for (info in infos) {
            current.add(info)
            if (info.inline && !present(info.sha)) bytes += info.file.size
            if (current.size >= TREE_BATCH_ENTRIES || bytes >= TREE_BATCH_BYTES) {
                result.add(current)
                current = ArrayList()
                bytes = 0
            }
        }
        if (current.isNotEmpty()) result.add(current)
        return result
    }

    /** Files whose checksum in the remote tree is missing or different. */
    private fun verify(treeSha: String, infos: List<FileInfo>): List<FileInfo> {
        val tree = api.get("$repoPath/git/trees/$treeSha?recursive=1").json()
        if (tree.optBoolean("truncated", false)) {
            env.log("verify: tree listing truncated by GitHub, comparison skipped")
            return emptyList()
        }
        val remote = HashMap<String, String>()
        val items = tree.optJSONArray("tree") ?: JSONArray()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            if (item.optString("type") == "blob") remote[item.optString("path")] = item.optString("sha")
        }
        val wrong = infos.filter { !remote[it.file.path].equals(it.sha, ignoreCase = true) }
        env.log("verify: ${infos.size - wrong.size} of ${infos.size} files identical (remote tree has ${remote.size} files)")
        return wrong
    }

    private fun classify(file: RepoFile): FileInfo {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("blob ${file.size}\u0000".toByteArray(Charsets.US_ASCII))
        if (file.size in 1..INLINE_MAX_BYTES) {
            val bytes = bundle.open(file.entryName).use { it.readBytes() }
            check(bytes.size.toLong() == file.size) { "size of ${file.path} differs from the ZIP directory" }
            digest.update(bytes)
            return FileInfo(file, digest.digest().toHex(), isPlainText(bytes))
        }
        var read = 0L
        bundle.open(file.entryName).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                read += n
            }
        }
        check(read == file.size) { "size of ${file.path} differs from the ZIP directory" }
        return FileInfo(file, digest.digest().toHex(), false)
    }

    // ---------------------------------------------------------------- C: topics

    private fun topicsStep() {
        if (state.appliedTopics == plan.topics) return
        say(MsgKey.SET_TOPICS, plan.topics.size)
        api.put("$repoPath/topics", JSONObject().put("names", JSONArray(plan.topics)))
        tracker.add(ProgressTracker.REQ_WRITE)
        state.appliedTopics = plan.topics
    }

    // ---------------------------------------------------------------- D: release

    private fun releaseStep() {
        if (state.releaseDone) return
        val release = plan.release
        val base = "$repoPath/releases"
        tracker.replan(releaseUnits())

        val draft = JSONObject()
            .put("tag_name", release.tag)
            .put("target_commitish", state.defaultBranch)
            .put("name", release.title.ifBlank { release.tag })
            .put("body", release.body)
            .put("draft", true)
            .put("prerelease", release.prerelease)
        say(MsgKey.CREATE_RELEASE, release.tag)
        var existingId = state.releaseId
        if (existingId == 0L) {
            // A draft left behind by an interrupted attempt is reused instead of duplicated.
            val list = api.get("$base?per_page=50").jsonArray()
            for (i in 0 until list.length()) {
                val item = list.getJSONObject(i)
                if (item.optBoolean("draft") && item.optString("tag_name") == release.tag) existingId = item.getLong("id")
            }
        }
        val created = try {
            // The draft of an earlier attempt gets the current texts, in case they were edited since.
            if (existingId != 0L) api.patch("$base/$existingId", draft) else api.post(base, draft)
        } catch (e: PipelineException) {
            // GitHub answers 404 if the commit contains workflow files and the token may not write them.
            if (bundle.hasWorkflowFiles && (e.code == ErrCode.NOT_FOUND_OR_NO_ACCESS || e.code == ErrCode.NO_PERMISSION)) {
                throw PipelineException(ErrCode.WORKFLOW_PERMISSION, e.detail, e)
            }
            throw e
        }
        val json = created.json()
        state.releaseId = json.getLong("id")
        state.uploadUrl = json.getString("upload_url").substringBefore('{')
        state.releaseUrl = json.optString("html_url", "")
        tracker.add(ProgressTracker.REQ_READ + ProgressTracker.REQ_WRITE)

        val open = bundle.assets.filter { it.name !in state.assetsDone }
        open.forEachIndexed { index, asset ->
            say(MsgKey.UPLOAD_ASSET, index + 1, open.size, asset.name)
            uploadAsset(base, asset)
        }

        if (!release.draft) {
            say(MsgKey.PUBLISH_RELEASE, release.tag)
            val body = JSONObject()
                .put("draft", false)
                .put("make_latest", if (release.makeLatest && !release.prerelease) "true" else "false")
            state.releaseUrl = api.patch("$base/${state.releaseId}", body).json().optString("html_url", state.releaseUrl)
        }
        tracker.add(ProgressTracker.REQ_WRITE)

        val check = api.get("$base/${state.releaseId}").json()
        val count = check.optJSONArray("assets")?.length() ?: 0
        env.log("release ${state.releaseId}: draft=${check.optBoolean("draft")} assets=$count of ${bundle.assets.size}")
        if (count < bundle.assets.size) {
            throw PipelineException(ErrCode.VERIFY_FAILED, "release assets: $count / ${bundle.assets.size}")
        }
        tracker.add(ProgressTracker.REQ_READ * 2)
        state.releaseDone = true
    }

    private fun uploadAsset(base: String, asset: AssetFile) {
        val type = Rules.contentTypeFor(asset.name).toMediaType()
        val url = "${state.uploadUrl}?name=${GitHubApi.encode(asset.name)}"
        var attempt = 0
        while (true) {
            attempt++
            // Remove what an earlier, broken attempt may have left behind.
            val existing = api.get("$base/${state.releaseId}/assets?per_page=100").jsonArray()
            var alreadyThere = false
            for (i in 0 until existing.length()) {
                val item = existing.getJSONObject(i)
                if (item.optString("name") != asset.name) continue
                if (item.optString("state") == "uploaded" && item.optLong("size") == asset.size) {
                    alreadyThere = true
                } else {
                    api.delete("$base/assets/${item.getLong("id")}", allow = setOf(404))
                }
            }
            val mark = tracker.mark()
            if (alreadyThere) {
                tracker.add(asset.size)
            } else {
                try {
                    val body = StreamBody(type, asset.size, { bundle.open(asset.entryName) }) { tracker.add(it) }
                    api.call("POST", url, body, retrySafe = false, onRetry = { tracker.resetTo(mark) })
                } catch (e: PipelineException) {
                    val repeatable = e.code == ErrCode.NETWORK || e.code == ErrCode.SERVER
                    if (!repeatable || attempt > GitHubApi.MAX_NETWORK_RETRIES) throw e
                    tracker.resetTo(mark)
                    env.status(Msg(MsgKey.RETRY, listOf(attempt.toString(), GitHubApi.MAX_NETWORK_RETRIES.toString())))
                    env.sleep(3000L * attempt)
                    continue
                }
            }
            state.assetsDone.add(asset.name)
            tracker.add(ProgressTracker.REQ_WRITE)
            return
        }
    }

    companion object {
        /** Text files up to this size are sent inside the tree request, larger ones as blobs. */
        const val INLINE_MAX_BYTES = 512L * 1024
        const val TREE_BATCH_ENTRIES = 200
        const val TREE_BATCH_BYTES = 1536L * 1024

        /** Reading and hashing on the device is far cheaper than sending. */
        private const val HASH_DIVISOR = 8

        private val hexChars = "0123456789abcdef".toCharArray()

        fun ByteArray.toHex(): String {
            val out = CharArray(size * 2)
            for (i in indices) {
                val v = this[i].toInt() and 0xff
                out[i * 2] = hexChars[v ushr 4]
                out[i * 2 + 1] = hexChars[v and 0x0f]
            }
            return String(out)
        }

        /** The checksum Git itself uses for a file. */
        fun gitBlobSha(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.US_ASCII))
            digest.update(bytes)
            return digest.digest().toHex()
        }

        /**
         * True if the bytes are valid UTF-8 without NUL characters and survive the way through
         * a JSON string unchanged. Only such files may be sent as text.
         */
        fun isPlainText(bytes: ByteArray): Boolean {
            if (bytes.isEmpty()) return false
            if (bytes.any { it.toInt() == 0 }) return false
            return try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                val text = decoder.decode(ByteBuffer.wrap(bytes)).toString()
                text.toByteArray(Charsets.UTF_8).contentEquals(bytes)
            } catch (e: CharacterCodingException) {
                false
            }
        }
    }
}
