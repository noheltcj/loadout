package domain.entity

data class GitExcludeSections(
    val repositorySection: RepositoryExcludeSection,
    val worktreeSections: Map<GitWorktree, WorktreeExcludeSection>,
)

data class WorktreeExcludeSection(
    val outputFilePatterns: List<String>,
    /** Keep previous directories here too. Loadouts may still reference fragments in them. */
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
