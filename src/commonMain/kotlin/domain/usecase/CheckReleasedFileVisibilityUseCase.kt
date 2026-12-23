package domain.usecase

import domain.entity.OutputPathOccupant
import domain.entity.ReleaseReason
import domain.entity.ReleasingAction
import domain.policy.OutputFilePath
import domain.repository.GitIgnoreRepository

enum class GitVisibility {
    Visible,
    StillIgnored,
}

class CheckReleasedFileVisibilityUseCase(
    private val inspectOutputPath: InspectOutputPathUseCase,
    private val gitIgnoreRepository: GitIgnoreRepository,
) {
    /** Leaves out every path that was not checked. */
    operator fun invoke(releases: List<ReleasingAction>): Map<OutputFilePath, GitVisibility> {
        val paths =
            releases
                .filter { release -> release.reason !is ReleaseReason.TrackedByGit }
                .map(ReleasingAction::path)
                .filter(::isFileThatGitCanShow)
                .toSet()

        return gitIgnoreRepository.findIgnoredPaths(paths).fold(
            onSuccess = { ignoredPaths ->
                paths.associateWith { path ->
                    if (path in ignoredPaths) GitVisibility.StillIgnored else GitVisibility.Visible
                }
            },
            onError = { emptyMap() },
        )
    }

    private fun isFileThatGitCanShow(path: OutputFilePath): Boolean =
        when (inspectOutputPath(path)) {
            is OutputPathOccupant.RegularFile,
            OutputPathOccupant.SymbolicLink,
            -> true

            OutputPathOccupant.Absent,
            OutputPathOccupant.NotARegularFile,
            is OutputPathOccupant.BeneathSymbolicLink,
            is OutputPathOccupant.BeneathNonDirectory,
            is OutputPathOccupant.BeneathNestedRepository,
            is OutputPathOccupant.Uninspectable,
            -> false
        }
}
