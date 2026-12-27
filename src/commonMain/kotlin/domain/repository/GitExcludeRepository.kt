package domain.repository

import domain.entity.GitExcludeFileUpdate
import domain.entity.GitExcludeSections
import domain.entity.GitRepositoryLayout
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface GitExcludeRepository {
    /**
     * Preserve everything outside Loadout's sections byte for byte. Write only if the content changes.
     * We may run [transform] again under the lock in case another worktree has edited the file.
     */
    fun updateSections(
        layout: GitRepositoryLayout.Worktree,
        transform: (GitExcludeSections) -> GitExcludeSections,
    ): Result<GitExcludeFileUpdate, LoadoutError>
}
