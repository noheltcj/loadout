package data.repository

import data.git.GitCommandRunner
import data.git.requireOutput
import data.git.workingDirectoryIsInGitRepository
import domain.entity.GitTracking
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import domain.repository.FileQueryRepository
import domain.repository.GitIndexRepository

class ProcessGitIndexRepository(
    private val gitCommandRunner: GitCommandRunner,
    private val fileQueryRepository: FileQueryRepository,
) : GitIndexRepository {
    override fun findTracking(paths: Set<OutputFilePath>): Result<GitTracking, LoadoutError> =
        when {
            !fileQueryRepository.workingDirectoryIsInGitRepository() -> Result.Success(GitTracking.OutsideRepository)
            // Without a pathspec, git ls-files lists the whole index.
            paths.isEmpty() -> Result.Success(GitTracking.InsideRepository(emptyMap()))
            else -> listIndexEntries(paths).map { entries -> matchIndexEntries(paths, entries) }
        }

    private fun listIndexEntries(paths: Set<OutputFilePath>): Result<List<String>, LoadoutError> {
        val pathspecs = paths.map { path -> ":(literal,icase)${path.value}" }

        return gitCommandRunner
            .requireOutput(listOf("ls-files", "--cached", "-z", "--") + pathspecs)
            .map { output -> output.split('\u0000').filter(String::isNotEmpty) }
    }
}

/** An entry beneath a path means Git tracks that path as a directory. */
private fun matchIndexEntries(
    paths: Set<OutputFilePath>,
    entries: List<String>,
): GitTracking.InsideRepository =
    GitTracking.InsideRepository(
        paths
            .mapNotNull { path ->
                entries
                    .filter { entry -> "$entry/".startsWith("${path.value}/", ignoreCase = true) }
                    .map { entry -> entry.take(path.value.length) }
                    .let { spellings -> spellings.firstOrNull { it == path.value } ?: spellings.firstOrNull() }
                    ?.let { spelling -> path to spelling }
            }
            .toMap()
    )
