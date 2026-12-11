package app.githubautopilot.core

/** The values shown in the form, as text the way the user types them. */
data class FormState(
    val owner: String = "",
    val name: String = "",
    val description: String = "",
    val homepage: String = "",
    val private: Boolean = false,
    val hasIssues: Boolean = true,
    val hasProjects: Boolean = true,
    val hasWiki: Boolean = true,
    val hasDiscussions: Boolean = false,
    val updateIfExists: Boolean = false,
    val topics: String = "",
    val commitMessage: String = Plan.DEFAULT_COMMIT_MESSAGE,
    val tag: String = "",
    val title: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val makeLatest: Boolean = true,
    val doRepo: Boolean = true,
    val doUpload: Boolean = true,
    val doTopics: Boolean = true,
    val doRelease: Boolean = true,
) {
    val topicList: List<String> get() = Rules.parseTopics(topics)

    fun toPlan(): Plan = Plan(
        repo = RepoSettings(
            owner = owner.trim(),
            name = name.trim(),
            description = description.trim(),
            homepage = homepage.trim(),
            private = private,
            hasIssues = hasIssues,
            hasProjects = hasProjects,
            hasWiki = hasWiki,
            hasDiscussions = hasDiscussions,
            updateIfExists = updateIfExists,
        ),
        topics = topicList,
        commitMessage = commitMessage.trim(),
        release = ReleaseSettings(
            tag = tag.trim(),
            title = title.trim(),
            body = body,
            draft = draft,
            prerelease = prerelease,
            makeLatest = makeLatest,
        ),
        doRepo = doRepo,
        doUpload = doUpload,
        doTopics = doTopics,
        doRelease = doRelease,
    )

    companion object {
        const val MAX_RELEASE_BODY = 125_000

        /** Pre-fills the form from the control file; without one only the sensible switches are set. */
        fun from(bundle: ZipBundle): FormState {
            val m = bundle.manifest
            val base = FormState(
                doUpload = bundle.repoFiles.isNotEmpty(),
                doTopics = m != null && m.topics.isNotEmpty(),
                doRelease = m != null && (m.release.tag.isNotEmpty() || bundle.assets.isNotEmpty()),
            )
            if (m == null) return base.copy(doRelease = bundle.assets.isNotEmpty())
            return base.copy(
                owner = m.repo.owner,
                name = m.repo.name,
                description = m.repo.description,
                homepage = m.repo.homepage,
                private = m.repo.private,
                hasIssues = m.repo.hasIssues,
                hasProjects = m.repo.hasProjects,
                hasWiki = m.repo.hasWiki,
                hasDiscussions = m.repo.hasDiscussions,
                updateIfExists = m.repo.updateIfExists,
                topics = m.topics.joinToString(" "),
                commitMessage = m.commitMessage.ifBlank { Plan.DEFAULT_COMMIT_MESSAGE },
                tag = m.release.tag,
                title = m.release.title,
                body = m.release.body,
                draft = m.release.draft,
                prerelease = m.release.prerelease,
                makeLatest = m.release.makeLatest,
            )
        }
    }
}

enum class ProblemCode {
    NO_TOKEN,
    NO_ZIP,
    NO_STEP,
    NAME_EMPTY,
    NAME_INVALID,
    OWNER_INVALID,
    DESCRIPTION_LONG,
    HOMEPAGE_INVALID,
    NO_FILES,
    TOO_LARGE,
    TOPICS_MANY,
    TOPIC_INVALID,
    TAG_EMPTY,
    TAG_INVALID,
    BODY_LONG,
}

data class Problem(val code: ProblemCode, val arg: String = "")

object FormCheck {
    /** Everything that would make GitHub reject the job, found before the first request. */
    fun problems(form: FormState, bundle: ZipBundle?, hasToken: Boolean): List<Problem> {
        val list = ArrayList<Problem>()
        if (!hasToken) list.add(Problem(ProblemCode.NO_TOKEN))
        if (bundle == null) list.add(Problem(ProblemCode.NO_ZIP))
        if (!form.doRepo && !form.doUpload && !form.doTopics && !form.doRelease) list.add(Problem(ProblemCode.NO_STEP))

        val name = form.name.trim()
        if (name.isEmpty()) list.add(Problem(ProblemCode.NAME_EMPTY))
        else if (!Rules.isValidRepoName(name)) list.add(Problem(ProblemCode.NAME_INVALID))
        if (!Rules.isValidOwner(form.owner.trim())) list.add(Problem(ProblemCode.OWNER_INVALID))

        if (form.doRepo) {
            if (form.description.trim().length > Rules.MAX_DESCRIPTION) list.add(Problem(ProblemCode.DESCRIPTION_LONG))
            val homepage = form.homepage.trim()
            if (homepage.isNotEmpty() && !(homepage.startsWith("https://") || homepage.startsWith("http://"))) {
                list.add(Problem(ProblemCode.HOMEPAGE_INVALID))
            }
        }
        if (bundle != null) {
            if (form.doUpload && bundle.repoFiles.isEmpty()) list.add(Problem(ProblemCode.NO_FILES))
            val tooLarge = bundle.blocking.any {
                (it.code == WarnCode.REPO_FILE_TOO_LARGE && form.doUpload) || (it.code == WarnCode.ASSET_TOO_LARGE && form.doRelease)
            }
            if (tooLarge) list.add(Problem(ProblemCode.TOO_LARGE))
        }
        if (form.doTopics) {
            val topics = form.topicList
            if (topics.size > Rules.MAX_TOPICS) list.add(Problem(ProblemCode.TOPICS_MANY))
            topics.firstOrNull { !Rules.isValidTopic(it) }?.let { list.add(Problem(ProblemCode.TOPIC_INVALID, it)) }
        }
        if (form.doRelease) {
            val tag = form.tag.trim()
            if (tag.isEmpty()) list.add(Problem(ProblemCode.TAG_EMPTY))
            else if (!Rules.isValidTag(tag)) list.add(Problem(ProblemCode.TAG_INVALID))
            if (form.body.length > FormState.MAX_RELEASE_BODY) list.add(Problem(ProblemCode.BODY_LONG))
        }
        return list
    }
}
