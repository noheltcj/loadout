package data.git

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.GIT_ENTRY
import domain.policy.normalizePathSeparators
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

/**
 * Git reports a damaged repository and a missing one with the same message and status, so only the absence of a `.git`
 * entry in the working directory and all its ancestors means there is no repository.
 */
internal fun FileQueryRepository.workingDirectoryIsInGitRepository(): Boolean =
    canonicalPath(".").fold(
        onSuccess = { workingDirectory ->
            val ancestorCount = normalizePathSeparators(workingDirectory).split('/').count(String::isNotEmpty)

            generateSequence(GIT_ENTRY) { gitEntry -> "../$gitEntry" }
                .take(ancestorCount + 1)
                .any { gitEntry -> entryAt(gitEntry) != Result.Success(PathEntry.Absent) }
        },
        onError = { true },
    )
