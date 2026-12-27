package domain.policy

/**
 * A leading `/` or drive letter is kept and `..` never climbs above it. A relative path keeps the leading `..` segments
 * it cannot resolve.
 */
fun normalizePathLexically(path: String): String {
    val normalized = normalizePathSeparators(path)
    val isAbsolute = isAbsolutePath(normalized)
    val drive = if (isAbsolute && !normalized.startsWith('/')) normalized.take(2) else ""
    val root = if (isAbsolute) "$drive/" else ""
    val segments = resolveDotSegments(normalized.removePrefix(drive), isAbsolute)

    return (root + segments.joinToString("/")).ifEmpty { "." }
}

/** Splits on `/` only. A POSIX file name can contain a backslash. */
internal fun resolveDotSegments(
    path: String,
    isAbsolute: Boolean,
): List<String> =
    path.split('/').fold(emptyList()) { resolved, segment ->
        when {
            segment.isEmpty() || segment == "." -> resolved
            segment != ".." -> resolved + segment
            resolved.isNotEmpty() && resolved.last() != ".." -> resolved.dropLast(1)
            isAbsolute -> resolved
            else -> resolved + segment
        }
    }
