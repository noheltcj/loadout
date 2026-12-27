package cli.di

import cli.Constants
import data.filesystem.FileLock
import data.git.GitCommandRunner
import data.repository.FileBasedFragmentRepository
import data.repository.FileBasedGitExcludeRepository
import data.repository.FileBasedLoadoutRepository
import data.repository.FileBasedLocalLoadoutStateRepository
import data.repository.FileBasedRepositorySettingsRepository
import data.repository.FileBasedUserSettingsRepository
import data.repository.FileSystemFragmentDestinationRepository
import data.repository.FileSystemReadablePathRepository
import data.repository.KtorRemoteFragmentSourceRepository
import data.repository.ProcessGitIgnoreRepository
import data.repository.ProcessGitIndexRepository
import data.repository.ProcessGitNamedHookRepository
import data.repository.ProcessGitRepositoryLayoutRepository
import data.repository.Sha256FileDigestRepository
import data.serialization.JsonSerializer
import domain.entity.LoadoutFileLocations
import domain.reading.ReadTextUseCase
import domain.repository.EnvironmentRepository
import domain.repository.FileMutationRepository
import domain.repository.FileQueryRepository
import domain.repository.LocalLoadoutStateRepository
import domain.settings.ResolveEffectiveSettingsUseCase
import domain.usecase.ActivateComposedLoadoutUseCase
import domain.usecase.ApplyOutputPlanUseCase
import domain.usecase.BackUpOutputFilesUseCase
import domain.usecase.CheckLoadoutSyncUseCase
import domain.usecase.CheckReleasedFileVisibilityUseCase
import domain.usecase.CompleteLoadoutActivationUseCase
import domain.usecase.ComposeLoadoutUseCase
import domain.usecase.ConfigureGitIgnoreRulesUseCase
import domain.usecase.CopyFragmentUseCase
import domain.usecase.CreateLoadoutUseCase
import domain.usecase.FindLinkedFragmentSourcesUseCase
import domain.usecase.GetLoadoutUseCase
import domain.usecase.GetRepositorySettingsUseCase
import domain.usecase.GetTargetLoadoutForSyncUseCase
import domain.usecase.GetUserSettingsUseCase
import domain.usecase.IgnoreFragmentsHomesUseCase
import domain.usecase.InitializeLoadoutProjectUseCase
import domain.usecase.InspectOutputPathUseCase
import domain.usecase.LinkFragmentToLoadoutUseCase
import domain.usecase.ListLoadoutsUseCase
import domain.usecase.PlanOutputChangesUseCase
import domain.usecase.PrepareLoadoutActivationUseCase
import domain.usecase.PreviewLoadoutOutputUseCase
import domain.usecase.ReadCurrentLoadoutStatusUseCase
import domain.usecase.RemoveLoadoutUseCase
import domain.usecase.RenderLoadoutOutputUseCase
import domain.usecase.ResolveActivationContextUseCase
import domain.usecase.ResolveOutputFilesUseCase
import domain.usecase.SetUpGitHooksUseCase
import domain.usecase.SyncLoadoutUseCase
import domain.usecase.UnlinkFragmentFromLoadoutUseCase
import domain.usecase.UpdateRepositorySettingsUseCase
import domain.usecase.UpdateUserSettingsUseCase
import domain.usecase.UseLoadoutUseCase

fun <T> withApplicationScope(scopedBlock: ApplicationScope.() -> T): T {
    val fileRepositories = provideFileRepositories()
    val fileQueryRepository = fileRepositories.query
    val fileMutationRepository = fileRepositories.mutation
    val environmentRepository = provideEnvironmentRepository()
    val serializer = JsonSerializer()
    val loadoutFileLocations =
        LoadoutFileLocations(
            localStateFile = Constants.LOCAL_LOADOUT_STATE_FILE,
            repositorySettingsFile = Constants.REPOSITORY_SETTINGS_FILE,
            loadoutsDirectory = Constants.LOADOUTS_DIR,
            backupsDirectory = Constants.BACKUPS_DIR,
            hooksDirectory = Constants.HOOKS_DIR,
        )

    val localLoadoutStateRepository =
        FileBasedLocalLoadoutStateRepository(
            fileQueryRepository = fileQueryRepository,
            fileMutationRepository = fileMutationRepository,
            serializer = serializer,
            loadoutFileLocations = loadoutFileLocations,
        )
    val repositorySettingsRepository =
        FileBasedRepositorySettingsRepository(
            fileQueryRepository = fileQueryRepository,
            fileMutationRepository = fileMutationRepository,
            serializer = serializer,
            repositorySettingsFile = loadoutFileLocations.repositorySettingsFile,
        )
    val userSettingsRepository =
        FileBasedUserSettingsRepository(
            fileQueryRepository = fileQueryRepository,
            fileMutationRepository = fileMutationRepository,
            environmentRepository = environmentRepository,
            serializer = serializer,
        )
    val remoteFragmentSourceRepository = provideRemoteFragmentSourceRepository()
    val fragmentDestinationRepository = FileSystemFragmentDestinationRepository(fileQueryRepository)
    val loadoutRepository =
        FileBasedLoadoutRepository(
            fileQueryRepository = fileQueryRepository,
            fileMutationRepository = fileMutationRepository,
            serializer = serializer,
            loadoutsDirectory = loadoutFileLocations.loadoutsDirectory,
        )
    val fragmentRepository =
        FileBasedFragmentRepository(
            fileQueryRepository = fileQueryRepository,
            environmentRepository = environmentRepository,
        )
    val gitCommandRunner = provideGitCommandRunner()
    val gitRepositoryLayoutRepository =
        ProcessGitRepositoryLayoutRepository(
            gitCommandRunner = gitCommandRunner,
            fileQueryRepository = fileQueryRepository,
        )
    val gitIndexRepository =
        ProcessGitIndexRepository(
            gitCommandRunner = gitCommandRunner,
            fileQueryRepository = fileQueryRepository,
        )
    val gitExcludeRepository =
        FileBasedGitExcludeRepository(
            fileQueryRepository = fileQueryRepository,
            fileMutationRepository = fileMutationRepository,
            fileLock = provideFileLock(),
        )
    val gitIgnoreRepository = ProcessGitIgnoreRepository(gitCommandRunner)
    val fileDigestRepository =
        Sha256FileDigestRepository(
            fileQueryRepository = fileQueryRepository,
        )

    val composeLoadout =
        ComposeLoadoutUseCase(
            fragmentRepository = fragmentRepository,
        )
    val getRepositorySettings =
        GetRepositorySettingsUseCase(
            repositorySettingsRepository = repositorySettingsRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val resolveEffectiveSettings =
        ResolveEffectiveSettingsUseCase(
            repositorySettingsRepository = repositorySettingsRepository,
            userSettingsRepository = userSettingsRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val resolveOutputFiles =
        ResolveOutputFilesUseCase(
            localLoadoutStateRepository = localLoadoutStateRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val renderLoadoutOutput =
        RenderLoadoutOutputUseCase(
            fileDigestRepository = fileDigestRepository,
        )
    val previewLoadoutOutput =
        PreviewLoadoutOutputUseCase(
            renderLoadoutOutput = renderLoadoutOutput,
            loadoutFileLocations = loadoutFileLocations,
        )
    val resolveActivationContext =
        ResolveActivationContextUseCase(
            resolveOutputFiles = resolveOutputFiles,
        )
    val getUserSettings =
        GetUserSettingsUseCase(
            userSettingsRepository = userSettingsRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val updateUserSettings =
        UpdateUserSettingsUseCase(
            userSettingsRepository = userSettingsRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val inspectOutputPath =
        InspectOutputPathUseCase(
            fileQueryRepository = fileQueryRepository,
            fileDigestRepository = fileDigestRepository,
        )
    val configureGitIgnoreRules =
        ConfigureGitIgnoreRulesUseCase(
            gitRepositoryLayoutRepository = gitRepositoryLayoutRepository,
            gitExcludeRepository = gitExcludeRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val ignoreFragmentsHomes =
        IgnoreFragmentsHomesUseCase(
            gitRepositoryLayoutRepository = gitRepositoryLayoutRepository,
            gitExcludeRepository = gitExcludeRepository,
        )
    val backUpOutputFiles =
        BackUpOutputFilesUseCase(
            fileQueryRepository = fileQueryRepository,
            fileMutationRepository = fileMutationRepository,
            fileDigestRepository = fileDigestRepository,
            environmentRepository = environmentRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val findLinkedFragmentSources =
        FindLinkedFragmentSourcesUseCase(
            loadoutRepository = loadoutRepository,
            fileQueryRepository = fileQueryRepository,
        )
    val planOutputChanges =
        PlanOutputChangesUseCase(
            fileQueryRepository = fileQueryRepository,
            gitIndexRepository = gitIndexRepository,
            findLinkedFragmentSources = findLinkedFragmentSources,
            inspectOutputPath = inspectOutputPath,
        )
    val prepareLoadoutActivation =
        PrepareLoadoutActivationUseCase(
            renderLoadoutOutput = renderLoadoutOutput,
            resolveActivationContext = resolveActivationContext,
            localLoadoutStateRepository = localLoadoutStateRepository,
            planOutputChanges = planOutputChanges,
        )
    val applyOutputPlan =
        ApplyOutputPlanUseCase(
            backUpOutputFiles = backUpOutputFiles,
            inspectOutputPath = inspectOutputPath,
            fileMutationRepository = fileMutationRepository,
            localLoadoutStateRepository = localLoadoutStateRepository,
        )
    val completeLoadoutActivation =
        CompleteLoadoutActivationUseCase(
            applyOutputPlan = applyOutputPlan,
            configureGitIgnoreRules = configureGitIgnoreRules,
            checkReleasedFileVisibility = CheckReleasedFileVisibilityUseCase(inspectOutputPath, gitIgnoreRepository),
        )
    val activateComposedLoadout =
        ActivateComposedLoadoutUseCase(
            prepareLoadoutActivation = prepareLoadoutActivation,
            completeLoadoutActivation = completeLoadoutActivation,
        )
    val getLoadout =
        GetLoadoutUseCase(
            loadoutRepository = loadoutRepository,
        )
    val listLoadouts =
        ListLoadoutsUseCase(
            loadoutRepository = loadoutRepository
        )
    val createLoadout =
        CreateLoadoutUseCase(
            loadoutRepository = loadoutRepository,
            fragmentRepository = fragmentRepository,
            environmentRepository = environmentRepository
        )
    val linkFragmentToLoadout =
        LinkFragmentToLoadoutUseCase(
            fragmentRepository = fragmentRepository,
            environmentRepository = environmentRepository,
            getLoadout = getLoadout,
            loadoutRepository = loadoutRepository
        )
    val unlinkFragmentFromLoadout =
        UnlinkFragmentFromLoadoutUseCase(
            environmentRepository = environmentRepository,
            getLoadout = getLoadout,
            loadoutRepository = loadoutRepository
        )
    val removeLoadout =
        RemoveLoadoutUseCase(
            loadoutRepository = loadoutRepository,
            localLoadoutStateRepository = localLoadoutStateRepository
        )
    val useLoadout =
        UseLoadoutUseCase(
            getLoadout = getLoadout,
            composeLoadout = composeLoadout,
            resolveEffectiveSettings = resolveEffectiveSettings,
            previewLoadoutOutput = previewLoadoutOutput,
            activateComposedLoadout = activateComposedLoadout
        )
    val getTargetLoadoutForSync =
        GetTargetLoadoutForSyncUseCase(
            localLoadoutStateRepository = localLoadoutStateRepository,
            getLoadout = getLoadout
        )
    val syncLoadout =
        SyncLoadoutUseCase(
            resolveEffectiveSettings = resolveEffectiveSettings,
            getTargetLoadoutForSync = getTargetLoadoutForSync,
            composeLoadout = composeLoadout,
            previewLoadoutOutput = previewLoadoutOutput,
            activateComposedLoadout = activateComposedLoadout
        )
    val readCurrentLoadoutStatus =
        ReadCurrentLoadoutStatusUseCase(
            localLoadoutStateRepository = localLoadoutStateRepository,
            getLoadout = getLoadout,
            composeLoadout = composeLoadout,
            renderLoadoutOutput = renderLoadoutOutput,
        )
    val checkLoadoutSync =
        CheckLoadoutSyncUseCase(
            localLoadoutStateRepository = localLoadoutStateRepository,
            getLoadout = getLoadout,
            composeLoadout = composeLoadout,
            prepareLoadoutActivation = prepareLoadoutActivation,
        )
    val updateRepositorySettings =
        UpdateRepositorySettingsUseCase(
            repositorySettingsRepository = repositorySettingsRepository,
            getLoadout = getLoadout,
            findLinkedFragmentSources = findLinkedFragmentSources,
            loadoutFileLocations = loadoutFileLocations,
        )
    val setUpGitHooks =
        SetUpGitHooksUseCase(
            gitRepositoryLayoutRepository = gitRepositoryLayoutRepository,
            gitNamedHookRepository = ProcessGitNamedHookRepository(gitCommandRunner),
            fileMutationRepository = fileMutationRepository,
            loadoutFileLocations = loadoutFileLocations,
        )
    val copyFragment =
        CopyFragmentUseCase(
            fileQueryRepository = fileQueryRepository,
            fileMutationRepository = fileMutationRepository,
            fragmentDestinationRepository = fragmentDestinationRepository,
            remoteFragmentSourceRepository = remoteFragmentSourceRepository,
            getRepositorySettings = getRepositorySettings,
        )
    val readText =
        ReadTextUseCase(
            readablePathRepository =
            FileSystemReadablePathRepository(
                fileQueryRepository = fileQueryRepository,
                gitCommandRunner = gitCommandRunner,
            ),
        )
    val initializeLoadoutProject =
        InitializeLoadoutProjectUseCase(
            listLoadouts = listLoadouts,
            loadoutRepository = loadoutRepository,
            localLoadoutStateRepository = localLoadoutStateRepository,
            environmentRepository = environmentRepository,
            composeLoadout = composeLoadout,
            prepareLoadoutActivation = prepareLoadoutActivation,
            completeLoadoutActivation = completeLoadoutActivation,
            resolveActivationContext = resolveActivationContext,
            resolveEffectiveSettings = resolveEffectiveSettings,
            updateRepositorySettings = updateRepositorySettings,
            setUpGitHooks = setUpGitHooks,
            configureGitIgnoreRules = configureGitIgnoreRules,
        )

    return try {
        scopedBlock(
            ApplicationScope(
                fileQueryRepository = fileQueryRepository,
                fileMutationRepository = fileMutationRepository,
                environmentRepository = environmentRepository,
                localLoadoutStateRepository = localLoadoutStateRepository,
                createLoadout = createLoadout,
                listLoadouts = listLoadouts,
                linkFragmentToLoadout = linkFragmentToLoadout,
                unlinkFragmentFromLoadout = unlinkFragmentFromLoadout,
                removeLoadout = removeLoadout,
                useLoadout = useLoadout,
                syncLoadout = syncLoadout,
                initializeLoadoutProject = initializeLoadoutProject,
                readCurrentLoadoutStatus = readCurrentLoadoutStatus,
                checkLoadoutSync = checkLoadoutSync,
                resolveEffectiveSettings = resolveEffectiveSettings,
                updateRepositorySettings = updateRepositorySettings,
                ignoreFragmentsHomes = ignoreFragmentsHomes,
                resolveOutputFiles = resolveOutputFiles,
                getUserSettings = getUserSettings,
                updateUserSettings = updateUserSettings,
                copyFragment = copyFragment,
                readText = readText,
            )
        )
    } finally {
        remoteFragmentSourceRepository.close()
    }
}

data class ApplicationScope(
    val fileQueryRepository: FileQueryRepository,
    val fileMutationRepository: FileMutationRepository,
    val environmentRepository: EnvironmentRepository,
    val localLoadoutStateRepository: LocalLoadoutStateRepository,
    val createLoadout: CreateLoadoutUseCase,
    val listLoadouts: ListLoadoutsUseCase,
    val linkFragmentToLoadout: LinkFragmentToLoadoutUseCase,
    val unlinkFragmentFromLoadout: UnlinkFragmentFromLoadoutUseCase,
    val removeLoadout: RemoveLoadoutUseCase,
    val useLoadout: UseLoadoutUseCase,
    val syncLoadout: SyncLoadoutUseCase,
    val initializeLoadoutProject: InitializeLoadoutProjectUseCase,
    val readCurrentLoadoutStatus: ReadCurrentLoadoutStatusUseCase,
    val checkLoadoutSync: CheckLoadoutSyncUseCase,
    val resolveEffectiveSettings: ResolveEffectiveSettingsUseCase,
    val updateRepositorySettings: UpdateRepositorySettingsUseCase,
    val ignoreFragmentsHomes: IgnoreFragmentsHomesUseCase,
    val resolveOutputFiles: ResolveOutputFilesUseCase,
    val getUserSettings: GetUserSettingsUseCase,
    val updateUserSettings: UpdateUserSettingsUseCase,
    val copyFragment: CopyFragmentUseCase,
    val readText: ReadTextUseCase,
)

data class FileRepositories(
    val query: FileQueryRepository,
    val mutation: FileMutationRepository,
)

expect fun provideFileRepositories(): FileRepositories

expect fun provideEnvironmentRepository(): EnvironmentRepository

expect fun provideRemoteFragmentSourceRepository(): KtorRemoteFragmentSourceRepository

expect fun provideGitCommandRunner(): GitCommandRunner

expect fun provideFileLock(): FileLock
