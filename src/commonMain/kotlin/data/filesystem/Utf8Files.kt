package data.filesystem

import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileQueryRepository

/** Fails for content that would change if it were decoded and written back. */
internal fun FileQueryRepository.readUtf8File(path: String): Result<String, LoadoutError> =
    readFileBytes(path).flatMap { bytes ->
        val content = bytes.decodeToString()

        if (content.encodeToByteArray().contentEquals(bytes)) {
            Result.Success(content)
        } else {
            Result.Error(LoadoutError.InvalidUtf8(path))
        }
    }
