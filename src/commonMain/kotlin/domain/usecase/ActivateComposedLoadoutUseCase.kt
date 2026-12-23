package domain.usecase

import domain.entity.ChangeFailure
import domain.entity.OutputPlan
import domain.entity.OutputPlanApplication
import domain.entity.RequestedOutputAction
import domain.entity.error.LoadoutError
import domain.entity.managedOutputs
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import domain.policy.SettingsLayer

sealed interface LoadoutActivation {
    val context: ActivationContext
    val plan: OutputPlan

    data class Blocked(
        override val context: ActivationContext,
        override val plan: OutputPlan.Blocked,
    ) : LoadoutActivation

    sealed interface Applied : LoadoutActivation {
        override val plan: OutputPlan.Ready
        val application: OutputPlanApplication
        val ignoreRules: ConfigureGitIgnoreRulesResult
    }

    data class Stopped(
        override val context: ActivationContext,
        override val plan: OutputPlan.Ready,
        override val application: OutputPlanApplication.Incomplete,
        override val ignoreRules: ConfigureGitIgnoreRulesResult,
    ) : Applied

    data class Finished(
        override val context: ActivationContext,
        override val plan: OutputPlan.Ready,
        override val application: OutputPlanApplication.Completed,
        override val ignoreRules: ConfigureGitIgnoreRulesResult,
        /** Only includes released paths whose Git status we checked. */
        val gitVisibility: Map<OutputFilePath, GitVisibility>,
    ) : Applied
}

/**
 * Retry adoption for files we wrote but couldn't record. Otherwise they'd be left unmanaged.
 * Skip files we already wrote and recorded. Loadout rejects a second attempt to adopt them.
 */
val LoadoutActivation.Stopped.pathsToAdoptOnRetry: List<OutputFilePath>
    get() =
        when (val application = application) {
            is OutputPlanApplication.NotStarted -> plan.actions.adoptions.map(RequestedOutputAction.Adopt::path)
            is OutputPlanApplication.Interrupted -> application.pathsToAdoptOnRetry(plan)
            is OutputPlanApplication.RemovalsNotRecorded -> emptyList()
        }

/**
 * If settings are broken and the first activation only recorded some files, a retry would skip the rest.
 * Fix the settings first so the retry uses the full list.
 */
val LoadoutActivation.Stopped.layerToRepairBeforeRetry: SettingsLayer?
    get() {
        val source = context.outputFiles.source as? OutputFilesSource.Fallback ?: return null
        val interruption = application as? OutputPlanApplication.Interrupted ?: return null
        val onlySomeFilesAreRecorded =
            interruption.localState.managedOutputs.isNotEmpty() &&
                interruption.failure !is ChangeFailure.LocalStateNotSaved

        return source.layerToRepair.takeIf {
            source.substitute != OutputFilesSubstitute.ManagedFiles && onlySomeFilesAreRecorded
        }
    }

private fun OutputPlanApplication.Interrupted.pathsToAdoptOnRetry(plan: OutputPlan.Ready): List<OutputFilePath> {
    val unrecordedPath = (failure as? ChangeFailure.RecordNotSaved)?.path
    val unfinishedAdoptions =
        plan.actions.adoptions
            .filterNot { adoption ->
                val holdsRenderedContent =
                    adoption.path in writtenFiles || adoption.observedDigest == plan.rendered.digest
                holdsRenderedContent && localState.managedOutputs[adoption.path] == plan.rendered.digest
            }
            .map(RequestedOutputAction.Adopt::path)

    return plan.actions.requested
        .map(RequestedOutputAction::path)
        .filter { path -> path == unrecordedPath || path in unfinishedAdoptions }
}

class ActivateComposedLoadoutUseCase(
    private val prepareLoadoutActivation: PrepareLoadoutActivationUseCase,
    private val completeLoadoutActivation: CompleteLoadoutActivationUseCase,
) {
    operator fun invoke(input: PrepareLoadoutActivationInput): Result<LoadoutActivation, LoadoutError> =
        prepareLoadoutActivation(input).map { prepared ->
            when (val plan = prepared.plan) {
                is OutputPlan.Blocked -> LoadoutActivation.Blocked(prepared.context, plan)
                is OutputPlan.Ready ->
                    completeLoadoutActivation(
                        CompleteLoadoutActivationInput(prepared.context, plan, RepositoryModeSelection.Recorded)
                    )
            }
        }
}
