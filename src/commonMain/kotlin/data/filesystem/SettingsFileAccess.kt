package data.filesystem

import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileQueryRepository

/** False when a link or missing permissions keep the file out of reach, because it may still exist. */
internal fun FileQueryRepository.isCertainlyAbsent(path: String): Boolean =
    entryAt(path) == Result.Success(PathEntry.Absent) && !isBeneathUnresolvableLink(path)

/** Writing through such a link would create a file at a place the user did not name. */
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
