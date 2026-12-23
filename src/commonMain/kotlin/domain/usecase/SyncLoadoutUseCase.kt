package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.Loadout
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.RepositorySettingsRepair
import domain.policy.RepositorySettingsRepairWarning

sealed interface SyncLoadoutInput {
    data class Print(val selection: SyncSelection) : SyncLoadoutInput

    data class ActivateCurrent(val adoptedPaths: Set<String>) : SyncLoadoutInput

    data object ActivateAutomatically : SyncLoadoutInput
}

sealed interface SyncLoadoutResult {
    /** [repositorySettingsWarnings] can explain why no repository default loadout was found. */
    data class NoCurrentLoadout(
        val repositorySettingsWarnings: List<RepositorySettingsRepairWarning>,
    ) : SyncLoadoutResult

    /** [repositorySettingsWarnings] may explain why the printed loadout differs from the repository default. */
    data class PrintedToStandardOutput(
        val composedOutput: ComposedOutput,
        val repositorySettingsWarnings: List<RepositorySettingsRepairWarning>,
    ) : SyncLoadoutResult

    data class Activated(
        val composedOutput: ComposedOutput,
        val activation: LoadoutActivation,
    ) : SyncLoadoutResult
}

class SyncLoadoutUseCase(
    private val getRepositorySettings: GetRepairableRepositorySettingsUseCase,
    private val getTargetLoadoutForSync: GetTargetLoadoutForSyncUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val activateComposedLoadout: ActivateComposedLoadoutUseCase,
) {
    operator fun invoke(input: SyncLoadoutInput): Result<SyncLoadoutResult, LoadoutError> =
        getRepositorySettings().flatMap { repair ->
            getTargetLoadoutForSync(input.selection, repair.settings).flatMap { selection ->
                selection.fold(
                    onNone = { Result.Success(SyncLoadoutResult.NoCurrentLoadout(repair.warnings)) },
                    onSelected = { loadout -> syncLoadout(loadout, input, repair) },
                )
            }
        }

    private fun syncLoadout(
        loadout: Loadout,
        input: SyncLoadoutInput,
        repositorySettings: RepositorySettingsRepair,
    ): Result<SyncLoadoutResult, LoadoutError> =
        composeLoadout(loadout).flatMap { composedOutput ->
            when (input) {
                is SyncLoadoutInput.Print -> {
                    val warnings =
                        when (input.selection) {
                            SyncSelection.ActiveLoadout -> emptyList()
                            SyncSelection.RepositoryDefaultThenActive -> repositorySettings.warnings
                        }
                    Result.Success(SyncLoadoutResult.PrintedToStandardOutput(composedOutput, warnings))
                }

                is SyncLoadoutInput.ActivateCurrent -> activate(composedOutput, repositorySettings, input.adoptedPaths)
                SyncLoadoutInput.ActivateAutomatically ->
                    activate(composedOutput, repositorySettings, adoptedPaths = emptySet())
            }
        }

    private fun activate(
        composedOutput: ComposedOutput,
        repositorySettings: RepositorySettingsRepair,
        adoptedPaths: Set<String>,
    ): Result<SyncLoadoutResult, LoadoutError> =
        activateComposedLoadout(PrepareLoadoutActivationInput(composedOutput, repositorySettings, adoptedPaths))
            .map { activation -> SyncLoadoutResult.Activated(composedOutput, activation) }
}

private val SyncLoadoutInput.selection: SyncSelection
    get() =
        when (this) {
            is SyncLoadoutInput.Print -> selection
            is SyncLoadoutInput.ActivateCurrent -> SyncSelection.ActiveLoadout
            SyncLoadoutInput.ActivateAutomatically -> SyncSelection.RepositoryDefaultThenActive
        }
