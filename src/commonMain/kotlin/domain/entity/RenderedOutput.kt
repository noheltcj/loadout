package domain.entity

/** The header in [content] includes the loadout name. */
data class RenderedOutput(
    val loadoutName: String,
    val content: String,
    val digest: ContentDigest,
)
