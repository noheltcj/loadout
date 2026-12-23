package domain.entity

/**
 * All worktrees in a clone share Git's common directory. Only the Git adapters need to know
 * how to find files inside it.
 */
sealed interface GitRepositoryLayout {
    data object NotARepository : GitRepositoryLayout

    /** [prefix] is the workspace path relative to the worktree root. */
    data class NestedWorkspace(val prefix: String) : GitRepositoryLayout

    sealed interface Worktree : GitRepositoryLayout {
        val commonDirectory: String
        val excludeFilePath: String
        val worktree: GitWorktree
    }

    data class MainWorktree(
        override val commonDirectory: String,
        override val excludeFilePath: String,
    ) : Worktree {
        override val worktree: GitWorktree
            get() = GitWorktree.Main
    }

    data class LinkedWorktree(
        override val commonDirectory: String,
        override val excludeFilePath: String,
        override val worktree: GitWorktree.Linked,
    ) : Worktree
}

sealed interface GitWorktree {
    data object Main : GitWorktree

    /** [id] is the worktree's directory name under the common directory's `worktrees/`. */
    data class Linked(
        val id: String,
    ) : GitWorktree
}
