package data.repository

import data.git.GitCommandRunner
import data.git.requireOutput
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import domain.repository.GitIgnoreRepository

private const val SOME_PATHS_IGNORED_STATUS = 0
private const val NO_PATHS_IGNORED_STATUS = 1

class ProcessGitIgnoreRepository(private val gitCommandRunner: GitCommandRunner) : GitIgnoreRepository {
    override fun findIgnoredPaths(paths: Set<OutputFilePath>): Result<Set<OutputFilePath>, LoadoutError> =
        // Without a path, git check-ignore fails.
        if (paths.isEmpty()) {
            Result.Success(emptySet())
        } else {
            gitCommandRunner
                .requireOutput(
                    arguments = listOf("check-ignore", "--") + paths.map(OutputFilePath::value),
                    successStatuses = setOf(SOME_PATHS_IGNORED_STATUS, NO_PATHS_IGNORED_STATUS),
                ).map { output ->
                    val ignoredPaths = output.lines().toSet()
                    paths.filter { path -> path.value in ignoredPaths }.toSet()
                }
        }
}
