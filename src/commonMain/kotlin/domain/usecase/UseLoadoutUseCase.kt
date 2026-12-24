package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.settings.EffectiveSettings
import domain.settings.ResolveEffectiveSettingsUseCase

sealed interface UseLoadoutInput {
    val loadoutName: String

    data class Print(override val loadoutName: String) : UseLoadoutInput

    data class Activate(
        override val loadoutName: String,
        val adoptedPaths: Set<String>,
    ) : UseLoadoutInput
}

sealed interface UseLoadoutResult {
    data class PrintedToStandardOutput(val preview: LoadoutOutputPreview) : UseLoadoutResult

    data class Activated(val activation: LoadoutActivation) : UseLoadoutResult
}

class UseLoadoutUseCase(
    private val getLoadout: GetLoadoutUseCase,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val resolveEffectiveSettings: ResolveEffectiveSettingsUseCase,
    private val previewLoadoutOutput: PreviewLoadoutOutputUseCase,
    private val activateComposedLoadout: ActivateComposedLoadoutUseCase,
) {
    operator fun invoke(input: UseLoadoutInput): Result<UseLoadoutResult, LoadoutError> =
        getLoadout(input.loadoutName).flatMap(composeLoadout::invoke).flatMap { composedOutput ->
            useComposedOutput(composedOutput, resolveEffectiveSettings(), input)
        }

    private fun useComposedOutput(
        composedOutput: ComposedOutput,
        settings: EffectiveSettings,
        input: UseLoadoutInput,
    ): Result<UseLoadoutResult, LoadoutError> =
        when (input) {
            is UseLoadoutInput.Print ->
                Result.Success(UseLoadoutResult.PrintedToStandardOutput(previewLoadoutOutput(composedOutput, settings)))

            is UseLoadoutInput.Activate ->
                activateComposedLoadout(PrepareLoadoutActivationInput(composedOutput, settings, input.adoptedPaths))
                    .map(UseLoadoutResult::Activated)
        }
}
