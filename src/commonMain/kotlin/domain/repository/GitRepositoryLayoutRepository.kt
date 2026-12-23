package domain.repository

import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface GitRepositoryLayoutRepository {
    fun resolveLayout(): Result<GitRepositoryLayout, LoadoutError>

    /**
     * A locked worktree is live even when its directory is missing, because it can be on a drive that is not mounted.
     */
    fun isWorktreeLive(
        layout: GitRepositoryLayout.Worktree,
        worktree: GitWorktree,
    ): Boolean
}
