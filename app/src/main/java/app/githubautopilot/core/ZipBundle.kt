package app.githubautopilot.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Content of `autopilot.json`, the control file inside a release ZIP. */
data class ManifestData(
    val version: Int = 1,
    val repo: RepoSettings = RepoSettings(),
    val topics: List<String> = emptyList(),
    val commitMessage: String = "",
    val executable: Set<String> = emptySet(),
    val release: ReleaseSettings = ReleaseSettings(),
    val bodyFile: String = "",
)

object ManifestParser {
    const val FILE_NAME = "autopilot.json"
    const val SUPPORTED_VERSION = 1
    const val DEFAULT_NOTES_FILE = "RELEASE_NOTES.md"

    private fun JSONObject.str(vararg keys: String): String {
        for (key in keys) {
            if (has(key) && !isNull(key)) return optString(key, "").trim()
        }
        return ""
    }

    private fun JSONObject.bool(default: Boolean, vararg keys: String): Boolean {
        for (key in keys) {
            if (has(key) && !isNull(key)) return optBoolean(key, default)
        }
        return default
    }

    private fun JSONObject.strings(key: String): List<String> {
        if (!has(key) || isNull(key)) return emptyList()
        val array: JSONArray = optJSONArray(key) ?: return Rules.parseTopics(optString(key, ""))
        return (0 until array.length()).map { array.optString(it, "").trim() }.filter { it.isNotEmpty() }
    }

    /** @throws JSONException if the text is not a JSON object. */
    fun parse(text: String): ManifestData {
        val root = JSONObject(text.removePrefix("\uFEFF"))
        val repo = root.optJSONObject("repository") ?: root.optJSONObject("repo") ?: JSONObject()
        val commit = root.optJSONObject("commit") ?: JSONObject()
        val release = root.optJSONObject("release") ?: JSONObject()

        val visibility = repo.str("visibility").lowercase()
        val private = if (visibility.isNotEmpty()) visibility == "private" else repo.bool(false, "private")
        val ifExists = repo.str("if_exists").lowercase()
        val topicsSource = if (root.has("topics")) root else repo
        val latestRaw = release.str("make_latest", "latest").lowercase()

        return ManifestData(
            version = root.optInt("autopilot", root.optInt("autopilot_version", 1)),
            repo = RepoSettings(
                owner = repo.str("owner"),
                name = Rules.normalizeRepoName(repo.str("name")),
                description = repo.str("description").replace(Regex("\\s+"), " "),
                homepage = repo.str("homepage"),
                private = private,
                hasIssues = repo.bool(true, "has_issues", "issues"),
                hasProjects = repo.bool(true, "has_projects", "projects"),
                hasWiki = repo.bool(true, "has_wiki", "wiki"),
                hasDiscussions = repo.bool(false, "has_discussions", "discussions"),
                updateIfExists = ifExists == "update",
            ),
            topics = topicsSource.strings("topics").map { it.removePrefix("#").lowercase() }.distinct(),
            commitMessage = commit.str("message"),
            executable = commit.strings("executable").map { it.trimStart('/') }.toSet(),
            release = ReleaseSettings(
                tag = release.str("tag", "tag_name"),
                title = release.str("title", "name"),
                body = release.optStringOrEmpty("body", "notes"),
                draft = release.bool(false, "draft"),
                prerelease = release.bool(false, "prerelease"),
                makeLatest = latestRaw != "false",
            ),
            bodyFile = release.str("body_file", "notes_file").trimStart('/'),
        )
    }

    /** Like [str] but keeps line breaks and indentation of a longer text. */
    private fun JSONObject.optStringOrEmpty(vararg keys: String): String {
        for (key in keys) {
            if (has(key) && !isNull(key)) return optString(key, "")
        }
        return ""
    }
}

class RepoFile(val path: String, val entryName: String, val size: Long, val executable: Boolean)

class AssetFile(val name: String, val entryName: String, val size: Long)

enum class WarnCode {
    NO_MANIFEST,
    MANIFEST_INVALID,
    NEWER_FORMAT,
    JUNK_SKIPPED,
    GIT_DIR_SKIPPED,
    UNSAFE_PATH_SKIPPED,
    REPO_FILE_TOO_LARGE,
    ASSET_TOO_LARGE,
    ASSET_SUBFOLDER_IGNORED,
    ASSET_NAME_CHANGED,
    WORKFLOW_FILES,
    NOTES_FILE_MISSING,
    NO_README,
}

data class Warn(val code: WarnCode, val arg: String = "")

/** An opened ZIP together with the result of its analysis. */
class ZipBundle internal constructor(
    val file: File,
    private val zip: ZipFile,
    /** True if the ZIP has the `repo/` + `release/` layout. */
    val structured: Boolean,
    val manifest: ManifestData?,
    val repoFiles: List<RepoFile>,
    val assets: List<AssetFile>,
    val warnings: List<Warn>,
) : Closeable {
    val repoBytes: Long = repoFiles.sumOf { it.size }
    val assetBytes: Long = assets.sumOf { it.size }
    val hasWorkflowFiles: Boolean = repoFiles.any { it.path.startsWith(".github/workflows/") }

    /** Problems that make an upload pointless; the user interface refuses to start. */
    val blocking: List<Warn> = warnings.filter { it.code == WarnCode.REPO_FILE_TOO_LARGE || it.code == WarnCode.ASSET_TOO_LARGE }

    fun open(entryName: String): InputStream {
        val entry = zip.getEntry(entryName) ?: throw java.io.FileNotFoundException(entryName)
        return zip.getInputStream(entry)
    }

    override fun close() {
        runCatching { zip.close() }
    }
}

object ZipAnalyzer {
    private val junkNames = setOf(".DS_Store", "Thumbs.db", "desktop.ini")
    private const val MAX_ENTRIES = 50_000

    private class Item(val entry: ZipEntry, val path: String)

    fun open(file: File): ZipBundle {
        val zip = try {
            ZipFile(file)
        } catch (e: IllegalArgumentException) {
            // File names that are not UTF-8 (old Windows tools).
            ZipFile(file, Charset.forName("CP437"))
        }
        try {
            return analyze(file, zip)
        } catch (e: Throwable) {
            runCatching { zip.close() }
            throw e
        }
    }

    private fun analyze(file: File, zip: ZipFile): ZipBundle {
        val warnings = ArrayList<Warn>()
        var junk = 0
        var unsafe = 0
        val items = ArrayList<Item>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory) continue
            val path = entry.name.replace('\\', '/').removePrefix("./")
            val segments = path.split('/')
            if (path.isEmpty() || path.startsWith("/") || segments.any { it == ".." || it == "." || it.isEmpty() } ||
                path.any { it < ' ' } || (path.length > 1 && path[1] == ':')
            ) {
                unsafe++
                continue
            }
            if (segments.first() == "__MACOSX" || segments.last() in junkNames) {
                junk++
                continue
            }
            items.add(Item(entry, path))
            if (items.size > MAX_ENTRIES) throw java.util.zip.ZipException("too many entries")
        }

        // Where is the control file? Directly in the ZIP or inside at most two wrapping folders.
        val manifestItem = items
            .filter { it.path.substringAfterLast('/') == ManifestParser.FILE_NAME && it.path.count { c -> c == '/' } <= 2 }
            .minByOrNull { it.path.count { c -> c == '/' } }

        var root = ""
        var manifest: ManifestData? = null
        if (manifestItem != null) {
            root = manifestItem.path.removeSuffix(ManifestParser.FILE_NAME)
            try {
                val text = zip.getInputStream(manifestItem.entry).use { it.readBytes().toString(Charsets.UTF_8) }
                manifest = ManifestParser.parse(text)
                if (manifest.version > ManifestParser.SUPPORTED_VERSION) warnings.add(Warn(WarnCode.NEWER_FORMAT, manifest.version.toString()))
            } catch (e: JSONException) {
                warnings.add(Warn(WarnCode.MANIFEST_INVALID, e.message.orEmpty().take(200)))
            }
        } else {
            val tops = items.map { it.path.substringBefore('/', "") }.toSet()
            if (tops.size == 1 && tops.first().isNotEmpty() && tops.first() != "repo" && tops.first() != "release") {
                root = tops.first() + "/"
            }
            warnings.add(Warn(WarnCode.NO_MANIFEST))
        }

        val inRoot = items.filter { it.path.startsWith(root) }.map { Item(it.entry, it.path.removePrefix(root)) }
        val structured = manifestItem != null || inRoot.any { it.path.startsWith("repo/") }

        val repoSource: List<Item>
        val assetSource: List<Item>
        if (structured) {
            repoSource = inRoot.filter { it.path.startsWith("repo/") }.map { Item(it.entry, it.path.removePrefix("repo/")) }
            assetSource = inRoot.filter { it.path.startsWith("release/") }.map { Item(it.entry, it.path.removePrefix("release/")) }
        } else {
            repoSource = inRoot
            assetSource = emptyList()
        }

        var gitDir = 0
        val executable = manifest?.executable.orEmpty()
        val repoFiles = LinkedHashMap<String, RepoFile>()
        for (item in repoSource) {
            if (item.path.split('/').any { it == ".git" }) {
                gitDir++
                continue
            }
            val size = item.entry.size.coerceAtLeast(0)
            if (size > Rules.MAX_REPO_FILE_BYTES) warnings.add(Warn(WarnCode.REPO_FILE_TOO_LARGE, item.path))
            val name = item.path.substringAfterLast('/')
            val exec = item.path in executable || name == "gradlew" || name.endsWith(".sh")
            repoFiles[item.path] = RepoFile(item.path, item.entry.name, size, exec)
        }

        var nested = 0
        val assets = LinkedHashMap<String, AssetFile>()
        for (item in assetSource) {
            if (item.path.contains('/')) {
                nested++
                continue
            }
            val size = item.entry.size.coerceAtLeast(0)
            if (size > Rules.MAX_ASSET_BYTES) warnings.add(Warn(WarnCode.ASSET_TOO_LARGE, item.path))
            if (!Rules.isSafeAssetName(item.path)) warnings.add(Warn(WarnCode.ASSET_NAME_CHANGED, item.path))
            assets[item.path] = AssetFile(item.path, item.entry.name, size)
        }

        // Release notes from a separate file.
        if (manifest != null && manifest.release.body.isBlank()) {
            val wanted = manifest.bodyFile.ifEmpty { ManifestParser.DEFAULT_NOTES_FILE }
            val notes = inRoot.firstOrNull { it.path == wanted }
            if (notes != null) {
                val text = zip.getInputStream(notes.entry).use { it.readBytes().toString(Charsets.UTF_8) }
                    .removePrefix("\uFEFF").replace("\r\n", "\n").trim()
                manifest = manifest.copy(release = manifest.release.copy(body = text))
            } else if (manifest.bodyFile.isNotEmpty()) {
                warnings.add(Warn(WarnCode.NOTES_FILE_MISSING, manifest.bodyFile))
            }
        }

        if (junk > 0) warnings.add(Warn(WarnCode.JUNK_SKIPPED, junk.toString()))
        if (unsafe > 0) warnings.add(Warn(WarnCode.UNSAFE_PATH_SKIPPED, unsafe.toString()))
        if (gitDir > 0) warnings.add(Warn(WarnCode.GIT_DIR_SKIPPED, gitDir.toString()))
        if (nested > 0) warnings.add(Warn(WarnCode.ASSET_SUBFOLDER_IGNORED, nested.toString()))
        if (repoFiles.keys.any { it.startsWith(".github/workflows/") }) warnings.add(Warn(WarnCode.WORKFLOW_FILES))
        if (repoFiles.isNotEmpty() && repoFiles.keys.none { it.substringBeforeLast('.').equals("README", ignoreCase = true) }) {
            warnings.add(Warn(WarnCode.NO_README))
        }

        return ZipBundle(file, zip, structured, manifest, repoFiles.values.toList(), assets.values.toList(), warnings)
    }
}
