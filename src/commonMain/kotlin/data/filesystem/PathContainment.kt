package data.filesystem

import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileQueryRepository

/** Has no trailing separator, so [isPathWithin] can compare the results. */
internal fun FileQueryRepository.comparableCanonicalPath(path: String): Result<String, LoadoutError> =
    canonicalPath(path).map { canonicalPath -> if (canonicalPath == "/") "/" else canonicalPath.trimEnd('/') }

internal fun isPathWithin(
    candidate: String,
    parent: String,
): Boolean = candidate == parent || candidate.startsWith(if (parent == "/") parent else "$parent/")
