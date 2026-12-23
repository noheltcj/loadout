package domain.usecase

import domain.entity.GitExcludeSections
import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.RepositoryExcludeSection
import domain.entity.RepositoryMode
import domain.entity.WorktreeExcludeSection
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.GitExcludeRepository
import domain.repository.GitRepositoryLayoutRepository

/** Changes nothing unless local mode is recorded, because writing a section would record a mode that nobody chose. */
class IgnoreFragmentsHomesUseCase(
    private val gitRepositoryLayoutRepository: GitRepositoryLayoutRepository,
    private val gitExcludeRepository: GitExcludeRepository,
) {
    operator fun invoke(fragmentsHomes: List<String>): Result<Unit, LoadoutError> =
        gitRepositoryLayoutRepository.resolveLayout().flatMap { layout ->
            when (layout) {
                GitRepositoryLayout.NotARepository,
                is GitRepositoryLayout.NestedWorkspace,
                -> Result.Success(Unit)

                is GitRepositoryLayout.Worktree ->
                    gitExcludeRepository
                        .updateSections(layout) { sections ->
                            if (sections.recordLocalMode) {
                                sections.ignoringFragmentsHomes(fragmentsHomes, layout.worktree)
                            } else {
                                sections
                            }
                        }
                        .map { }
            }
        }
}

private val GitExcludeSections.recordLocalMode: Boolean
    get() = (repositorySection as? RepositoryExcludeSection.Present)?.mode == RepositoryMode.Local

private fun GitExcludeSections.ignoringFragmentsHomes(
    fragmentsHomes: List<String>,
    worktree: GitWorktree,
): GitExcludeSections {
    val section =
        worktreeSections[worktree]
            ?: WorktreeExcludeSection(outputFilePatterns = emptyList(), fragmentsDirectoryPatterns = emptyList())
    val patterns = (section.fragmentsDirectoryPatterns + fragmentsHomes.map(::anchoredDirectoryPattern)).distinct()

    return copy(worktreeSections = worktreeSections + (worktree to section.copy(fragmentsDirectoryPatterns = patterns)))
}
