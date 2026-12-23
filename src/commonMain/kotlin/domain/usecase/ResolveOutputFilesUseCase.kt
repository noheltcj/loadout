package domain.usecase

import domain.entity.LoadoutFileLocations
import domain.entity.LocalLoadoutStateReading
import domain.entity.UserSettingsFile
import domain.entity.managedOutputs
import domain.policy.FragmentsHomeReading
import domain.policy.OutputFilePath
import domain.policy.OutputFilesReading
import domain.policy.RepositorySettingsRepair
import domain.policy.SettingsLayer
import domain.policy.UserSettingsRepair
import domain.policy.UserSettingsRepairWarning
import domain.policy.readKnownOutputFiles
import domain.policy.repairUserSettings
import domain.policy.repairUserSettingsForRepository
import domain.repository.LocalLoadoutStateRepository
import domain.repository.UserSettingsRepository

private val builtInOutputFiles = listOf("CLAUDE.md", "AGENTS.md", "GEMINI.md").map(::OutputFilePath)

data class OutputFilesResolution(
    /** Never empty. */
    val outputFiles: List<OutputFilePath>,
    val source: OutputFilesSource,
    val generalUserSettingsWarnings: List<UserSettingsRepairWarning>,
    /** Entries that only this repository's fragments home rules out. */
    val repositorySpecificUserSettingsWarnings: List<UserSettingsRepairWarning>,
) {
    val userSettingsWarnings: List<UserSettingsRepairWarning>
        get() = generalUserSettingsWarnings + repositorySpecificUserSettingsWarnings
}

sealed interface OutputFilesSource {
    data object BuiltInDefault : OutputFilesSource

    data object RepositorySetting : OutputFilesSource

    data class UserSetting(
        val overriddenRepositorySetting: List<OutputFilePath>?,
    ) : OutputFilesSource

    /** The list that applies stays unknown until the settings of [layerToRepair] are repaired. */
    data class Fallback(
        val layerToRepair: SettingsLayer,
        val substitute: OutputFilesSubstitute,
    ) : OutputFilesSource
}

sealed interface OutputFilesSubstitute {
    /** Every file with a record, because the record does not say which ones the unknown list still names. */
    data object ManagedFiles : OutputFilesSubstitute

    data class ValidEntries(val listedIn: SettingsLayer) : OutputFilesSubstitute

    data object RepositorySetting : OutputFilesSubstitute

    data object BuiltInDefault : OutputFilesSubstitute
}

/**
 * A layer that sets a list replaces the whole list. The user setting wins because the generated files are per-clone
 * files that serve only this developer's agents. While the list that applies is unknown, the managed files stay, because
 * any other list would remove or release some of them.
 */
class ResolveOutputFilesUseCase(
    private val userSettingsRepository: UserSettingsRepository,
    private val localLoadoutStateRepository: LocalLoadoutStateRepository,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(
        repositorySettings: RepositorySettingsRepair,
        localState: LocalLoadoutStateReading = localLoadoutStateRepository.loadLocalState(),
    ): OutputFilesResolution {
        val userSettingsFile = userSettingsRepository.loadUserSettings()
        val userSettings =
            repairUserSettingsForRepository(
                file = userSettingsFile,
                loadoutFileLocations = loadoutFileLocations,
                fragmentsHome = repositorySettings.settings.fragmentsHome,
            )
        val (outputFiles, source) =
            chooseOutputFiles(
                userOutputFiles = readUserOutputFiles(userSettingsFile, userSettings, repositorySettings.fragmentsHome),
                repositoryOutputFiles = repositorySettings.outputFiles,
                managedFiles = localState.managedOutputs.keys.toList(),
            )

        val reportedWarnings =
            if (source.mayKeepIgnoredUserEntries(repositorySettings.fragmentsHome)) {
                emptyList()
            } else {
                userSettings.warnings
            }
        val warningsInEveryRepository = repairUserSettings(userSettingsFile, loadoutFileLocations).warnings
        val (generalWarnings, repositorySpecificWarnings) =
            reportedWarnings.partition { warning -> warning in warningsInEveryRepository }

        return OutputFilesResolution(
            outputFiles = outputFiles,
            source = source,
            generalUserSettingsWarnings = generalWarnings,
            repositorySpecificUserSettingsWarnings = repositorySpecificWarnings,
        )
    }

    /** A valid list stays known when only this repository's fragments home rules out an entry. */
    private fun readUserOutputFiles(
        file: UserSettingsFile,
        repairForRepository: UserSettingsRepair,
        fragmentsHome: FragmentsHomeReading,
    ): OutputFilesReading {
        val reading = repairForRepository.outputFiles
        val listIsValid = repairUserSettings(file, loadoutFileLocations).outputFiles !is OutputFilesReading.Unknown

        return when {
            reading !is OutputFilesReading.Unknown || !listIsValid -> reading
            fragmentsHome is FragmentsHomeReading.Known ->
                readKnownOutputFiles(repairForRepository.settings.outputFiles)

            else -> reading.copy(layerToRepair = SettingsLayer.Repository)
        }
    }
}

/** A managed file stays although the default fragments home rules it out, so no warning may call its entry ignored. */
private fun OutputFilesSource.mayKeepIgnoredUserEntries(fragmentsHome: FragmentsHomeReading): Boolean =
    fragmentsHome == FragmentsHomeReading.Unknown &&
        this == OutputFilesSource.Fallback(SettingsLayer.Repository, OutputFilesSubstitute.ManagedFiles)

private fun chooseOutputFiles(
    userOutputFiles: OutputFilesReading,
    repositoryOutputFiles: OutputFilesReading,
    managedFiles: List<OutputFilePath>,
): Pair<List<OutputFilePath>, OutputFilesSource> =
    when (userOutputFiles) {
        is OutputFilesReading.Listed ->
            userOutputFiles.outputFiles to
                OutputFilesSource.UserSetting(
                    overriddenRepositorySetting = (repositoryOutputFiles as? OutputFilesReading.Listed)?.outputFiles
                )

        is OutputFilesReading.Unknown ->
            chooseSubstitute(
                unknownOutputFiles = userOutputFiles,
                listedIn = SettingsLayer.User,
                nextLayer = repositoryOutputFiles,
                managedFiles = managedFiles,
            )

        OutputFilesReading.NotSet ->
            when (repositoryOutputFiles) {
                is OutputFilesReading.Listed -> repositoryOutputFiles.outputFiles to OutputFilesSource.RepositorySetting
                is OutputFilesReading.Unknown ->
                    chooseSubstitute(
                        unknownOutputFiles = repositoryOutputFiles,
                        listedIn = SettingsLayer.Repository,
                        nextLayer = OutputFilesReading.NotSet,
                        managedFiles = managedFiles,
                    )

                OutputFilesReading.NotSet -> builtInOutputFiles to OutputFilesSource.BuiltInDefault
            }
    }

private fun chooseSubstitute(
    unknownOutputFiles: OutputFilesReading.Unknown,
    listedIn: SettingsLayer,
    nextLayer: OutputFilesReading,
    managedFiles: List<OutputFilePath>,
): Pair<List<OutputFilePath>, OutputFilesSource.Fallback> {
    val (outputFiles, substitute) =
        when {
            managedFiles.isNotEmpty() -> managedFiles to OutputFilesSubstitute.ManagedFiles
            unknownOutputFiles.validEntries.isNotEmpty() ->
                unknownOutputFiles.validEntries to OutputFilesSubstitute.ValidEntries(listedIn)

            nextLayer is OutputFilesReading.Listed ->
                nextLayer.outputFiles to OutputFilesSubstitute.RepositorySetting

            else -> builtInOutputFiles to OutputFilesSubstitute.BuiltInDefault
        }

    return outputFiles to OutputFilesSource.Fallback(unknownOutputFiles.layerToRepair, substitute)
}
