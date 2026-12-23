package data.platform

import domain.entity.PathEntry

/** Null when the path cannot be examined. */
internal expect fun platformPathEntry(path: String): PathEntry?

internal expect fun platformIsSameFile(
    firstPath: String,
    secondPath: String,
): Boolean

internal expect fun platformCanonicalPath(path: String): String?
