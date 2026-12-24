package domain.reading

@ConsistentCopyVisibility
data class AuthorizedReadPath internal constructor(
    val typedPath: String,
    val location: String,
)
