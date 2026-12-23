package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

sealed interface UseLoadoutInput {
    val loadoutName: String

    data class Print(override val loadoutName: String) : UseLoadoutInput

    data class Activate(
        override val loadoutName: String,
        val adoptedPaths: Set<String>,
    ) : UseLoadoutInput
}

sealed interface UseLoadoutResult {
    val composedOutput: ComposedOutput

    data class PrintedToStandardOutput(
        override val composedOutput: ComposedOutput,
    ) : UseLoadoutResult

    data class Activated(
        override val composedOutput: ComposedOutput,
        val activation: LoadoutActivation,
    ) : UseLoadoutResult
}

class UseLoadoutUseCase(
    private val getLoadout: GetLoadoutUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val getRepositorySettings: GetRepairableRepositorySettingsUseCase,
    private val activateComposedLoadout: ActivateComposedLoadoutUseCase,
) {
    operator fun invoke(input: UseLoadoutInput): Result<UseLoadoutResult, LoadoutError> =
        getLoadout(input.loadoutName).flatMap(composeLoadout::invoke).flatMap { composedOutput ->
            when (input) {
                is UseLoadoutInput.Print -> Result.Success(UseLoadoutResult.PrintedToStandardOutput(composedOutput))
                is UseLoadoutInput.Activate -> activate(composedOutput, input.adoptedPaths)
            }
        }

    private fun activate(
        composedOutput: ComposedOutput,
        adoptedPaths: Set<String>,
    ): Result<UseLoadoutResult, LoadoutError> =
        getRepositorySettings()
            .flatMap { repair ->
                activateComposedLoadout(PrepareLoadoutActivationInput(composedOutput, repair, adoptedPaths))
            }
            .map { activation -> UseLoadoutResult.Activated(composedOutput, activation) }
}
