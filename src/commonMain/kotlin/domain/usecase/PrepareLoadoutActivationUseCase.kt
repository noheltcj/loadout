package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.OutputPlan
import domain.entity.error.AdoptionRejection
import domain.entity.error.LoadoutError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.policy.RepositorySettingsRepair
import domain.repository.LocalLoadoutStateRepository

data class PrepareLoadoutActivationInput(
    val composedOutput: ComposedOutput,
    val repositorySettings: RepositorySettingsRepair,
    val adoptedPaths: Set<String>,
)

data class ActivationContext(
    /** Repairs apply in memory only. */
    val repositorySettings: RepositorySettingsRepair,
    val outputFiles: OutputFilesResolution,
)

internal fun ActivationContext.rejectAdoptions(
    rejections: NonEmptyList<AdoptionRejection>,
): LoadoutError.AdoptionsRejected =
    LoadoutError.AdoptionsRejected(
        rejections = rejections,
        repositorySettingsWarnings = repositorySettings.warnings,
        userSettingsWarnings = outputFiles.userSettingsWarnings,
        layerToRepair = (outputFiles.source as? OutputFilesSource.Fallback)?.layerToRepair,
    )

data class PreparedLoadoutActivation(
    val context: ActivationContext,
    val plan: OutputPlan,
)

/** Status previews the same plan that activation applies. Building the plan never changes files. */
class PrepareLoadoutActivationUseCase(
    private val resolveOutputFiles: ResolveOutputFilesUseCase,
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val planOutputChanges: PlanOutputChangesUseCase,
) {
    operator fun invoke(input: PrepareLoadoutActivationInput): Result<PreparedLoadoutActivation, LoadoutError> {
        val localState = localLoadoutStateRepository.loadLocalState()
        val resolution = resolveOutputFiles(input.repositorySettings, localState)
        val context = ActivationContext(input.repositorySettings, resolution)

        return planOutputChanges(
            PlanOutputChangesInput(
                composedOutput = input.composedOutput,
                requestedPaths = resolution.outputFiles,
                localState = localState,
                adoptedPaths = input.adoptedPaths,
            )
        )
            .map { plan -> PreparedLoadoutActivation(context, plan) }
            .mapError { error ->
                when (error) {
                    is LoadoutError.AdoptionsRejected -> context.rejectAdoptions(error.rejections)
                    else -> error
                }
            }
    }
}
