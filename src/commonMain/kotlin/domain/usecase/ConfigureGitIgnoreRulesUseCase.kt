package domain.usecase

import domain.entity.GitExcludeFileUpdate
import domain.entity.GitExcludeSections
import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.LoadoutFileLocations
import domain.entity.LocalLoadoutStateReading
import domain.entity.RepositoryExcludeSection
import domain.entity.RepositoryMode
import domain.entity.RepositorySettings
import domain.entity.WorktreeExcludeSection
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.FragmentsHomeReading
import domain.policy.OutputFilePath
import domain.repository.GitExcludeRepository
import domain.repository.GitRepositoryLayoutRepository

sealed interface RepositoryModeSelection {
    /**
     * The exclude file is the only record of the mode. When it holds none, for example because the update that should
     * have recorded it failed, this records shared mode. Advice that leads to `use` or `sync` in that state must name
     * `init --mode local` first.
     */
    data object Recorded : RepositoryModeSelection

    data class Requested(
        val mode: RepositoryMode,
    ) : RepositoryModeSelection
}

/** The output files that this worktree keeps out of Git. */
sealed interface WorktreeClaim {
    data class Managed(val paths: Set<OutputFilePath>) : WorktreeClaim

    /** The local state is unreadable, so the claim that the exclude file already records stays as it is. */
    data object Unknown : WorktreeClaim
}

internal fun LocalLoadoutStateReading.toWorktreeClaim(): WorktreeClaim =
    when (this) {
        is LocalLoadoutStateReading.Readable -> WorktreeClaim.Managed(state.managedOutputs.keys)
        is LocalLoadoutStateReading.Unreadable -> WorktreeClaim.Unknown
    }

data class ConfigureGitIgnoreRulesInput(
    val claim: WorktreeClaim,
    val fragmentsHome: FragmentsHomeReading,
    val modeSelection: RepositoryModeSelection,
)

sealed interface ConfigureGitIgnoreRulesResult {
    data object NotAGitRepository : ConfigureGitIgnoreRulesResult

    /** Exclude patterns are anchored to the worktree root, and the workspace is its directory [prefix]. */
    data class NestedWorkspace(val prefix: String) : ConfigureGitIgnoreRulesResult

    data class Configured(
        val excludeFilePath: String,
    ) : ConfigureGitIgnoreRulesResult

    data class AlreadyConfigured(
        val excludeFilePath: String,
    ) : ConfigureGitIgnoreRulesResult

    /** Ignore rules never fail a command: callers warn and carry on. */
    data class Failed(
        val error: LoadoutError,
    ) : ConfigureGitIgnoreRulesResult
}

/**
 * Keeps Loadout's per-clone files out of Git through `info/exclude`, so the team's `.gitignore` is never edited.
 */
class ConfigureGitIgnoreRulesUseCase(
    private val gitRepositoryLayoutRepository: GitRepositoryLayoutRepository,
    private val gitExcludeRepository: GitExcludeRepository,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(input: ConfigureGitIgnoreRulesInput): ConfigureGitIgnoreRulesResult =
        gitRepositoryLayoutRepository
            .resolveLayout()
            .flatMap { layout ->
                when (layout) {
                    GitRepositoryLayout.NotARepository ->
                        Result.Success(ConfigureGitIgnoreRulesResult.NotAGitRepository)

                    is GitRepositoryLayout.NestedWorkspace ->
                        Result.Success(ConfigureGitIgnoreRulesResult.NestedWorkspace(layout.prefix))

                    is GitRepositoryLayout.Worktree ->
                        configureExcludeFile(layout, input)
                }
            }
            .fold(
                onSuccess = { result -> result },
                onError = { error -> ConfigureGitIgnoreRulesResult.Failed(error) },
            )

    private fun configureExcludeFile(
        layout: GitRepositoryLayout.Worktree,
        input: ConfigureGitIgnoreRulesInput,
    ): Result<ConfigureGitIgnoreRulesResult, LoadoutError> =
        gitExcludeRepository
            .updateSections(layout) { recordedSections ->
                val mode = input.modeSelection.modeFor(recordedSections.repositorySection)

                GitExcludeSections(
                    repositorySection =
                    RepositoryExcludeSection.Present(mode, repositoryPatterns(mode)),
                    worktreeSections =
                    reconcileWorktreeSections(layout, recordedSections.worktreeSections, input, mode),
                )
            }.map { update ->
                when (update) {
                    is GitExcludeFileUpdate.Updated ->
                        ConfigureGitIgnoreRulesResult.Configured(update.excludeFilePath)

                    is GitExcludeFileUpdate.Unchanged ->
                        ConfigureGitIgnoreRulesResult.AlreadyConfigured(update.excludeFilePath)
                }
            }

    private fun reconcileWorktreeSections(
        layout: GitRepositoryLayout.Worktree,
        recordedSections: Map<GitWorktree, WorktreeExcludeSection>,
        input: ConfigureGitIgnoreRulesInput,
        mode: RepositoryMode,
    ): Map<GitWorktree, WorktreeExcludeSection> {
        val currentWorktree = layout.worktree
        val liveSections =
            recordedSections.filterKeys { worktree ->
                worktree == currentWorktree || gitRepositoryLayoutRepository.isWorktreeLive(layout, worktree)
            }
        val recordedFragmentsPatterns = recordedSections[currentWorktree]?.fragmentsDirectoryPatterns.orEmpty()
        val currentSection =
            WorktreeExcludeSection(
                outputFilePatterns =
                when (input.claim) {
                    is WorktreeClaim.Managed -> input.claim.paths.map { path -> anchoredFilePattern(path.value) }
                    WorktreeClaim.Unknown -> recordedSections[currentWorktree]?.outputFilePatterns.orEmpty()
                },
                fragmentsDirectoryPatterns =
                when (val fragmentsHome = input.fragmentsHome) {
                    is FragmentsHomeReading.Known ->
                        (recordedFragmentsPatterns + anchoredDirectoryPattern(fragmentsHome.path)).distinct()

                    FragmentsHomeReading.Unknown ->
                        recordedFragmentsPatterns.ifEmpty {
                            listOf(anchoredDirectoryPattern(RepositorySettings.DEFAULT_FRAGMENTS_HOME))
                        }
                },
            )
        val sections = liveSections + (currentWorktree to currentSection)

        return when (mode) {
            RepositoryMode.Local -> sections

            // Git ignores what any section lists, so one worktree's pattern would hide the fragments that all commit.
            RepositoryMode.Shared ->
                sections
                    .mapValues { (_, section) -> section.copy(fragmentsDirectoryPatterns = emptyList()) }
                    .filterValues { section -> section.outputFilePatterns.isNotEmpty() }
        }
    }

    private fun repositoryPatterns(mode: RepositoryMode): List<String> {
        val sharedModePatterns =
            listOf(
                anchoredFilePattern(loadoutFileLocations.localStateFile),
                anchoredDirectoryPattern(loadoutFileLocations.backupsDirectory),
            )

        return when (mode) {
            RepositoryMode.Shared -> sharedModePatterns

            // Local mode also keeps the files a shared repository would commit out of Git.
            RepositoryMode.Local ->
                sharedModePatterns +
                    anchoredFilePattern(loadoutFileLocations.repositorySettingsFile) +
                    anchoredDirectoryPattern(loadoutFileLocations.loadoutsDirectory)
        }
    }
}

private fun RepositoryModeSelection.modeFor(recordedSection: RepositoryExcludeSection): RepositoryMode =
    when (this) {
        is RepositoryModeSelection.Requested -> mode
        RepositoryModeSelection.Recorded ->
            when (recordedSection) {
                RepositoryExcludeSection.Absent -> RepositoryMode.Shared
                is RepositoryExcludeSection.Present -> recordedSection.mode
            }
    }

// A leading slash anchors a pattern to the worktree root, so nested files with the same name stay visible.
// Loadout's paths use only [A-Za-z0-9._-] segments, so none of them needs gitignore escaping.
private fun anchoredFilePattern(path: String): String = "/$path"

internal fun anchoredDirectoryPattern(path: String): String = "/$path/"
