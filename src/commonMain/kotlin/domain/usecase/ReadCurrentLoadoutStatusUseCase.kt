package domain.usecase

import domain.entity.Loadout
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.RenderedOutput
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import domain.repository.LocalLoadoutStateRepository
import domain.settings.EffectiveSettings

sealed interface CurrentLoadoutStatus {
    /** Removing a loadout or interrupting the first activation can leave [managedPaths] without an active loadout. */
    data class NoCurrentLoadout(val managedPaths: Set<OutputFilePath>) : CurrentLoadoutStatus

    data class Active(
        val loadout: Loadout,
        val rendered: RenderedOutput,
    ) : CurrentLoadoutStatus
}

/** Treat unreadable state as no selection here. [CheckLoadoutSyncUseCase] reports the error after the command. */
class ReadCurrentLoadoutStatusUseCase(
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val getLoadout: GetLoadoutUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val renderLoadoutOutput: RenderLoadoutOutputUseCase,
) {
    operator fun invoke(settings: EffectiveSettings): Result<CurrentLoadoutStatus, LoadoutError> =
        when (val reading = localLoadoutStateRepository.loadLocalState()) {
            is LocalLoadoutStateReading.Unreadable ->
                Result.Success(CurrentLoadoutStatus.NoCurrentLoadout(managedPaths = emptySet()))

            is LocalLoadoutStateReading.Readable -> readStatus(reading.state, settings)
        }

    private fun readStatus(
        state: LocalLoadoutState,
        settings: EffectiveSettings,
    ): Result<CurrentLoadoutStatus, LoadoutError> =
        state.activeLoadoutName
            ?.let { name ->
                getLoadout(name).flatMap { loadout ->
                    composeLoadout(loadout).map { composedOutput ->
                        CurrentLoadoutStatus.Active(
                            loadout = loadout,
                            rendered = renderLoadoutOutput(RenderLoadoutOutputInput(composedOutput, settings)),
                        )
                    }
                }
            }
            ?: Result.Success(CurrentLoadoutStatus.NoCurrentLoadout(state.managedOutputs.keys))
}
