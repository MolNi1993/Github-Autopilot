package app.githubautopilot.core

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A small in-memory imitation of the GitHub endpoints the app uses. */
class FakeGitHub : Dispatcher() {
    class Asset(val id: Long, val name: String, var bytes: ByteArray, var state: String = "uploaded")
    class Release(val id: Long, var tag: String, var name: String, var body: String, var draft: Boolean, var prerelease: Boolean, var target: String) {
        val assets = ArrayList<Asset>()
        var makeLatest = ""
    }
    class Commit(val tree: String, val parents: List<String>, val message: String)
    class Repo(val owner: String, val name: String) {
        var description = ""
        var homepage = ""
        var private = false
        var hasIssues = true
        var hasProjects = true
        var hasWiki = true
        var hasDiscussions = false
        var defaultBranch = "main"
        val blobs = HashMap<String, ByteArray>()
        val trees = HashMap<String, Map<String, Pair<String, String>>>()
        val commits = HashMap<String, Commit>()
        val refs = HashMap<String, String>()
        var topics: List<String> = emptyList()
        val releases = ArrayList<Release>()
        var forcedUpdates = 0
        var createdAt: java.time.Instant = java.time.Instant.now().minusSeconds(86_400 * 30)
    }

    val server = MockWebServer()
    val repos = HashMap<String, Repo>()
    val log = ArrayList<String>()
    var login = "octo-test"
    var scopes: String? = "repo, workflow"
    var token = "test-token"
    private var counter = 100L

    /** Returning a response here replaces the normal answer once the hook matches. */
    var intercept: ((RecordedRequest, String) -> MockResponse?)? = null

    /** Simulates a server that changes text sent inside a tree request. */
    var corruptInlineText = false

    init {
        server.dispatcher = this
        server.start()
    }

    val baseUrl: String get() = server.url("/").toString().trimEnd('/')

    fun count(prefix: String): Int = synchronized(log) { log.count { it.startsWith(prefix) } }

    fun addRepo(owner: String, name: String, files: Map<String, ByteArray>? = emptyMap()): Repo {
        val repo = Repo(owner, name)
        repos["$owner/$name".lowercase()] = repo
        if (files != null) {
            val tree = HashMap<String, Pair<String, String>>()
            for ((path, bytes) in files) {
                val sha = Pipeline.gitBlobSha(bytes)
                repo.blobs[sha] = bytes
                tree[path] = "100644" to sha
            }
            val treeSha = storeTree(repo, tree)
            val commit = storeCommit(repo, Commit(treeSha, emptyList(), "old"))
            repo.refs["heads/main"] = commit
        }
        return repo
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun storeTree(repo: Repo, tree: Map<String, Pair<String, String>>): String {
        val sha = sha1("tree:" + tree.toSortedMap().entries.joinToString("\n") { "${it.key} ${it.value.first} ${it.value.second}" })
        repo.trees[sha] = tree
        return sha
    }

    private fun storeCommit(repo: Repo, commit: Commit): String {
        val sha = sha1("commit:${commit.tree}:${commit.parents}:${commit.message}:${counter++}")
        repo.commits[sha] = commit
        return sha
    }

    private fun json(code: Int, body: Any): MockResponse =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setHeader("x-ratelimit-remaining", "4900")
            .setHeader("Date", java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC)))
            .setBody(body.toString())

    private fun error(code: Int, message: String): MockResponse = json(code, JSONObject().put("message", message))

    private fun repoJson(repo: Repo): JSONObject = JSONObject()
        .put("name", repo.name)
        .put("full_name", "${repo.owner}/${repo.name}")
        .put("owner", JSONObject().put("login", repo.owner))
        .put("html_url", "https://github.example/${repo.owner}/${repo.name}")
        .put("default_branch", repo.defaultBranch)
        .put("private", repo.private)
        .put("description", repo.description)
        .put("created_at", repo.createdAt.truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString())
        .put("permissions", JSONObject().put("push", true))

    private fun releaseJson(repo: Repo, release: Release): JSONObject = JSONObject()
        .put("id", release.id)
        .put("tag_name", release.tag)
        .put("name", release.name)
        .put("body", release.body)
        .put("draft", release.draft)
        .put("prerelease", release.prerelease)
        .put("html_url", "https://github.example/${repo.owner}/${repo.name}/releases/tag/" + if (release.draft) "untagged-${release.id}" else release.tag)
        .put("upload_url", "$baseUrl/upload/repos/${repo.owner}/${repo.name}/releases/${release.id}/assets{?name,label}")
        .put("assets", JSONArray(release.assets.map { assetJson(it) }))

    private fun assetJson(asset: Asset): JSONObject =
        JSONObject().put("id", asset.id).put("name", asset.name).put("size", asset.bytes.size).put("state", asset.state)

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath
        val line = "${request.method} $path"
        synchronized(log) { log.add(line) }
        if (request.getHeader("Authorization") != "Bearer $token") return error(401, "Bad credentials")
        if (request.getHeader("X-GitHub-Api-Version").isNullOrEmpty()) return error(400, "missing api version")
        intercept?.invoke(request, line)?.let { return it }
        return try {
            route(request, path)
        } catch (e: Exception) {
            error(500, "fake crashed: $e")
        }
    }

    private fun route(request: RecordedRequest, path: String): MockResponse {
        val method = request.method
        val parts = path.trim('/').split('/')
        if (path == "/user" && method == "GET") {
            val response = json(200, JSONObject().put("login", login))
            scopes?.let { response.setHeader("x-oauth-scopes", it) }
            return response
        }
        if (method == "POST" && (path == "/user/repos" || (parts.size == 3 && parts[0] == "orgs" && parts[2] == "repos"))) {
            val body = JSONObject(request.body.readUtf8())
            val owner = if (path == "/user/repos") login else parts[1]
            val name = body.getString("name")
            if (repos.containsKey("$owner/$name".lowercase())) {
                return json(422, JSONObject().put("message", "Repository creation failed.").put("errors", JSONArray().put(JSONObject().put("message", "name already exists on this account"))))
            }
            val repo = addRepo(owner, name, if (body.optBoolean("auto_init")) mapOf("README.md" to "# $name\n".toByteArray()) else null)
            repo.createdAt = java.time.Instant.now()
            repo.description = body.optString("description")
            repo.homepage = body.optString("homepage")
            repo.private = body.optBoolean("private")
            repo.hasIssues = body.optBoolean("has_issues", true)
            repo.hasProjects = body.optBoolean("has_projects", true)
            repo.hasWiki = body.optBoolean("has_wiki", true)
            repo.hasDiscussions = body.optBoolean("has_discussions", false)
            return json(201, repoJson(repo))
        }
        val uploadPrefix = if (parts.firstOrNull() == "upload") 1 else 0
        if (parts.size < uploadPrefix + 3 || parts[uploadPrefix] != "repos") return error(404, "Not Found")
        val repo = repos["${parts[uploadPrefix + 1]}/${parts[uploadPrefix + 2]}".lowercase()] ?: return error(404, "Not Found")
        val rest = parts.drop(uploadPrefix + 3)

        if (uploadPrefix == 1) {
            val release = repo.releases.first { it.id == rest[1].toLong() }
            val name = request.requestUrl!!.queryParameter("name")!!
            if (release.assets.any { it.name == name }) {
                return json(422, JSONObject().put("message", "Validation Failed").put("errors", JSONArray().put(JSONObject().put("code", "already_exists"))))
            }
            val asset = Asset(counter++, name, request.body.readByteArray())
            release.assets.add(asset)
            return json(201, assetJson(asset))
        }

        when {
            rest.isEmpty() && method == "GET" -> return json(200, repoJson(repo))
            rest.isEmpty() && method == "PATCH" -> {
                val body = JSONObject(request.body.readUtf8())
                if (body.has("description")) repo.description = body.getString("description")
                if (body.has("homepage")) repo.homepage = body.getString("homepage")
                if (body.has("has_wiki")) repo.hasWiki = body.getBoolean("has_wiki")
                if (body.has("has_discussions")) repo.hasDiscussions = body.getBoolean("has_discussions")
                return json(200, repoJson(repo))
            }
            rest == listOf("topics") && method == "PUT" -> {
                val names = JSONObject(request.body.readUtf8()).getJSONArray("names")
                repo.topics = (0 until names.length()).map { names.getString(it) }
                return json(200, JSONObject().put("names", names))
            }
            rest.firstOrNull() == "contents" && method == "PUT" -> {
                val body = JSONObject(request.body.readUtf8())
                val bytes = java.util.Base64.getDecoder().decode(body.getString("content"))
                val sha = Pipeline.gitBlobSha(bytes)
                repo.blobs[sha] = bytes
                val tree = storeTree(repo, mapOf(rest.drop(1).joinToString("/") to ("100644" to sha)))
                repo.refs["heads/${repo.defaultBranch}"] = storeCommit(repo, Commit(tree, emptyList(), body.getString("message")))
                return json(201, JSONObject().put("content", JSONObject().put("sha", sha)))
            }
            rest.firstOrNull() == "git" -> return git(request, repo, rest.drop(1))
            rest.firstOrNull() == "releases" -> return releases(request, repo, rest.drop(1))
        }
        return error(404, "Not Found")
    }

    private fun git(request: RecordedRequest, repo: Repo, rest: List<String>): MockResponse {
        val method = request.method
        when {
            rest.firstOrNull() == "ref" && method == "GET" -> {
                if (repo.refs.isEmpty()) return error(409, "Git Repository is empty.")
                val sha = repo.refs[rest.drop(1).joinToString("/")] ?: return error(404, "Not Found")
                return json(200, JSONObject().put("object", JSONObject().put("sha", sha)))
            }
            rest.firstOrNull() == "refs" && method == "PATCH" -> {
                val name = rest.drop(1).joinToString("/")
                val current = repo.refs[name] ?: return error(422, "Reference does not exist")
                val body = JSONObject(request.body.readUtf8())
                val sha = body.getString("sha")
                val commit = repo.commits[sha] ?: return error(422, "Object does not exist")
                val force = body.optBoolean("force", false)
                if (!force && current !in commit.parents) return error(422, "Update is not a fast forward")
                if (force) repo.forcedUpdates++
                repo.refs[name] = sha
                return json(200, JSONObject().put("object", JSONObject().put("sha", sha)))
            }
            rest == listOf("blobs") && method == "POST" -> {
                if (repo.refs.isEmpty()) return error(409, "Git Repository is empty.")
                val body = JSONObject(request.body.readUtf8())
                val bytes = if (body.optString("encoding") == "base64") java.util.Base64.getDecoder().decode(body.getString("content"))
                else body.getString("content").toByteArray()
                val sha = Pipeline.gitBlobSha(bytes)
                repo.blobs[sha] = bytes
                return json(201, JSONObject().put("sha", sha))
            }
            rest == listOf("trees") && method == "POST" -> {
                if (repo.refs.isEmpty()) return error(409, "Git Repository is empty.")
                val body = JSONObject(request.body.readUtf8())
                val tree = HashMap<String, Pair<String, String>>()
                if (body.has("base_tree")) tree.putAll(repo.trees[body.getString("base_tree")] ?: return error(422, "base_tree not found"))
                val entries = body.getJSONArray("tree")
                for (i in 0 until entries.length()) {
                    val entry = entries.getJSONObject(i)
                    val sha = if (entry.has("content")) {
                        var text = entry.getString("content")
                        if (corruptInlineText) text = text.replace("\r\n", "\n")
                        val bytes = text.toByteArray()
                        Pipeline.gitBlobSha(bytes).also { repo.blobs[it] = bytes }
                    } else {
                        entry.getString("sha").also { if (it !in repo.blobs) return error(422, "tree.sha $it is not a valid blob") }
                    }
                    tree[entry.getString("path")] = entry.getString("mode") to sha
                }
                return json(201, JSONObject().put("sha", storeTree(repo, tree)))
            }
            rest.firstOrNull() == "trees" && method == "GET" -> {
                val tree = repo.trees[rest[1]] ?: return error(404, "Not Found")
                val items = JSONArray()
                for ((path, value) in tree) items.put(JSONObject().put("path", path).put("mode", value.first).put("type", "blob").put("sha", value.second))
                return json(200, JSONObject().put("sha", rest[1]).put("tree", items).put("truncated", false))
            }
            rest == listOf("commits") && method == "POST" -> {
                val body = JSONObject(request.body.readUtf8())
                if (body.getString("tree") !in repo.trees) return error(422, "Tree SHA does not exist")
                val parents = body.optJSONArray("parents") ?: JSONArray()
                val commit = Commit(body.getString("tree"), (0 until parents.length()).map { parents.getString(it) }, body.getString("message"))
                return json(201, JSONObject().put("sha", storeCommit(repo, commit)))
            }
            rest.firstOrNull() == "commits" && method == "GET" -> {
                val commit = repo.commits[rest[1]] ?: return error(404, "Not Found")
                return json(200, JSONObject().put("sha", rest[1]).put("tree", JSONObject().put("sha", commit.tree)))
            }
        }
        return error(404, "Not Found")
    }

    private fun releases(request: RecordedRequest, repo: Repo, rest: List<String>): MockResponse {
        val method = request.method
        when {
            rest.isEmpty() && method == "GET" -> return json(200, JSONArray(repo.releases.map { releaseJson(repo, it) }))
            rest.isEmpty() && method == "POST" -> {
                val body = JSONObject(request.body.readUtf8())
                val tag = body.getString("tag_name")
                if (repo.releases.any { !it.draft && it.tag == tag }) return error(422, "already_exists")
                val release = Release(counter++, tag, body.optString("name"), body.optString("body"), body.optBoolean("draft"), body.optBoolean("prerelease"), body.optString("target_commitish"))
                repo.releases.add(release)
                return json(201, releaseJson(repo, release))
            }
            rest.firstOrNull() == "tags" && method == "GET" -> {
                val tag = rest.drop(1).joinToString("/")
                val release = repo.releases.firstOrNull { !it.draft && it.tag == tag } ?: return error(404, "Not Found")
                return json(200, releaseJson(repo, release))
            }
            rest.firstOrNull() == "assets" && method == "DELETE" -> {
                repo.releases.forEach { r -> r.assets.removeAll { it.id == rest[1].toLong() } }
                return MockResponse().setResponseCode(204)
            }
            rest.size == 2 && rest[1] == "assets" && method == "GET" -> {
                val release = repo.releases.firstOrNull { it.id == rest[0].toLong() } ?: return error(404, "Not Found")
                return json(200, JSONArray(release.assets.map { assetJson(it) }))
            }
            rest.size == 1 && method == "GET" -> {
                val release = repo.releases.firstOrNull { it.id == rest[0].toLong() } ?: return error(404, "Not Found")
                return json(200, releaseJson(repo, release))
            }
            rest.size == 1 && method == "PATCH" -> {
                val release = repo.releases.firstOrNull { it.id == rest[0].toLong() } ?: return error(404, "Not Found")
                val body = JSONObject(request.body.readUtf8())
                if (body.has("tag_name")) release.tag = body.getString("tag_name")
                if (body.has("name")) release.name = body.getString("name")
                if (body.has("body")) release.body = body.getString("body")
                if (body.has("draft")) release.draft = body.getBoolean("draft")
                if (body.has("prerelease")) release.prerelease = body.getBoolean("prerelease")
                if (body.has("make_latest")) release.makeLatest = body.getString("make_latest")
                return json(200, releaseJson(repo, release))
            }
        }
        return error(404, "Not Found")
    }

    fun disconnect(): MockResponse = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)

    fun stop() = server.shutdown()
}

/** Clock, waiting and log for tests: waiting costs no real time. */
class FakeEnv : Env {
    val lines = ArrayList<String>()
    val statuses = ArrayList<Msg>()
    var time = 1_000_000L
    var slept = 0L
    @Volatile var cancelled = false
    var cancelWhen: (() -> Boolean)? = null

    override fun log(line: String) { lines.add(line) }
    override fun now(): Long = time
    override fun sleep(ms: Long) {
        checkCancelled()
        time += ms
        slept += ms
    }
    override fun checkCancelled() {
        if (cancelWhen?.invoke() == true) cancelled = true
        if (cancelled) throw CancelledException()
    }
    override fun status(msg: Msg) { statuses.add(msg) }
}

class RecordingListener : Pipeline.Listener {
    val steps = LinkedHashMap<StepId, StepStatus>()
    val messages = ArrayList<Msg>()
    override fun onStep(id: StepId, status: StepStatus) { steps[id] = status }
    override fun onMessage(msg: Msg) { messages.add(msg) }
}

object TestZips {
    fun write(file: File, entries: Map<String, ByteArray>): File {
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    fun random(size: Int, seed: Long): ByteArray = ByteArray(size).also { java.util.Random(seed).nextBytes(it) }
}
