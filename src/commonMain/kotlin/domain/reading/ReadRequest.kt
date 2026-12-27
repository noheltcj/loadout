package domain.reading

import domain.entity.packaging.NonEmptyList

sealed interface ReadRequest {
    data object Overview : ReadRequest

    data class Bounded(val bounds: NonEmptyList<ReadBound>) : ReadRequest
}

sealed interface ReadBound {
    data class Section(val title: String) : ReadBound
}

/** 1-based and inclusive. Sections resolve to the same type, so any range a read reports can be requested. */
data class LineRange(
    val start: Int,
    val end: Int,
) : ReadBound {
    init {
        require(isValidLineRange(start, end)) { "Invalid line range $start:$end" }
    }

    /** [start] must be within the document. */
    fun clampedTo(lineCount: Int): LineRange = copy(end = minOf(end, lineCount))
}

fun lineRangeOrNull(
    start: Int,
    end: Int,
): LineRange? = if (isValidLineRange(start, end)) LineRange(start, end) else null

private fun isValidLineRange(
    start: Int,
    end: Int,
): Boolean = start >= 1 && end >= start
