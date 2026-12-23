package domain.policy

import domain.entity.LoadoutFileLocations
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults

internal const val OUTPUT_FILES_FIELD = "output-files"

/** A directory in a main worktree, and a file in a linked worktree or submodule. */
internal const val GIT_ENTRY = ".git"

/** Leaves out the fragments home, which only each repository's settings know, so callers that have it add it. */
internal fun reservedOutputDirectories(loadoutFileLocations: LoadoutFileLocations): List<String> =
    listOf(
        GIT_ENTRY,
        loadoutFileLocations.hooksDirectory,
        loadoutFileLocations.loadoutsDirectory,
        loadoutFileLocations.backupsDirectory,
    )

/** Only types each entry: the list must already have passed a validating or repairing settings read. */
fun validateOutputFilePaths(outputFiles: List<String>): Result<List<OutputFilePath>, LoadoutError> =
    outputFiles.mapResults { outputFile -> validateOutputFilePath(outputFile, OUTPUT_FILES_FIELD) }

internal fun validateOutputFileList(
    outputFiles: List<String>?,
    reservedDirectories: List<String>,
): Result<List<String>?, LoadoutError> {
    if (outputFiles == null) return Result.Success(null)

    val repair = repairOutputFileList(outputFiles, reservedDirectories)

    return when {
        repair.rejections.isNotEmpty() -> Result.Error(repair.rejections.first().error)
        repair.outputFiles.isEmpty() ->
            Result.Error(LoadoutError.ValidationError(OUTPUT_FILES_FIELD, "List at least one output file"))
        else -> Result.Success(repair.outputFiles.map(OutputFilePath::value))
    }
}

internal data class OutputFilesRepair(
    val outputFiles: List<OutputFilePath>,
    val rejections: List<OutputFileRejection>,
)

internal data class OutputFileRejection(
    val outputFile: String,
    val error: LoadoutError.ValidationError,
)

/**
 * Entries are compared case-insensitively because macOS and Windows treat paths that differ only by case as one file,
 * so removing one of them would delete the other. The first of two colliding entries is kept.
 */
internal fun repairOutputFileList(
    outputFiles: List<String>,
    reservedDirectories: List<String>,
): OutputFilesRepair =
    outputFiles.fold(OutputFilesRepair(outputFiles = emptyList(), rejections = emptyList())) { repair, outputFile ->
        validateOutputFile(outputFile, reservedDirectories).fold(
            onSuccess = { candidate -> repair.including(outputFile, candidate) },
            onError = { error -> repair.rejecting(outputFile, error) },
        )
    }

internal fun validateOutputFile(
    outputFile: String,
    reservedDirectories: List<String>,
): Result<OutputFilePath, LoadoutError.ValidationError> =
    validateOutputFilePath(outputFile, OUTPUT_FILES_FIELD).flatMap { candidate ->
        reservedDirectories
            .firstOrNull { directory -> candidate.isInside(directory) }
            ?.let { directory ->
                Result.Error(
                    LoadoutError.ValidationError(
                        OUTPUT_FILES_FIELD,
                        "'$outputFile' is inside $directory/, where output files are not allowed",
                    )
                )
            }
            ?: Result.Success(candidate)
    }

private fun OutputFilePath.isInside(directory: String): Boolean =
    value.equals(directory, ignoreCase = true) || value.startsWith("$directory/", ignoreCase = true)

private fun OutputFilesRepair.including(
    outputFile: String,
    candidate: OutputFilePath,
): OutputFilesRepair {
    val collision = outputFiles.firstOrNull { accepted -> accepted.isInside(candidate) || candidate.isInside(accepted) }

    return when {
        collision == null -> copy(outputFiles = outputFiles + candidate)
        collision == candidate -> this
        else ->
            rejecting(
                outputFile,
                LoadoutError.ValidationError(OUTPUT_FILES_FIELD, describeCollision(outputFile, candidate, collision)),
            )
    }
}

private fun OutputFilePath.isInside(other: OutputFilePath): Boolean = isInside(other.value)

private fun describeCollision(
    outputFile: String,
    candidate: OutputFilePath,
    accepted: OutputFilePath,
): String =
    if (candidate.value.equals(accepted.value, ignoreCase = true)) {
        "'$outputFile' and '${accepted.value}' differ only by case, so macOS and Windows treat them as one file"
    } else {
        "'$outputFile' and '${accepted.value}' cannot both be output files, because one is a directory in the " +
            "other's path"
    }

private fun OutputFilesRepair.rejecting(
    outputFile: String,
    error: LoadoutError.ValidationError,
): OutputFilesRepair = copy(rejections = rejections + OutputFileRejection(outputFile, error))
