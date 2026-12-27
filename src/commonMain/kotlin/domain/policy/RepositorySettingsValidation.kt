package domain.policy

import domain.entity.LoadoutFileLocations
import domain.entity.RepositorySettings
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

/**
 * Validate the fragments directory first. Changing it could put an existing output file inside it.
 */
fun validateRepositorySettings(
    settings: RepositorySettings,
    loadoutFileLocations: LoadoutFileLocations,
): Result<RepositorySettings, LoadoutError> =
    validateFragmentsHome(settings.fragmentsHome).flatMap { validFragmentsHome ->
        validateFragmentSourceHosts(settings.trustedFragmentSourceHosts).flatMap { validHosts ->
            validateMaximumFragmentCopyBytes(settings.maximumFragmentCopyBytes).flatMap { validMaximumBytes ->
                validateOutputFileList(
                    outputFiles = settings.outputFiles,
                    reservedDirectories = reservedOutputDirectories(loadoutFileLocations) + validFragmentsHome.value,
                ).map { validOutputFiles ->
                    settings.copy(
                        fragmentsHome = validFragmentsHome.value,
                        trustedFragmentSourceHosts = validHosts,
                        maximumFragmentCopyBytes = validMaximumBytes,
                        outputFiles = validOutputFiles,
                    )
                }
            }
        }
    }

data class RepositorySettingsRepair(
    /** The values as saved, which may be invalid. */
    val configuredSettings: RepositorySettings,
    val settings: RepositorySettings,
    val warnings: List<RepositorySettingsRepairWarning.OfReadableSettings>,
) {
    val fragmentsHome: FragmentsHomeReading
        get() =
            if (warnings.any { it is RepositorySettingsRepairWarning.InvalidFragmentsHomeIgnored }) {
                FragmentsHomeReading.Unknown
            } else {
                FragmentsHomeReading.Known(settings.fragmentsHome)
            }

    val outputFiles: OutputFilesReading
        get() {
            val listIsUnknown =
                warnings.any { warning ->
                    warning is RepositorySettingsRepairWarning.InvalidOutputFileIgnored ||
                        warning is RepositorySettingsRepairWarning.EmptyOutputFileListIgnored
                }

            return if (listIsUnknown) {
                readUnknownOutputFiles(settings.outputFiles, layerToRepair = SettingsLayer.Repository)
            } else {
                readKnownOutputFiles(settings.outputFiles)
            }
        }
}

sealed interface FragmentsHomeReading {
    data class Known(val path: String) : FragmentsHomeReading

    /** The fallback directory may differ from the one the user configured. */
    data object Unknown : FragmentsHomeReading
}

val FragmentsHomeReading.pathOrDefault: String
    get() =
        when (this) {
            is FragmentsHomeReading.Known -> path
            FragmentsHomeReading.Unknown -> RepositorySettings.DEFAULT_FRAGMENTS_HOME
        }

/** Generated files name the fragments home. No other invalid value changes their text. */
val RepositorySettingsRepairWarning.affectsGeneratedText: Boolean
    get() =
        this is RepositorySettingsRepairWarning.UnreadableSettingsIgnored ||
            this is RepositorySettingsRepairWarning.InvalidFragmentsHomeIgnored

sealed interface RepositorySettingsRepairWarning {
    sealed interface OfReadableSettings : RepositorySettingsRepairWarning

    data class UnreadableSettingsIgnored(
        val error: LoadoutError.RepairableRepositorySettingsError,
    ) : RepositorySettingsRepairWarning

    data class UnreadableSettingsReplaced(
        val error: LoadoutError.RepairableRepositorySettingsError,
    ) : OfReadableSettings

    data class InvalidFragmentsHomeIgnored(val invalidFragmentsHome: String) : OfReadableSettings

    data class InvalidFragmentsHomeReplaced(val invalidFragmentsHome: String) : OfReadableSettings

    data class InvalidTrustedHostIgnored(val invalidHost: String) : OfReadableSettings

    data class InvalidTrustedHostRemoved(val invalidHost: String) : OfReadableSettings

    data class InvalidCopyLimitIgnored(val invalidMaximumBytes: Int) : OfReadableSettings

    data class InvalidCopyLimitReplaced(val invalidMaximumBytes: Int) : OfReadableSettings

    data object EmptyOutputFileListIgnored : OfReadableSettings

    data object EmptyOutputFileListRemoved : OfReadableSettings

    data class InvalidOutputFileIgnored(
        val invalidOutputFile: String,
        val error: LoadoutError.ValidationError,
    ) : OfReadableSettings

    data class InvalidOutputFileRemoved(
        val invalidOutputFile: String,
        val error: LoadoutError.ValidationError,
    ) : OfReadableSettings
}

fun repairRepositorySettings(
    settings: RepositorySettings,
    loadoutFileLocations: LoadoutFileLocations,
): RepositorySettingsRepair {
    val warnings = mutableListOf<RepositorySettingsRepairWarning.OfReadableSettings>()
    val fragmentsHome =
        validateFragmentsHome(settings.fragmentsHome).fold(
            onSuccess = { it.value },
            onError = {
                warnings += RepositorySettingsRepairWarning.InvalidFragmentsHomeIgnored(settings.fragmentsHome)
                RepositorySettings.DEFAULT_FRAGMENTS_HOME
            },
        )
    val trustedHosts =
        settings.trustedFragmentSourceHosts.mapNotNull { host ->
            validateFragmentSourceHost(host).fold(
                onSuccess = { it },
                onError = {
                    warnings += RepositorySettingsRepairWarning.InvalidTrustedHostIgnored(host)
                    null
                },
            )
        }.distinct().sorted()
    val maximumBytes =
        validateMaximumFragmentCopyBytes(settings.maximumFragmentCopyBytes).fold(
            onSuccess = { it },
            onError = {
                warnings += RepositorySettingsRepairWarning.InvalidCopyLimitIgnored(settings.maximumFragmentCopyBytes)
                RepositorySettings.DEFAULT_MAXIMUM_FRAGMENT_COPY_BYTES
            },
        )
    val outputFiles =
        settings.outputFiles?.let { configuredOutputFiles ->
            val repair =
                repairOutputFileList(
                    configuredOutputFiles,
                    reservedOutputDirectories(loadoutFileLocations) + fragmentsHome
                )
            if (configuredOutputFiles.isEmpty()) {
                warnings += RepositorySettingsRepairWarning.EmptyOutputFileListIgnored
            }
            repair.rejections.forEach { rejection ->
                warnings += RepositorySettingsRepairWarning.InvalidOutputFileIgnored(
                    rejection.outputFile,
                    rejection.error
                )
            }
            repair.outputFiles.map(OutputFilePath::value).ifEmpty { null }
        }

    return RepositorySettingsRepair(
        configuredSettings = settings,
        settings =
        settings.copy(
            fragmentsHome = fragmentsHome,
            trustedFragmentSourceHosts = trustedHosts,
            maximumFragmentCopyBytes = maximumBytes,
            outputFiles = outputFiles,
        ),
        warnings = warnings,
    )
}

fun validateFragmentsHome(path: String): Result<RepositoryDirectoryPath, LoadoutError> =
    validateRepositoryDirectory(path, field = "fragments-home")

fun validateFragmentSourceHost(host: String): Result<String, LoadoutError> {
    val normalized = host.trim().lowercase()
    val isIpLiteral = normalized.matches(Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$"))
    val isSafe =
        !isIpLiteral &&
            normalized.matches(
                Regex(
                    "^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+" +
                        "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$"
                )
            )

    return if (isSafe) {
        Result.Success(normalized)
    } else {
        Result.Error(
            LoadoutError.ValidationError(
                field = "fragment-source-host",
                validationMessage = "Host must be an exact DNS hostname without a scheme, port, wildcard, or path"
            )
        )
    }
}

fun validateMaximumFragmentCopyBytes(bytes: Int): Result<Int, LoadoutError> =
    if (bytes in 1..RepositorySettings.DEFAULT_MAXIMUM_FRAGMENT_COPY_BYTES) {
        Result.Success(bytes)
    } else {
        Result.Error(
            LoadoutError.ValidationError(
                field = "maximum-fragment-bytes",
                validationMessage =
                "Value must be between 1 and ${RepositorySettings.DEFAULT_MAXIMUM_FRAGMENT_COPY_BYTES}"
            )
        )
    }

private fun validateFragmentSourceHosts(hosts: List<String>): Result<List<String>, LoadoutError> {
    val normalizedHosts = mutableListOf<String>()
    for (host in hosts) {
        when (val result = validateFragmentSourceHost(host)) {
            is Result.Success -> normalizedHosts += result.value
            is Result.Error -> return result
        }
    }
    return Result.Success(normalizedHosts.distinct().sorted())
}
