package app.githubautopilot.core

/** Limits and naming rules of GitHub that are checked before anything is sent. */
object Rules {
    const val MAX_DESCRIPTION = 350
    const val MAX_TOPICS = 20
    const val MAX_TOPIC_LENGTH = 50
    const val MAX_REPO_NAME = 100

    /** GitHub blocks files larger than 100 MiB inside a repository. */
    const val MAX_REPO_FILE_BYTES = 100L * 1024 * 1024

    /** Each release file must be smaller than 2 GiB. */
    const val MAX_ASSET_BYTES = 2L * 1024 * 1024 * 1024 - 1

    private val repoNameRegex = Regex("[A-Za-z0-9._-]+")
    private val topicRegex = Regex("[a-z0-9][a-z0-9-]*")
    private val ownerRegex = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})")
    private val assetSafeRegex = Regex("[A-Za-z0-9._-]+")

    /** GitHub replaces every run of other characters by a hyphen; the app does the same up front. */
    fun normalizeRepoName(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').take(MAX_REPO_NAME)

    fun isValidRepoName(name: String): Boolean =
        name.isNotEmpty() && name.length <= MAX_REPO_NAME && repoNameRegex.matches(name) &&
            name != "." && name != ".." && !name.endsWith(".git", ignoreCase = true)

    fun isValidOwner(owner: String): Boolean = owner.isEmpty() || ownerRegex.matches(owner)

    /** Topics may be separated by spaces, commas, semicolons or line breaks. */
    fun parseTopics(raw: String): List<String> =
        raw.split(Regex("[\\s,;]+"))
            .map { it.trim().removePrefix("#").lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun isValidTopic(topic: String): Boolean =
        topic.length <= MAX_TOPIC_LENGTH && topicRegex.matches(topic)

    /** The rules of `git check-ref-format`, reduced to what matters for a tag name. */
    fun isValidTag(tag: String): Boolean {
        if (tag.isEmpty() || tag.length > 200) return false
        if (tag.startsWith("-") || tag.startsWith("/") || tag.endsWith("/") || tag.endsWith(".")) return false
        if (tag.endsWith(".lock") || tag.contains("..") || tag.contains("//") || tag.contains("@{")) return false
        if (tag == "@") return false
        return tag.none { it <= ' ' || it == '\u007f' || it in "~^:?*[\\" }
    }

    /** GitHub renames release files that contain other characters. */
    fun isSafeAssetName(name: String): Boolean =
        assetSafeRegex.matches(name) && !name.startsWith(".") && !name.endsWith(".")

    fun contentTypeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "aab" -> "application/octet-stream"
        "gz", "tgz" -> "application/gzip"
        "7z" -> "application/x-7z-compressed"
        "pdf" -> "application/pdf"
        "txt", "md", "sha256", "asc", "sig" -> "text/plain"
        "json" -> "application/json"
        "exe", "msi" -> "application/octet-stream"
        "jar" -> "application/java-archive"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        else -> "application/octet-stream"
    }
}
