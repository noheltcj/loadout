package domain.usecase

import domain.entity.OutputPlan
import domain.entity.OutputPlanApplication
import domain.policy.pathOrDefault

data class CompleteLoadoutActivationInput(
    val context: ActivationContext,
    val plan: OutputPlan.Ready,
    val modeSelection: RepositoryModeSelection,
)

class CompleteLoadoutActivationUseCase(
    private val applyOutputPlan: ApplyOutputPlanUseCase,
    private val configureGitIgnoreRules: ConfigureGitIgnoreRulesUseCase,
    private val checkReleasedFileVisibility: CheckReleasedFileVisibilityUseCase,
) {
    operator fun invoke(input: CompleteLoadoutActivationInput): LoadoutActivation.Applied {
        val context = input.context
        val plan = input.plan
        val application =
            applyOutputPlan(ApplyOutputPlanInput(plan, context.repositorySettings.fragmentsHome.pathOrDefault))
        val ignoreRules =
            configureGitIgnoreRules(
                ConfigureGitIgnoreRulesInput(
                    claim = application.localState.toWorktreeClaim(),
                    fragmentsHome = context.repositorySettings.fragmentsHome,
                    modeSelection = input.modeSelection,
                )
            )

        return when (application) {
            is OutputPlanApplication.Incomplete ->
                LoadoutActivation.Stopped(context, plan, application, ignoreRules)

            is OutputPlanApplication.Completed ->
                LoadoutActivation.Finished(
                    context = context,
                    plan = plan,
                    application = application,
                    ignoreRules = ignoreRules,
                    gitVisibility =
                    if (ignoreRules == ConfigureGitIgnoreRulesResult.NotAGitRepository) {
                        emptyMap()
                    } else {
                        checkReleasedFileVisibility(plan.actions.releases)
                    },
                )
        }
    }
}
