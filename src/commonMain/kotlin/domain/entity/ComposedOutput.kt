package domain.entity

/** [content] holds the fragments alone. [RenderedOutput] holds the complete file. */
data class ComposedOutput(
    val loadoutName: String,
    val content: String,
    val fragmentCount: Int,
)
