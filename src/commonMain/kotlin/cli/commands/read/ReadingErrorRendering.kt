package cli.commands.read

import domain.entity.error.ReadingError
import domain.reading.LineRange

internal fun ReadingError.describeRecovery(): String? =
    when (this) {
        is ReadingError.NoMarkdownHeadings -> suggestChoosingLines(path, lineCount)
        is ReadingError.LineBoundsRequired -> suggestChoosingLines(path, lineCount)
        is ReadingError.SectionBoundRequiresMarkdown -> suggestChoosingLines(path, lineCount)
        is ReadingError.AmbiguousSection -> suggestReadingOneOf(matchingRanges.toList())
        is ReadingError.SectionNotFound ->
            if (indexRanges.size > 1) {
                "Titles must match exactly. The document has ${indexRanges.size} indexes. " +
                    suggestReadingOneOf(indexRanges)
            } else {
                "Titles must match exactly. Read the document without options to see its index or outline."
            }

        is ReadingError.UnclosedCodeFence ->
            "To find where it should close, run:\n" +
                "  ${readLinesCommand(path, suggestLinesAround(openingLine, lineCount))}"

        is ReadingError.InvalidReadPath,
        is ReadingError.NotATextFile,
        is ReadingError.EmptyTextFile,
        is ReadingError.LineRangeOutOfBounds,
        -> null
    }

private fun suggestChoosingLines(
    path: String,
    lineCount: Int,
): String = "Choose lines to read, such as:\n  ${readLinesCommand(path, suggestFirstLines(lineCount))}"

private fun suggestReadingOneOf(ranges: List<LineRange>): String =
    ranges.joinToString(prefix = "Read one by its line range: ", separator = " or ") { range ->
        "$LINES_OPTION ${range.format()}"
    }
