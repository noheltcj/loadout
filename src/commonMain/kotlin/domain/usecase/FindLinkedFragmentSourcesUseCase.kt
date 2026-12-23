package domain.usecase

import domain.entity.LinkedFragmentSource
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import domain.policy.isAbsolutePath
import domain.policy.normalizePathLexically
import domain.repository.FileQueryRepository
import domain.repository.LoadoutRepository

/** A missing fragment matches only by its normalized path, so one spelled through a symbolic link is not found. */
class FindLinkedFragmentSourcesUseCase(
    private val loadoutRepository: LoadoutRepository,
    private val fileQueryRepository: FileQueryRepository,
) {
    operator fun invoke(
        paths: Collection<OutputFilePath>,
    ): Result<Map<OutputFilePath, LinkedFragmentSource>, LoadoutError> =
        loadoutRepository.findAll().flatMap { loadouts ->
            val fragmentSources =
                loadouts.flatMap { loadout ->
                    loadout.fragments.map { fragmentPath -> LinkedFragmentSource(fragmentPath, loadout.name) }
                }

            fileQueryRepository.canonicalPath(".").map { worktreeRoot ->
                paths
                    .mapNotNull { path ->
                        fragmentSources
                            .firstOrNull { source -> isSameFile(path.value, source.fragmentPath, worktreeRoot) }
                            ?.let { source -> path to source }
                    }
                    .toMap()
            }
        }

    private fun isSameFile(
        outputPath: String,
        fragmentPath: String,
        worktreeRoot: String,
    ): Boolean =
        absolutePath(outputPath, worktreeRoot).equals(absolutePath(fragmentPath, worktreeRoot), ignoreCase = true) ||
            fileQueryRepository.isSameFile(outputPath, fragmentPath)
}

private fun absolutePath(
    path: String,
    worktreeRoot: String,
): String = normalizePathLexically(if (isAbsolutePath(path)) path else "$worktreeRoot/$path")
