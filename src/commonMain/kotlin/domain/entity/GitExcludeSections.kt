package domain.entity

/** Every worktree shares the exclude file, so each worktree lists the paths that only it knows in its own section. */
data class GitExcludeSections(
    val repositorySection: RepositoryExcludeSection,
    val worktreeSections: Map<GitWorktree, WorktreeExcludeSection>,
)

data class WorktreeExcludeSection(
    val outputFilePatterns: List<String>,
    /** Holds earlier fragments homes too, because loadouts can still link files there. */
    val fragmentsDirectoryPatterns: List<String>,
)

sealed interface RepositoryExcludeSection {
    data object Absent : RepositoryExcludeSection

    data class Present(
        val mode: RepositoryMode,
        val patterns: List<String>,
    ) : RepositoryExcludeSection
}

sealed interface GitExcludeFileUpdate {
    val excludeFilePath: String

    data class Updated(
        override val excludeFilePath: String,
    ) : GitExcludeFileUpdate

    data class Unchanged(
        override val excludeFilePath: String,
    ) : GitExcludeFileUpdate
}
