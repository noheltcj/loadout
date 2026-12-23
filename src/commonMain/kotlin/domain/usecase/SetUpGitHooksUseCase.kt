package domain.usecase

import domain.entity.GitConfigScope
import domain.entity.GitHookDefinition
import domain.entity.GitHookEvent
import domain.entity.GitHookSetting
import domain.entity.GitRepositoryLayout
import domain.entity.LoadoutFileLocations
import domain.entity.NamedHookSupport
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.policy.hookLauncherScript
import domain.policy.manualHookCall
import domain.policy.registeredHookCommand
import domain.repository.FileMutationRepository
import domain.repository.GitNamedHookRepository
import domain.repository.GitRepositoryLayoutRepository

private const val LAUNCHERS_DIRECTORY = "loadout"

sealed interface GitHookSetup {
    /** Local mode shares nothing with the team, and the launchers would be committed. */
    data object NotRequested : GitHookSetup

    data object NotAGitRepository : GitHookSetup

    /** Git runs hooks from the worktree root, and the workspace is its directory [prefix]. */
    data class NestedWorkspace(val prefix: String) : GitHookSetup

    /** This version of Git has no named hooks. Each call is a line for the shell script that Git runs on the event. */
    data class ManualIntegrationRequired(
        val postCheckoutCall: String,
        val postMergeCall: String,
    ) : GitHookSetup

    data class Evaluated(
        val postCheckout: GitHookRegistration,
        val postMerge: GitHookRegistration,
    ) : GitHookSetup

    data class Failed(val error: LoadoutError) : GitHookSetup
}

sealed interface GitHookRegistration {
    data object Registered : GitHookRegistration

    data object AlreadyRegistered : GitHookRegistration

    /** The configuration of [scope] defines a hook of this name that is not Loadout's, so nothing was saved. */
    data class NameTaken(val scope: GitConfigScope) : GitHookRegistration

    /** Someone turned the hook off in the configuration of [scope], so nothing was saved. */
    data class Disabled(val scope: GitConfigScope) : GitHookRegistration

    data class Failed(val error: LoadoutError) : GitHookRegistration
}

/** Leaves `core.hooksPath` and every script outside Loadout's own launchers alone. */
class SetUpGitHooksUseCase(
    private val gitRepositoryLayoutRepository: GitRepositoryLayoutRepository,
    private val gitNamedHookRepository: GitNamedHookRepository,
    private val fileMutationRepository: FileMutationRepository,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(): GitHookSetup =
        gitRepositoryLayoutRepository
            .resolveLayout()
            .flatMap { layout ->
                when (layout) {
                    GitRepositoryLayout.NotARepository -> Result.Success(GitHookSetup.NotAGitRepository)
                    is GitRepositoryLayout.NestedWorkspace ->
                        Result.Success(GitHookSetup.NestedWorkspace(layout.prefix))

                    is GitRepositoryLayout.Worktree -> installLaunchers().flatMap { registerHooks() }
                }
            }
            .fold(onSuccess = { setup -> setup }, onError = GitHookSetup::Failed)

    private val launchersDirectory: String
        get() = "${loadoutFileLocations.hooksDirectory}/$LAUNCHERS_DIRECTORY"

    private val GitHookEvent.launcherPath: String
        get() = "$launchersDirectory/$eventName"

    private fun installLaunchers(): Result<Unit, LoadoutError> =
        fileMutationRepository
            .createDirectories(launchersDirectory)
            .flatMap {
                GitHookEvent.entries.mapResults { event ->
                    fileMutationRepository
                        .replaceFile(event.launcherPath, hookLauncherScript(event))
                        .flatMap { fileMutationRepository.setExecutable(event.launcherPath) }
                }
            }
            .map { Unit }

    private fun registerHooks(): Result<GitHookSetup, LoadoutError> =
        gitNamedHookRepository.detectSupport().map { support ->
            when (support) {
                NamedHookSupport.Supported ->
                    GitHookSetup.Evaluated(
                        postCheckout = register(GitHookEvent.PostCheckout),
                        postMerge = register(GitHookEvent.PostMerge),
                    )

                NamedHookSupport.Unsupported ->
                    GitHookSetup.ManualIntegrationRequired(
                        postCheckoutCall = manualHookCall(GitHookEvent.PostCheckout.launcherPath),
                        postMergeCall = manualHookCall(GitHookEvent.PostMerge.launcherPath),
                    )
            }
        }

    private fun register(event: GitHookEvent): GitHookRegistration =
        gitNamedHookRepository
            .findDisablingScope(event)
            .flatMap { disablingScope ->
                if (disablingScope == null) {
                    gitNamedHookRepository.findDefinitions(event).flatMap { definitions ->
                        complete(event, definitions)
                    }
                } else {
                    Result.Success(GitHookRegistration.Disabled(disablingScope))
                }
            }
            .fold(onSuccess = { registration -> registration }, onError = GitHookRegistration::Failed)

    private fun complete(
        event: GitHookEvent,
        definitions: List<GitHookDefinition>,
    ): Result<GitHookRegistration, LoadoutError> {
        // Git refuses to run most commands while a hook has an event and no command, so the event is saved last.
        val wantedDefinitions =
            listOf(
                GitHookDefinition(
                    GitConfigScope.Local,
                    GitHookSetting.Command,
                    registeredHookCommand(event.launcherPath)
                ),
                GitHookDefinition(GitConfigScope.Local, GitHookSetting.Event, event.eventName),
            )
        val missingDefinitions = wantedDefinitions - definitions.toSet()
        val foreignDefinition = definitions.firstOrNull { definition -> definition !in wantedDefinitions }

        return if (foreignDefinition != null) {
            Result.Success(GitHookRegistration.NameTaken(foreignDefinition.scope))
        } else {
            missingDefinitions
                .mapResults { definition ->
                    gitNamedHookRepository.saveSetting(event, definition.setting, definition.value)
                }
                .flatMap { requireRegistered(event) }
                .map {
                    if (missingDefinitions.isEmpty()) {
                        GitHookRegistration.AlreadyRegistered
                    } else {
                        GitHookRegistration.Registered
                    }
                }
        }
    }

    private fun requireRegistered(event: GitHookEvent): Result<Unit, LoadoutError> =
        gitNamedHookRepository.isRegistered(event).flatMap { isRegistered ->
            if (isRegistered) {
                Result.Success(Unit)
            } else {
                Result.Error(
                    LoadoutError.ConfigurationError(
                        "Git saved the configuration, but 'git hook list ${event.eventName}' does not show the hook"
                    )
                )
            }
        }
}
