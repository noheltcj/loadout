package domain.repository

import domain.entity.GitExcludeFileUpdate
import domain.entity.GitExcludeSections
import domain.entity.GitRepositoryLayout
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface GitExcludeRepository {
    /**
     * Keeps every byte outside Loadout's sections and writes only when the content changes. [transform] can run twice,
     * because another worktree can change the sections before this one has the file to itself.
     */
    fun updateSections(
        layout: GitRepositoryLayout.Worktree,
        transform: (GitExcludeSections) -> GitExcludeSections,
    ): Result<GitExcludeFileUpdate, LoadoutError>
}
