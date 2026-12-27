package domain.entity

import domain.guidance.GuidanceInjection

/** [content] is the complete text of an output file, and [digest] covers all of it. */
data class RenderedOutput(
    val loadoutName: String,
    val fragmentCount: Int,
    val content: String,
    val digest: ContentDigest,
    /** Decided whether [content] has the guidance. */
    val guidanceInjection: GuidanceInjection,
)
