package app.githubautopilot.core

/** Everything the app needs to know about the repository page. */
data class RepoSettings(
    /** Empty means: the account the token belongs to. Otherwise an organisation name. */
    val owner: String = "",
    val name: String = "",
    val description: String = "",
    val homepage: String = "",
    val private: Boolean = false,
    val hasIssues: Boolean = true,
    val hasProjects: Boolean = true,
    val hasWiki: Boolean = true,
    val hasDiscussions: Boolean = false,
    /** If the repository already exists: continue and update it instead of stopping. */
    val updateIfExists: Boolean = false,
)

data class ReleaseSettings(
    val tag: String = "",
    val title: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val makeLatest: Boolean = true,
)

/** One complete job: which steps run and with which values. */
data class Plan(
    val repo: RepoSettings = RepoSettings(),
    val topics: List<String> = emptyList(),
    val commitMessage: String = DEFAULT_COMMIT_MESSAGE,
    val release: ReleaseSettings = ReleaseSettings(),
    val doRepo: Boolean = true,
    val doUpload: Boolean = true,
    val doTopics: Boolean = true,
    val doRelease: Boolean = true,
) {
    companion object {
        const val DEFAULT_COMMIT_MESSAGE = "Initial commit"
    }
}

enum class StepId { PREFLIGHT, REPO, UPLOAD, TOPICS, RELEASE }

enum class StepStatus { PENDING, RUNNING, DONE, SKIPPED, FAILED }

/** Status texts are sent as keys so that the user interface can translate them. */
enum class MsgKey {
    CHECK_TOKEN,
    CHECK_REPO,
    CREATE_REPO,
    UPDATE_REPO_SETTINGS,
    WAIT_REPO_READY,
    INIT_REPO,
    HASHING,
    UPLOAD_BLOB,
    CREATE_TREE,
    CREATE_COMMIT,
    UPDATE_BRANCH,
    NO_CHANGES,
    VERIFY,
    SET_TOPICS,
    CREATE_RELEASE,
    UPLOAD_ASSET,
    PUBLISH_RELEASE,
    WAIT_RATE_LIMIT,
    RETRY,
}

data class Msg(val key: MsgKey, val args: List<String> = emptyList())

enum class ErrCode {
    TOKEN_INVALID,
    NO_PERMISSION,
    NOT_FOUND_OR_NO_ACCESS,
    REPO_EXISTS,
    REPO_MISSING,
    TAG_EXISTS,
    VALIDATION,
    CONFLICT,
    VERIFY_FAILED,
    RATE_LIMIT,
    NETWORK,
    SERVER,
    WORKFLOW_PERMISSION,
    TIME_LIMIT,
    UNKNOWN,
}

class PipelineException(
    val code: ErrCode,
    val detail: String = "",
    cause: Throwable? = null,
) : Exception("$code: $detail", cause)

class CancelledException : Exception("cancelled")

data class RunResult(
    val repoUrl: String = "",
    val releaseUrl: String = "",
    val filesUploaded: Int = 0,
    val assetsUploaded: Int = 0,
    val commitSha: String = "",
)
