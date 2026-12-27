package data.git

import data.platform.ChildProcessResult
import data.platform.platformRunProcess

class NativeGitCommandRunner : GitCommandRunner {
    override fun run(
        arguments: List<String>,
        workingDirectory: String,
    ): GitCommandResult =
        when (
            val result =
                platformRunProcess(
                    arguments = listOf("git", "-c", REFUSE_BARE_REPOSITORIES) + arguments,
                    workingDirectory = workingDirectory,
                    removedEnvironmentVariables = REPOSITORY_SELECTING_VARIABLES + PATHSPEC_VARIABLES,
                )
        ) {
            is ChildProcessResult.Exited ->
                GitCommandResult.Exited(
                    status = result.status,
                    standardOutput = result.standardOutput.decodeToString(),
                    standardError = result.standardError.decodeToString(),
                )

            is ChildProcessResult.NotStarted -> GitCommandResult.NotStarted(result.reason)
        }
}

/** Committed files can form a bare repository, and its configuration can name any directory as the worktree. */
private const val REFUSE_BARE_REPOSITORIES = "safe.bareRepository=explicit"

/** Git passes these variables to hooks. They can override the repository selected by the working directory. */
private val REPOSITORY_SELECTING_VARIABLES =
    listOf(
        "GIT_DIR",
        "GIT_WORK_TREE",
        "GIT_COMMON_DIR",
        "GIT_INDEX_FILE",
        "GIT_PREFIX",
        "GIT_NAMESPACE",
    )

private val PATHSPEC_VARIABLES =
    listOf(
        "GIT_LITERAL_PATHSPECS",
        "GIT_GLOB_PATHSPECS",
        "GIT_NOGLOB_PATHSPECS",
        "GIT_ICASE_PATHSPECS",
    )
