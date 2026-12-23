package data.repository

import data.serialization.JsonSerializer
import domain.entity.ContentDigest
import domain.entity.LoadoutFileLocations
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.policy.reservedOutputDirectories
import domain.policy.validateOutputFile
import domain.repository.FileMutationRepository
import domain.repository.FileQueryRepository
import domain.repository.LocalLoadoutStateRepository
import kotlinx.serialization.Serializable

/** Neither property has a default, so a file with another shape is unreadable instead of empty. */
@Serializable
private data class LocalLoadoutStateRecord(
    val activeLoadoutName: String?,
    val managedOutputs: Map<String, String>,
)

class FileBasedLocalLoadoutStateRepository(
    private val fileQueryRepository: FileQueryRepository,
    private val fileMutationRepository: FileMutationRepository,
    private val serializer: JsonSerializer,
    private val loadoutFileLocations: LoadoutFileLocations,
) : LocalLoadoutStateRepository {
    private val localStateFile = loadoutFileLocations.localStateFile

    override fun loadLocalState(): LocalLoadoutStateReading =
        if (fileQueryRepository.entryAt(localStateFile) == Result.Success(PathEntry.Absent)) {
            LocalLoadoutStateReading.Readable(LocalLoadoutState(activeLoadoutName = null, managedOutputs = emptyMap()))
        } else {
            readState().fold(
                onSuccess = { state -> LocalLoadoutStateReading.Readable(state) },
                onError = { cause ->
                    LocalLoadoutStateReading.Unreadable(LoadoutError.UnreadableLocalState(localStateFile, cause))
                },
            )
        }

    override fun saveLocalState(localState: LocalLoadoutState): Result<Unit, LoadoutError> =
        serializer
            .serialize(localState.toRecord(), LocalLoadoutStateRecord.serializer())
            .mapError { LoadoutError.ConfigurationError("Failed to serialize local state: ${it.message}", it) }
            .flatMap { json ->
                fileMutationRepository
                    .replaceFile(localStateFile, json)
                    .mapError {
                        LoadoutError.ConfigurationError(
                            "Failed to write local state file: ${it.message}",
                            it.cause,
                        )
                    }
            }

    private fun readState(): Result<LocalLoadoutState, Throwable?> =
        fileQueryRepository
            .readFile(localStateFile)
            .mapError(LoadoutError::cause)
            .flatMap { content -> serializer.deserialize(content, LocalLoadoutStateRecord.serializer()) }
            .flatMap(::toState)

    /** Settings changes must not strand a managed file, so the configured fragments home is not checked. */
    private fun toState(record: LocalLoadoutStateRecord): Result<LocalLoadoutState, Throwable?> =
        record.managedOutputs.entries
            .mapResults { (path, digest) ->
                validateOutputFile(path, reservedOutputDirectories(loadoutFileLocations))
                    .map { validPath -> validPath to ContentDigest(digest) }
            }
            .map { managedOutputs -> LocalLoadoutState(record.activeLoadoutName, managedOutputs.toMap()) }
            .mapError { error -> IllegalArgumentException(error.validationMessage) }
}

private fun LocalLoadoutState.toRecord(): LocalLoadoutStateRecord =
    LocalLoadoutStateRecord(
        activeLoadoutName = activeLoadoutName,
        managedOutputs = managedOutputs.entries.associate { (path, digest) -> path.value to digest.value },
    )
