package data.platform

private const val VERBATIM_PREFIX = """\\?\"""
private const val VERBATIM_NETWORK_PREFIX = """\\?\UNC\"""

/**
 * Restates the path that Windows returns for an open file in the usual form with `/` separators. The C runtime rejects
 * the `?` in a verbatim prefix as a wildcard.
 */
internal fun plainWindowsPath(verbatimPath: String): String {
    val path =
        if (verbatimPath.startsWith(VERBATIM_NETWORK_PREFIX)) {
            """\\""" + verbatimPath.removePrefix(VERBATIM_NETWORK_PREFIX)
        } else {
            verbatimPath.removePrefix(VERBATIM_PREFIX)
        }

    return path.replace('\\', '/')
}
