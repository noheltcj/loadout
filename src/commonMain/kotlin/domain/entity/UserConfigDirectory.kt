package domain.entity

sealed interface UserConfigDirectory {
    /** [pathInHome] is the path relative to the user's home directory, or null for paths outside it. */
    data class Determined(
        val path: String,
        val pathInHome: String?,
    ) : UserConfigDirectory

    /** No entry in [environmentVariables] points to an absolute directory. */
    data class Undeterminable(
        val environmentVariables: List<String>,
    ) : UserConfigDirectory
}
