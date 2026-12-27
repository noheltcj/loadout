package domain.repository

import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface GitRepositoryLayoutRepository {
    fun resolveLayout(): Result<GitRepositoryLayout, LoadoutError>

    /**
     * Treat locked worktrees as live even if the directory is missing. The drive may be unmounted.
     */
    fun isWorktreeLive(
        layout: GitRepositoryLayout.Worktree,
        worktree: GitWorktree,
    ): Boolean
}
