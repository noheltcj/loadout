package data.platform

import domain.entity.PathEntry

/** Null when the path cannot be examined. */
internal expect fun platformPathEntry(path: String): PathEntry?

internal expect fun platformIsSameFile(
    firstPath: String,
    secondPath: String,
): Boolean

/** Null when the path cannot be resolved. Uses `/` separators. */
internal expect fun platformCanonicalPath(path: String): String?

/** Resolves `.` and `..` without following links. Null for a relative path. Uses `/` separators. */
internal expect fun platformAbsolutePathOrNull(path: String): String?

/** Only Windows separates directories with a backslash. Elsewhere it is part of a name. */
internal expect fun platformForwardSlashPath(path: String): String
