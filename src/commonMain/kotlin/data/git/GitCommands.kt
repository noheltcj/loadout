package data.git

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.GIT_ENTRY
import domain.repository.FileQueryRepository

internal fun GitCommandRunner.requireOutput(
    arguments: List<String>,
    successStatuses: Set<Int> = setOf(0),
): Result<String, LoadoutError> {
    val command = "git ${arguments.first()}"

    return when (val result = run(arguments)) {
        is GitCommandResult.NotStarted -> Result.Error(LoadoutError.GitNotStarted(result.reason))
        is GitCommandResult.Exited ->
            if (result.status in successStatuses) {
                Result.Success(result.standardOutput)
            } else {
                Result.Error(
                    LoadoutError.GitCommandFailed(
                        command = command,
                        detail = result.standardError.trim().ifEmpty { "exit status ${result.status}" },
                    )
                )
            }
    }
}

internal fun GitCommandRunner.requireOutputLines(
    arguments: List<String>,
    expectedLineCount: Int,
): Result<List<String>, LoadoutError> =
    requireOutput(arguments).flatMap { output ->
        val lines = output.removeSuffix("\n").split('\n')

        if (lines.size == expectedLineCount) {
            Result.Success(lines)
        } else {
            Result.Error(
                LoadoutError.GitCommandFailed(
                    command = "git ${arguments.first()}",
                    detail = "expected $expectedLineCount lines of output but received ${lines.size}",
                )
            )
        }
    }

/**
 * Before version 2.38, Git ignores `safe.bareRepository`. A committed directory that looks like a bare repository
 * can then name any directory as its root.
 */
internal fun FileQueryRepository.requireClosestRepositoryRoot(root: String): Result<Unit, LoadoutError> =
    closestGitEntry().flatMap { gitEntry ->
        if (gitEntry != null && isSameFile(root, gitEntry.removeSuffix(GIT_ENTRY).ifEmpty { "." })) {
            Result.Success(Unit)
        } else {
            Result.Error(LoadoutError.UntrustedRepositoryRoot(root))
        }
    }

/**
 * Git can report the same error and exit status for a damaged repository and a missing one.
 * Check for `.git` in the working directory and its parents before assuming we're outside a repository.
 */
internal fun FileQueryRepository.workingDirectoryIsInGitRepository(): Boolean =
    closestGitEntry().fold(
        onSuccess = { gitEntry -> gitEntry != null },
        onError = { true },
    )

private fun FileQueryRepository.closestGitEntry(): Result<String?, LoadoutError> =
    canonicalPath(".").map { workingDirectory ->
        val ancestorCount = workingDirectory.split('/').count(String::isNotEmpty)

        generateSequence(GIT_ENTRY) { gitEntry -> "../$gitEntry" }
            .take(ancestorCount + 1)
            .firstOrNull { gitEntry -> entryAt(gitEntry) != Result.Success(PathEntry.Absent) }
    }
