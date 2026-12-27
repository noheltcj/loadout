package cli.commands.read

import cli.commands.extension.SuggestedArgument
import cli.commands.extension.SuggestedCommand
import cli.commands.extension.operand
import domain.reading.LineRange
import domain.reading.lineRangeOrNull

internal const val LINES_OPTION = "--lines"
internal const val LINE_RANGE_FORMAT = "<start>:<end>"

private const val SUGGESTED_LINE_COUNT = 40
private const val SUGGESTED_LEADING_LINES = 5
private val lineRangePattern = Regex("([0-9]+):([0-9]+)")

internal fun LineRange.format(): String = "$start:$end"

internal fun parseLineRange(text: String): LineRange? =
    lineRangePattern.matchEntire(text)?.destructured?.let { (startText, endText) ->
        lineRangeOrNull(parseLineNumber(startText), parseLineNumber(endText))
    }

/** No file reaches the largest `Int`, so a larger number means the same thing. */
private fun parseLineNumber(digits: String): Int = digits.toIntOrNull() ?: Int.MAX_VALUE

internal fun readLinesCommand(
    path: String,
    range: LineRange,
): String = SuggestedCommand("read", operand(path), SuggestedArgument.Option(LINES_OPTION, range.format())).commandLine

/** Expects a file with at least one line. */
internal fun suggestFirstLines(lineCount: Int): LineRange = LineRange(1, SUGGESTED_LINE_COUNT).clampedTo(lineCount)

internal fun suggestLinesAround(
    line: Int,
    lineCount: Int,
): LineRange {
    val start = maxOf(1, line - SUGGESTED_LEADING_LINES)
    return LineRange(start, start + SUGGESTED_LINE_COUNT - 1).clampedTo(lineCount)
}
