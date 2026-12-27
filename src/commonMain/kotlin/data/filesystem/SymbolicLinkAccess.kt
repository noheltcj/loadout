package data.filesystem

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileQueryRepository

/** A broken link or a permissions error can hide an existing file. */
internal fun FileQueryRepository.isCertainlyAbsent(path: String): Boolean =
    entryAt(path) == Result.Success(PathEntry.Absent) && !isBeneathUnresolvableLink(path)

/** A dangling link looks like a missing file, and writing through it could create one at an unexpected path. */
internal fun FileQueryRepository.rejectUnresolvableLink(path: String): Result<Unit, LoadoutError> =
    if (isUnresolvableLink(path)) {
        Result.Error(LoadoutError.UnresolvableSymbolicLink(path))
    } else {
        Result.Success(Unit)
    }

private tailrec fun FileQueryRepository.isBeneathUnresolvableLink(path: String): Boolean {
    val directory = path.substringBeforeLast('/', missingDelimiterValue = "")

    return when {
        directory.isEmpty() -> false
        entryAt(directory) == Result.Success(PathEntry.Absent) -> isBeneathUnresolvableLink(directory)
        else -> isUnresolvableLink(directory)
    }
}

private fun FileQueryRepository.isUnresolvableLink(path: String): Boolean =
    entryAt(path) == Result.Success(PathEntry.SymbolicLink) && !fileExists(path)
