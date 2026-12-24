package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.OutputPlan
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.LocalLoadoutStateRepository
import domain.settings.EffectiveSettings

data class PrepareLoadoutActivationInput(
    val composedOutput: ComposedOutput,
    val settings: EffectiveSettings,
    val adoptedPaths: Set<String>,
)

data class PreparedLoadoutActivation(
    val context: ActivationContext,
    val plan: OutputPlan,
)

/** Status previews the same plan that activation applies. Building the plan never changes files. */
class PrepareLoadoutActivationUseCase(
    private val renderLoadoutOutput: RenderLoadoutOutputUseCase,
    private val resolveActivationContext: ResolveActivationContextUseCase,
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val planOutputChanges: PlanOutputChangesUseCase,
) {
    operator fun invoke(input: PrepareLoadoutActivationInput): Result<PreparedLoadoutActivation, LoadoutError> {
        val localState = localLoadoutStateRepository.loadLocalState()
        val context = resolveActivationContext(input.settings, localState)

        return planOutputChanges(
            PlanOutputChangesInput(
                rendered = renderLoadoutOutput(RenderLoadoutOutputInput(input.composedOutput, input.settings)),
                context = context,
                localState = localState,
                adoptedPaths = input.adoptedPaths,
            )
        ).map { plan -> PreparedLoadoutActivation(context, plan) }
    }
}
