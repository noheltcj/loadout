package domain.entity

/** [content] includes the generated header, so it names the loadout. */
data class RenderedOutput(
    val loadoutName: String,
    val content: String,
    val digest: ContentDigest,
)
