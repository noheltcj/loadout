package domain.entity

/**
 * Every worktree of a repository shares one common directory. Domain code treats it as an opaque location that the Git
 * repositories resolve Git's own files against.
 */
sealed interface GitRepositoryLayout {
    data object NotARepository : GitRepositoryLayout

    /** The workspace is the directory [prefix] of a worktree rather than its root. */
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
