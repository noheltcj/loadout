package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.Loadout
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.RepositorySettingsRepairWarning
import domain.settings.EffectiveSettings
import domain.settings.ResolveEffectiveSettingsUseCase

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

    data class PrintedToStandardOutput(val preview: LoadoutOutputPreview) : SyncLoadoutResult

    data class Activated(val activation: LoadoutActivation) : SyncLoadoutResult
}

class SyncLoadoutUseCase(
    private val resolveEffectiveSettings: ResolveEffectiveSettingsUseCase,
    private val getTargetLoadoutForSync: GetTargetLoadoutForSyncUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val previewLoadoutOutput: PreviewLoadoutOutputUseCase,
    private val activateComposedLoadout: ActivateComposedLoadoutUseCase,
) {
    operator fun invoke(input: SyncLoadoutInput): Result<SyncLoadoutResult, LoadoutError> {
        val settings = resolveEffectiveSettings()

        return getTargetLoadoutForSync(input.selection, settings.repositorySettings).flatMap { selection ->
            selection.fold(
                onNone = {
                    Result.Success(SyncLoadoutResult.NoCurrentLoadout(settings.repositorySettings.warnings))
                },
                onSelected = { loadout -> syncLoadout(loadout, input, settings) },
            )
        }
    }

    private fun syncLoadout(
        loadout: Loadout,
        input: SyncLoadoutInput,
        settings: EffectiveSettings,
    ): Result<SyncLoadoutResult, LoadoutError> =
        composeLoadout(loadout).flatMap { composedOutput ->
            when (input) {
                is SyncLoadoutInput.Print ->
                    Result.Success(
                        SyncLoadoutResult.PrintedToStandardOutput(previewLoadoutOutput(composedOutput, settings))
                    )

                is SyncLoadoutInput.ActivateCurrent -> activate(composedOutput, settings, input.adoptedPaths)
                SyncLoadoutInput.ActivateAutomatically ->
                    activate(composedOutput, settings, adoptedPaths = emptySet())
            }
        }

    private fun activate(
        composedOutput: ComposedOutput,
        settings: EffectiveSettings,
        adoptedPaths: Set<String>,
    ): Result<SyncLoadoutResult, LoadoutError> =
        activateComposedLoadout(PrepareLoadoutActivationInput(composedOutput, settings, adoptedPaths))
            .map(SyncLoadoutResult::Activated)
}

private val SyncLoadoutInput.selection: SyncSelection
    get() =
        when (this) {
            is SyncLoadoutInput.Print -> selection
            is SyncLoadoutInput.ActivateCurrent -> SyncSelection.ActiveLoadout
            SyncLoadoutInput.ActivateAutomatically -> SyncSelection.RepositoryDefaultThenActive
        }
