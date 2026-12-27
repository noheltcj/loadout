package domain.reading

import domain.entity.error.ReadingError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.entity.packaging.toNonEmptyListOrNull

/** Returns merged ranges in file order. Overlapping and adjacent bounds become one range. */
fun resolveReadBounds(
    lines: List<String>,
    headings: List<MarkdownHeading>,
    bounds: NonEmptyList<ReadBound>,
): Result<NonEmptyList<LineRange>, ReadingError> =
    bounds
        .mapResults { bound ->
            when (bound) {
                is ReadBound.Section -> findSection(headings, bound.title)
                is LineRange -> clampToDocument(bound, lineCount = lines.size)
            }
        }
        .map(::mergeLineRanges)

internal fun findSection(
    headings: List<MarkdownHeading>,
    title: String,
): Result<LineRange, ReadingError> {
    val matchingSections = headings.sectionsTitled(title).toNonEmptyListOrNull()

    return when {
        matchingSections == null ->
            Result.Error(ReadingError.SectionNotFound(title, indexRanges = headings.sectionsTitled(INDEX_TITLE)))
        matchingSections.rest.isEmpty() -> Result.Success(matchingSections.first)
        else -> Result.Error(ReadingError.AmbiguousSection(title, matchingSections))
    }
}

private fun List<MarkdownHeading>.sectionsTitled(title: String): List<LineRange> =
    filter { heading -> heading.title == title }.map(MarkdownHeading::section)

private fun clampToDocument(
    range: LineRange,
    lineCount: Int,
): Result<LineRange, ReadingError> =
    if (range.start > lineCount) {
        Result.Error(ReadingError.LineRangeOutOfBounds(range.start, lineCount))
    } else {
        Result.Success(range.clampedTo(lineCount))
    }

/** Works backwards from the last end, so each range can only touch the first of the ranges already merged. */
private fun mergeLineRanges(ranges: NonEmptyList<LineRange>): NonEmptyList<LineRange> {
    val fromLastEnd = ranges.toList().sortedByDescending(LineRange::end)

    return fromLastEnd.drop(1).fold(NonEmptyList(fromLastEnd.first(), rest = emptyList())) { merged, range ->
        if (range.end + 1 >= merged.first.start) {
            merged.copy(first = merged.first.copy(start = minOf(range.start, merged.first.start)))
        } else {
            NonEmptyList(range, rest = merged.toList())
        }
    }
}
