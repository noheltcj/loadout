package domain.policy

enum class SettingsLayer { Repository, User }

sealed interface OutputFilesReading {
    /** Defers to the next layer. */
    data object NotSet : OutputFilesReading

    data class Listed(val outputFiles: List<OutputFilePath>) : OutputFilesReading

    /** [layerToRepair] can differ from the layer that holds the list. */
    data class Unknown(
        val validEntries: List<OutputFilePath>,
        val layerToRepair: SettingsLayer,
    ) : OutputFilesReading
}

/** [outputFiles] must come from a repaired list. */
internal fun readKnownOutputFiles(outputFiles: List<String>?): OutputFilesReading =
    outputFiles
        ?.let { files -> OutputFilesReading.Listed(files.map(::OutputFilePath)) }
        ?: OutputFilesReading.NotSet

/** [outputFiles] must come from a repaired list. */
internal fun readUnknownOutputFiles(
    outputFiles: List<String>?,
    layerToRepair: SettingsLayer,
): OutputFilesReading =
    OutputFilesReading.Unknown(validEntries = outputFiles.orEmpty().map(::OutputFilePath), layerToRepair)
