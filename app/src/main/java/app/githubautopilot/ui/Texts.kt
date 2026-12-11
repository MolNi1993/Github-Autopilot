package app.githubautopilot.ui

import android.content.Context
import app.githubautopilot.R
import app.githubautopilot.core.ErrCode
import app.githubautopilot.core.Msg
import app.githubautopilot.core.MsgKey
import app.githubautopilot.core.Problem
import app.githubautopilot.core.ProblemCode
import app.githubautopilot.core.StepId
import app.githubautopilot.core.StepStatus
import app.githubautopilot.core.Warn
import app.githubautopilot.core.WarnCode

/** Turns the keys used by the core into text in the chosen language. */
object Texts {
    private fun Context.fmt(id: Int, args: List<String>): String = getString(id, *args.toTypedArray())

    fun message(context: Context, msg: Msg): String {
        val id = when (msg.key) {
            MsgKey.CHECK_TOKEN -> R.string.msg_check_token
            MsgKey.CHECK_REPO -> R.string.msg_check_repo
            MsgKey.CREATE_REPO -> R.string.msg_create_repo
            MsgKey.UPDATE_REPO_SETTINGS -> R.string.msg_update_repo
            MsgKey.WAIT_REPO_READY -> R.string.msg_wait_repo
            MsgKey.INIT_REPO -> R.string.msg_init_repo
            MsgKey.HASHING -> R.string.msg_hashing
            MsgKey.UPLOAD_BLOB -> R.string.msg_upload_blob
            MsgKey.CREATE_TREE -> R.string.msg_create_tree
            MsgKey.CREATE_COMMIT -> R.string.msg_create_commit
            MsgKey.UPDATE_BRANCH -> R.string.msg_update_branch
            MsgKey.NO_CHANGES -> R.string.msg_no_changes
            MsgKey.VERIFY -> R.string.msg_verify
            MsgKey.SET_TOPICS -> R.string.msg_set_topics
            MsgKey.CREATE_RELEASE -> R.string.msg_create_release
            MsgKey.UPLOAD_ASSET -> R.string.msg_upload_asset
            MsgKey.PUBLISH_RELEASE -> R.string.msg_publish_release
            MsgKey.WAIT_RATE_LIMIT -> R.string.msg_wait_limit
            MsgKey.RETRY -> R.string.msg_retry
        }
        return context.fmt(id, msg.args)
    }

    /** The explanation in the user's language; the technical detail from GitHub is shown separately. */
    fun error(context: Context, code: ErrCode, detail: String): String = when (code) {
        ErrCode.TOKEN_INVALID -> context.getString(R.string.err_token_invalid)
        ErrCode.NO_PERMISSION -> context.getString(R.string.err_no_permission)
        ErrCode.NOT_FOUND_OR_NO_ACCESS -> context.getString(R.string.err_not_found)
        ErrCode.REPO_EXISTS -> context.getString(R.string.err_repo_exists, detail)
        ErrCode.REPO_MISSING -> context.getString(R.string.err_repo_missing, detail)
        ErrCode.TAG_EXISTS -> context.getString(R.string.err_tag_exists, detail)
        ErrCode.VALIDATION -> context.getString(R.string.err_validation)
        ErrCode.CONFLICT -> context.getString(R.string.err_conflict)
        ErrCode.VERIFY_FAILED -> context.getString(R.string.err_verify)
        ErrCode.RATE_LIMIT -> context.getString(R.string.err_rate_limit)
        ErrCode.NETWORK -> context.getString(R.string.err_network)
        ErrCode.SERVER -> context.getString(R.string.err_server)
        ErrCode.WORKFLOW_PERMISSION -> context.getString(R.string.err_workflow)
        ErrCode.TIME_LIMIT -> context.getString(R.string.err_time_limit)
        ErrCode.UNKNOWN -> context.getString(R.string.err_unknown)
    }

    /** True if [error] already contains the detail, so that it is not shown twice. */
    fun detailIsInText(code: ErrCode): Boolean =
        code == ErrCode.REPO_EXISTS || code == ErrCode.REPO_MISSING || code == ErrCode.TAG_EXISTS

    fun warning(context: Context, warn: Warn): String = when (warn.code) {
        WarnCode.NO_MANIFEST -> context.getString(R.string.warn_no_manifest)
        WarnCode.MANIFEST_INVALID -> context.getString(R.string.warn_manifest_invalid, warn.arg)
        WarnCode.NEWER_FORMAT -> context.getString(R.string.warn_newer_format, warn.arg)
        WarnCode.JUNK_SKIPPED -> context.getString(R.string.warn_junk_skipped, warn.arg)
        WarnCode.GIT_DIR_SKIPPED -> context.getString(R.string.warn_git_dir, warn.arg)
        WarnCode.UNSAFE_PATH_SKIPPED -> context.getString(R.string.warn_unsafe_path, warn.arg)
        WarnCode.REPO_FILE_TOO_LARGE -> context.getString(R.string.warn_repo_file_too_large, warn.arg)
        WarnCode.ASSET_TOO_LARGE -> context.getString(R.string.warn_asset_too_large, warn.arg)
        WarnCode.ASSET_SUBFOLDER_IGNORED -> context.getString(R.string.warn_asset_subfolder, warn.arg)
        WarnCode.ASSET_NAME_CHANGED -> context.getString(R.string.warn_asset_name, warn.arg)
        WarnCode.WORKFLOW_FILES -> context.getString(R.string.warn_workflow)
        WarnCode.NOTES_FILE_MISSING -> context.getString(R.string.warn_notes_missing, warn.arg)
        WarnCode.NO_README -> context.getString(R.string.warn_no_readme)
    }

    fun problem(context: Context, problem: Problem): String = when (problem.code) {
        ProblemCode.NO_TOKEN -> context.getString(R.string.prob_no_token)
        ProblemCode.NO_ZIP -> context.getString(R.string.prob_no_zip)
        ProblemCode.NO_STEP -> context.getString(R.string.prob_no_step)
        ProblemCode.NAME_EMPTY -> context.getString(R.string.prob_name_empty)
        ProblemCode.NAME_INVALID -> context.getString(R.string.prob_name_invalid)
        ProblemCode.OWNER_INVALID -> context.getString(R.string.prob_owner_invalid)
        ProblemCode.DESCRIPTION_LONG -> context.getString(R.string.prob_description_long)
        ProblemCode.HOMEPAGE_INVALID -> context.getString(R.string.prob_homepage)
        ProblemCode.NO_FILES -> context.getString(R.string.prob_no_files)
        ProblemCode.TOO_LARGE -> context.getString(R.string.prob_too_large)
        ProblemCode.TOPICS_MANY -> context.getString(R.string.prob_topics_many)
        ProblemCode.TOPIC_INVALID -> context.getString(R.string.prob_topic_invalid, problem.arg)
        ProblemCode.TAG_EMPTY -> context.getString(R.string.prob_tag_empty)
        ProblemCode.TAG_INVALID -> context.getString(R.string.prob_tag_invalid)
        ProblemCode.BODY_LONG -> context.getString(R.string.prob_body_long)
    }

    fun step(context: Context, id: StepId): String = context.getString(
        when (id) {
            StepId.PREFLIGHT -> R.string.step_preflight
            StepId.REPO -> R.string.step_repo
            StepId.UPLOAD -> R.string.step_upload
            StepId.TOPICS -> R.string.step_topics
            StepId.RELEASE -> R.string.step_release
        },
    )

    fun status(context: Context, status: StepStatus): String = context.getString(
        when (status) {
            StepStatus.PENDING -> R.string.status_pending
            StepStatus.RUNNING -> R.string.status_running
            StepStatus.DONE -> R.string.status_done
            StepStatus.SKIPPED -> R.string.status_skipped
            StepStatus.FAILED -> R.string.status_failed
        },
    )
}
