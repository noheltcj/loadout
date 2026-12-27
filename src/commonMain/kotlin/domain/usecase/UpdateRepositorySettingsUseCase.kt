package domain.usecase

import domain.entity.LoadoutFileLocations
import domain.entity.RepositorySettings
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OUTPUT_FILES_FIELD
import domain.policy.RepositorySettingsRepair
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.repairRepositorySettings
import domain.policy.validateFragmentSourceHost
import domain.policy.validateOutputFilePaths
import domain.policy.validateRepositorySettings
import domain.repository.RepositorySettingsRepository
import domain.settings.RepositorySettingsReading
import domain.settings.readableSettings

sealed interface RepositorySettingsUpdateInput {
    data class DefaultLoadout(val name: String?) : RepositorySettingsUpdateInput

    data class FragmentsHome(val path: String) : RepositorySettingsUpdateInput

    data class TrustFragmentSourceHost(val host: String) : RepositorySettingsUpdateInput

    data class UntrustFragmentSourceHost(val host: String) : RepositorySettingsUpdateInput

    data class MaximumFragmentCopyBytes(val bytes: Int) : RepositorySettingsUpdateInput

    data class OutputFiles(val outputFiles: List<String>) : RepositorySettingsUpdateInput

    data object UnsetOutputFiles : RepositorySettingsUpdateInput

    data class InjectGuidance(val isEnabled: Boolean) : RepositorySettingsUpdateInput

    data class IndexedDocs(val isEnabled: Boolean) : RepositorySettingsUpdateInput
}

class UpdateRepositorySettingsUseCase(
    private val repositorySettingsRepository: RepositorySettingsRepository,
    private val getLoadout: GetLoadoutUseCase,
    private val findLinkedFragmentSources: FindLinkedFragmentSourcesUseCase,
    private val loadoutFileLocations: LoadoutFileLocations,
) {
    operator fun invoke(
        savedSettings: RepositorySettingsReading,
        input: RepositorySettingsUpdateInput,
    ): Result<RepositorySettingsReading.Readable, LoadoutError> =
        recheckForUpdate(savedSettings, input).flatMap { reading ->
            applyUpdate(reading.readableSettings ?: RepositorySettings(), input).map { updatedSettings ->
                RepositorySettingsReading.Readable(
                    RepositorySettingsRepair(
                        configuredSettings = updatedSettings,
                        settings = updatedSettings,
                        warnings =
                        reading.warnings
                            .filterNot(input::replacesValueOf)
                            .map(RepositorySettingsRepairWarning::afterSave),
                    )
                )
            }
        }

    /** Recheck paths against the new directory. The fallback directory may have excluded valid output files. */
    private fun recheckForUpdate(
        savedSettings: RepositorySettingsReading,
        input: RepositorySettingsUpdateInput,
    ): Result<RepositorySettingsReading, LoadoutError> =
        if (
            input is RepositorySettingsUpdateInput.FragmentsHome &&
            savedSettings is RepositorySettingsReading.Readable
        ) {
            val (configuredSettings, repairedSettings) = savedSettings.repair

            validateRepositorySettings(repairedSettings.copy(fragmentsHome = input.path), loadoutFileLocations).map {
                RepositorySettingsReading.Readable(
                    repairRepositorySettings(configuredSettings.copy(fragmentsHome = input.path), loadoutFileLocations)
                )
            }
        } else {
            Result.Success(savedSettings)
        }

    private fun applyUpdate(
        currentSettings: RepositorySettings,
        input: RepositorySettingsUpdateInput,
    ): Result<RepositorySettings, LoadoutError> =
        when (input) {
            is RepositorySettingsUpdateInput.DefaultLoadout -> updateDefaultLoadout(currentSettings, input.name)
            is RepositorySettingsUpdateInput.FragmentsHome -> save(currentSettings.copy(fragmentsHome = input.path))
            is RepositorySettingsUpdateInput.TrustFragmentSourceHost ->
                trustFragmentSourceHost(currentSettings, input.host)
            is RepositorySettingsUpdateInput.UntrustFragmentSourceHost ->
                untrustFragmentSourceHost(currentSettings, input.host)
            is RepositorySettingsUpdateInput.MaximumFragmentCopyBytes ->
                updateMaximumFragmentCopyBytes(currentSettings, input.bytes)
            is RepositorySettingsUpdateInput.OutputFiles ->
                updateOutputFiles(currentSettings, input.outputFiles)
            RepositorySettingsUpdateInput.UnsetOutputFiles -> save(currentSettings.copy(outputFiles = null))
            is RepositorySettingsUpdateInput.InjectGuidance ->
                save(currentSettings.copy(injectGuidance = input.isEnabled))
            is RepositorySettingsUpdateInput.IndexedDocs ->
                save(currentSettings.copy(indexedDocs = input.isEnabled))
        }

    private fun updateDefaultLoadout(
        currentSettings: RepositorySettings,
        defaultLoadoutName: String?,
    ): Result<RepositorySettings, LoadoutError> =
        if (defaultLoadoutName == null) {
            save(currentSettings.copy(defaultLoadoutName = null))
        } else {
            getLoadout(defaultLoadoutName).flatMap { loadout ->
                save(currentSettings.copy(defaultLoadoutName = loadout.name))
            }
        }

    private fun trustFragmentSourceHost(
        currentSettings: RepositorySettings,
        host: String,
    ): Result<RepositorySettings, LoadoutError> =
        save(
            currentSettings.copy(
                trustedFragmentSourceHosts = currentSettings.trustedFragmentSourceHosts + host,
            )
        )

    private fun untrustFragmentSourceHost(
        currentSettings: RepositorySettings,
        host: String,
    ): Result<RepositorySettings, LoadoutError> =
        validateFragmentSourceHost(host).flatMap { validHost ->
            save(
                currentSettings.copy(
                    trustedFragmentSourceHosts =
                    currentSettings.trustedFragmentSourceHosts.filterNot {
                        it.equals(validHost, ignoreCase = true)
                    }
                )
            )
        }

    private fun updateMaximumFragmentCopyBytes(
        currentSettings: RepositorySettings,
        bytes: Int,
    ): Result<RepositorySettings, LoadoutError> = save(currentSettings.copy(maximumFragmentCopyBytes = bytes))

    private fun updateOutputFiles(
        currentSettings: RepositorySettings,
        outputFiles: List<String>,
    ): Result<RepositorySettings, LoadoutError> =
        validateRepositorySettings(currentSettings.copy(outputFiles = outputFiles), loadoutFileLocations)
            .flatMap { validSettings ->
                rejectLinkedFragments(validSettings.outputFiles.orEmpty()).flatMap { save(validSettings) }
            }

    private fun rejectLinkedFragments(outputFiles: List<String>): Result<Unit, LoadoutError> =
        validateOutputFilePaths(outputFiles).flatMap(findLinkedFragmentSources::invoke).flatMap { fragmentSources ->
            fragmentSources.entries.firstOrNull()
                ?.let { (outputFile, source) ->
                    Result.Error(
                        LoadoutError.ValidationError(
                            OUTPUT_FILES_FIELD,
                            "'${outputFile.value}' is a fragment of loadout '${source.loadoutName}'",
                        )
                    )
                }
                ?: Result.Success(Unit)
        }

    private fun save(settings: RepositorySettings): Result<RepositorySettings, LoadoutError> =
        validateRepositorySettings(settings, loadoutFileLocations).flatMap { validSettings ->
            repositorySettingsRepository.saveRepositorySettings(validSettings).map { validSettings }
        }
}

private fun RepositorySettingsUpdateInput.replacesValueOf(warning: RepositorySettingsRepairWarning): Boolean =
    when (this) {
        is RepositorySettingsUpdateInput.MaximumFragmentCopyBytes ->
            warning is RepositorySettingsRepairWarning.InvalidCopyLimitIgnored

        is RepositorySettingsUpdateInput.OutputFiles,
        RepositorySettingsUpdateInput.UnsetOutputFiles,
        ->
            warning is RepositorySettingsRepairWarning.InvalidOutputFileIgnored ||
                warning is RepositorySettingsRepairWarning.EmptyOutputFileListIgnored

        is RepositorySettingsUpdateInput.DefaultLoadout,
        is RepositorySettingsUpdateInput.FragmentsHome,
        is RepositorySettingsUpdateInput.TrustFragmentSourceHost,
        is RepositorySettingsUpdateInput.UntrustFragmentSourceHost,
        is RepositorySettingsUpdateInput.InjectGuidance,
        is RepositorySettingsUpdateInput.IndexedDocs,
        -> false
    }

private fun RepositorySettingsRepairWarning.afterSave(): RepositorySettingsRepairWarning.OfReadableSettings =
    when (this) {
        is RepositorySettingsRepairWarning.UnreadableSettingsIgnored ->
            RepositorySettingsRepairWarning.UnreadableSettingsReplaced(error)

        is RepositorySettingsRepairWarning.InvalidFragmentsHomeIgnored ->
            RepositorySettingsRepairWarning.InvalidFragmentsHomeReplaced(invalidFragmentsHome)

        is RepositorySettingsRepairWarning.InvalidTrustedHostIgnored ->
            RepositorySettingsRepairWarning.InvalidTrustedHostRemoved(invalidHost)

        is RepositorySettingsRepairWarning.InvalidCopyLimitIgnored ->
            RepositorySettingsRepairWarning.InvalidCopyLimitReplaced(invalidMaximumBytes)

        RepositorySettingsRepairWarning.EmptyOutputFileListIgnored ->
            RepositorySettingsRepairWarning.EmptyOutputFileListRemoved

        is RepositorySettingsRepairWarning.InvalidOutputFileIgnored ->
            RepositorySettingsRepairWarning.InvalidOutputFileRemoved(invalidOutputFile, error)

        is RepositorySettingsRepairWarning.UnreadableSettingsReplaced -> this
        is RepositorySettingsRepairWarning.InvalidFragmentsHomeReplaced -> this
        is RepositorySettingsRepairWarning.InvalidTrustedHostRemoved -> this
        is RepositorySettingsRepairWarning.InvalidCopyLimitReplaced -> this
        is RepositorySettingsRepairWarning.EmptyOutputFileListRemoved -> this
        is RepositorySettingsRepairWarning.InvalidOutputFileRemoved -> this
    }
