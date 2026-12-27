package domain.usecase

import domain.entity.Loadout
import domain.entity.LoadoutMetadata
import domain.entity.LocalLoadoutStateReading
import domain.entity.OutputPlan
import domain.entity.RepositoryMode
import domain.entity.error.AdoptionRejection
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.toNonEmptyListOrNull
import domain.guidance.GuidanceInjection
import domain.guidance.guidanceInjection
import domain.repository.EnvironmentRepository
import domain.repository.LoadoutRepository
import domain.repository.LocalLoadoutStateRepository
import domain.settings.EffectiveSettings
import domain.settings.RepositorySettingsReading
import domain.settings.ResolveEffectiveSettingsUseCase
import domain.settings.readableSettings

data class InitializeLoadoutProjectInput(
    val mode: RepositoryMode,
    val defaultLoadoutName: String,
    val defaultLoadoutDescription: String,
    val adoptedPaths: Set<String>,
)

sealed interface RepositoryDefaultLoadoutOutcome {
    data class Preserved(val loadoutName: String) : RepositoryDefaultLoadoutOutcome

    data class Selected(val loadoutName: String) : RepositoryDefaultLoadoutOutcome

    data object ClearedStaleSelection : RepositoryDefaultLoadoutOutcome

    data object Unset : RepositoryDefaultLoadoutOutcome

    /** Saving a default would replace settings that could not be read, or drop invalid values. */
    data object SettingsLeftUnchanged : RepositoryDefaultLoadoutOutcome
}

sealed interface InitialSelection {
    val loadoutName: String
    val repositoryDefault: RepositoryDefaultLoadoutOutcome

    data class Created(
        override val loadoutName: String,
        override val repositoryDefault: RepositoryDefaultLoadoutOutcome,
    ) : InitialSelection

    data class Existing(
        override val loadoutName: String,
        override val repositoryDefault: RepositoryDefaultLoadoutOutcome,
    ) : InitialSelection
}

sealed interface InitializeLoadoutProjectResult {
    /** Nothing was saved, so the same command can be repeated. */
    data class Blocked(val activation: LoadoutActivation.Blocked) : InitializeLoadoutProjectResult

    /** The new loadout was saved, and no output file changed. */
    data class RepositoryDefaultNotSaved(
        val createdLoadoutName: String,
        val error: LoadoutError,
    ) : InitializeLoadoutProjectResult

    /** Any new loadout and repository default were saved, so repeating the command activates the same loadout. */
    data class Stopped(
        val selection: InitialSelection,
        val activation: LoadoutActivation.Stopped,
    ) : InitializeLoadoutProjectResult

    data class Initialized(
        val selection: InitialSelection,
        val activation: LoadoutActivation.Finished,
        val hooks: GitHookSetup,
    ) : InitializeLoadoutProjectResult

    /** Several loadouts exist, but there's no active loadout or valid default. */
    data class NoSelection(
        val context: ActivationContext,
        val guidanceInjection: GuidanceInjection,
        val localState: LocalLoadoutStateReading,
        val repositoryDefault: RepositoryDefaultLoadoutOutcome,
        val ignoreRules: ConfigureGitIgnoreRulesResult,
        val hooks: GitHookSetup,
    ) : InitializeLoadoutProjectResult
}

class InitializeLoadoutProjectUseCase(
    private val listLoadouts: ListLoadoutsUseCase,
    private val loadoutRepository: LoadoutRepository,
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val environmentRepository: EnvironmentRepository,
    private val composeLoadout: ComposeLoadoutUseCase,
    private val prepareLoadoutActivation: PrepareLoadoutActivationUseCase,
    private val completeLoadoutActivation: CompleteLoadoutActivationUseCase,
    private val resolveActivationContext: ResolveActivationContextUseCase,
    private val resolveEffectiveSettings: ResolveEffectiveSettingsUseCase,
    private val updateRepositorySettings: UpdateRepositorySettingsUseCase,
    private val setUpGitHooks: SetUpGitHooksUseCase,
    private val configureGitIgnoreRules: ConfigureGitIgnoreRulesUseCase,
) {
    operator fun invoke(input: InitializeLoadoutProjectInput): Result<InitializeLoadoutProjectResult, LoadoutError> {
        val settings = resolveEffectiveSettings()

        return listLoadouts().flatMap { loadouts ->
            if (loadouts.isEmpty()) {
                initializeNewRepository(input, settings)
            } else {
                initializeExistingLoadouts(input, settings, loadouts)
            }
        }
    }

    private fun initializeNewRepository(
        input: InitializeLoadoutProjectInput,
        settings: EffectiveSettings,
    ): Result<InitializeLoadoutProjectResult, LoadoutError> {
        if (loadoutRepository.exists(input.defaultLoadoutName)) {
            return Result.Error(LoadoutError.LoadoutAlreadyExists(input.defaultLoadoutName))
        }

        val now = environmentRepository.currentTimeMillis()
        val loadout =
            Loadout(
                name = input.defaultLoadoutName,
                description = input.defaultLoadoutDescription,
                metadata = LoadoutMetadata(createdAt = now, updatedAt = now),
            )
        val selection =
            InitialSelection.Created(
                loadoutName = loadout.name,
                repositoryDefault =
                repositoryDefaultOutcome(input.mode, settings.repositorySettings, loadouts = listOf(loadout)),
            )

        return activate(input, settings, loadout, selection) { finish ->
            loadoutRepository.save(loadout).flatMap {
                applyRepositoryDefault(selection.repositoryDefault, settings.repositorySettings).fold(
                    onSuccess = { Result.Success(finish()) },
                    onError = { error ->
                        Result.Success(InitializeLoadoutProjectResult.RepositoryDefaultNotSaved(loadout.name, error))
                    },
                )
            }
        }
    }

    private fun initializeExistingLoadouts(
        input: InitializeLoadoutProjectInput,
        settings: EffectiveSettings,
        loadouts: List<Loadout>,
    ): Result<InitializeLoadoutProjectResult, LoadoutError> {
        val localState = localLoadoutStateRepository.loadLocalState()
        val configuredDefaultLoadoutName = settings.repositorySettings.readableSettings?.defaultLoadoutName
        val repositoryDefault = repositoryDefaultOutcome(input.mode, settings.repositorySettings, loadouts)
        val loadout =
            loadouts.named(localState.activeLoadoutName)
                ?: loadouts.named(configuredDefaultLoadoutName)
                ?: loadouts.singleOrNull()

        return if (loadout == null) {
            val context = resolveActivationContext(settings, localState)

            rejectAdoptions(input.adoptedPaths, context).flatMap {
                finishWithoutSelection(input.mode, settings, context, localState, repositoryDefault)
            }
        } else {
            val selection = InitialSelection.Existing(loadout.name, repositoryDefault)

            activate(input, settings, loadout, selection) { finish ->
                applyRepositoryDefault(repositoryDefault, settings.repositorySettings).map { finish() }
            }
        }
    }

    /** Call [save] only after checking for conflicts. It calls `finish` to write the output files. */
    private fun activate(
        input: InitializeLoadoutProjectInput,
        settings: EffectiveSettings,
        loadout: Loadout,
        selection: InitialSelection,
        save: (finish: () -> InitializeLoadoutProjectResult) -> Result<InitializeLoadoutProjectResult, LoadoutError>,
    ): Result<InitializeLoadoutProjectResult, LoadoutError> =
        composeLoadout(loadout).flatMap { composedOutput ->
            prepareLoadoutActivation(
                PrepareLoadoutActivationInput(composedOutput, settings, input.adoptedPaths)
            ).flatMap { prepared ->
                when (val plan = prepared.plan) {
                    is OutputPlan.Blocked ->
                        Result.Success(
                            InitializeLoadoutProjectResult.Blocked(LoadoutActivation.Blocked(prepared.context, plan))
                        )

                    is OutputPlan.Ready ->
                        save { completeActivation(input.mode, prepared.context, plan, selection) }
                }
            }
        }

    private fun completeActivation(
        mode: RepositoryMode,
        context: ActivationContext,
        plan: OutputPlan.Ready,
        selection: InitialSelection,
    ): InitializeLoadoutProjectResult {
        val input = CompleteLoadoutActivationInput(context, plan, RepositoryModeSelection.Requested(mode))

        return when (val activation = completeLoadoutActivation(input)) {
            is LoadoutActivation.Stopped -> InitializeLoadoutProjectResult.Stopped(selection, activation)
            is LoadoutActivation.Finished ->
                InitializeLoadoutProjectResult.Initialized(selection, activation, setUpHooks(mode))
        }
    }

    private fun finishWithoutSelection(
        mode: RepositoryMode,
        settings: EffectiveSettings,
        context: ActivationContext,
        localState: LocalLoadoutStateReading,
        repositoryDefault: RepositoryDefaultLoadoutOutcome,
    ): Result<InitializeLoadoutProjectResult, LoadoutError> =
        applyRepositoryDefault(repositoryDefault, settings.repositorySettings).map {
            InitializeLoadoutProjectResult.NoSelection(
                context = context,
                guidanceInjection = settings.guidanceInjection,
                localState = localState,
                repositoryDefault = repositoryDefault,
                ignoreRules =
                configureGitIgnoreRules(
                    ConfigureGitIgnoreRulesInput(
                        claim = localState.toWorktreeClaim(),
                        fragmentsHome = context.repositorySettings.fragmentsHome,
                        modeSelection = RepositoryModeSelection.Requested(mode),
                    )
                ),
                hooks = setUpHooks(mode),
            )
        }

    private fun rejectAdoptions(
        adoptedPaths: Set<String>,
        context: ActivationContext,
    ): Result<Unit, LoadoutError> =
        adoptedPaths
            .map(AdoptionRejection::NoLoadoutToActivate)
            .toNonEmptyListOrNull()
            ?.let { rejections -> Result.Error(context.rejectAdoptions(rejections)) }
            ?: Result.Success(Unit)

    private fun applyRepositoryDefault(
        outcome: RepositoryDefaultLoadoutOutcome,
        repositorySettings: RepositorySettingsReading,
    ): Result<Unit, LoadoutError> =
        when (outcome) {
            is RepositoryDefaultLoadoutOutcome.Preserved,
            RepositoryDefaultLoadoutOutcome.Unset,
            RepositoryDefaultLoadoutOutcome.SettingsLeftUnchanged,
            -> Result.Success(Unit)

            is RepositoryDefaultLoadoutOutcome.Selected ->
                updateRepositorySettings(
                    repositorySettings,
                    RepositorySettingsUpdateInput.DefaultLoadout(outcome.loadoutName),
                ).map { Unit }

            RepositoryDefaultLoadoutOutcome.ClearedStaleSelection ->
                updateRepositorySettings(repositorySettings, RepositorySettingsUpdateInput.DefaultLoadout(null))
                    .map { Unit }
        }

    private fun setUpHooks(mode: RepositoryMode): GitHookSetup =
        when (mode) {
            RepositoryMode.Shared -> setUpGitHooks()
            RepositoryMode.Local -> GitHookSetup.NotRequested
        }
}

private val LocalLoadoutStateReading.activeLoadoutName: String?
    get() =
        when (this) {
            is LocalLoadoutStateReading.Readable -> state.activeLoadoutName
            is LocalLoadoutStateReading.Unreadable -> null
        }

private fun List<Loadout>.named(name: String?): Loadout? = find { loadout -> loadout.name == name }

private fun repositoryDefaultOutcome(
    mode: RepositoryMode,
    repositorySettings: RepositorySettingsReading,
    loadouts: List<Loadout>,
): RepositoryDefaultLoadoutOutcome {
    val configuredDefaultLoadoutName = repositorySettings.readableSettings?.defaultLoadoutName
    val configuredDefault = loadouts.named(configuredDefaultLoadoutName)
    val onlyLoadout = loadouts.singleOrNull()

    return when {
        configuredDefault != null -> RepositoryDefaultLoadoutOutcome.Preserved(configuredDefault.name)

        repositorySettings is RepositorySettingsReading.Unreadable ->
            RepositoryDefaultLoadoutOutcome.SettingsLeftUnchanged

        // Local mode keeps repository settings untracked, so init never writes them.
        mode == RepositoryMode.Local -> RepositoryDefaultLoadoutOutcome.Unset
        repositorySettings.warnings.isNotEmpty() -> RepositoryDefaultLoadoutOutcome.SettingsLeftUnchanged
        onlyLoadout != null -> RepositoryDefaultLoadoutOutcome.Selected(onlyLoadout.name)
        configuredDefaultLoadoutName != null -> RepositoryDefaultLoadoutOutcome.ClearedStaleSelection
        else -> RepositoryDefaultLoadoutOutcome.Unset
    }
}
