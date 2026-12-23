package domain.entity

import domain.entity.error.LoadoutError

sealed interface OutputPathOccupant {
    data object Absent : OutputPathOccupant

    data class RegularFile(
        val digest: ContentDigest,
        val hasGeneratedHeader: Boolean,
    ) : OutputPathOccupant

    data object SymbolicLink : OutputPathOccupant

    data object NotARegularFile : OutputPathOccupant

    data class BeneathSymbolicLink(val linkPath: String) : OutputPathOccupant

    data class BeneathNonDirectory(val parentPath: String) : OutputPathOccupant

    /** A submodule, nested clone, or nested worktree. This repository's index cannot say what it tracks. */
    data class BeneathNestedRepository(val repositoryPath: String) : OutputPathOccupant

    data class Uninspectable(val error: LoadoutError) : OutputPathOccupant
}
