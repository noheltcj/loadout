package domain.reading

import domain.entity.packaging.Result

private const val MAXIMUM_HEADING_LEVEL = 6
private const val MAXIMUM_INDENTATION = 3
private const val MINIMUM_FENCE_WIDTH = 3
private const val BACKTICK = '`'
private const val TILDE = '~'
private val INLINE_WHITESPACE = charArrayOf(' ', '\t')

/** [section] runs from the heading through its subsections. */
data class MarkdownHeading(
    val title: String,
    val level: Int,
    val section: LineRange,
)

data class UnclosedFence(val openingLine: Int)

fun parseMarkdownHeadings(lines: List<String>): Result<List<MarkdownHeading>, UnclosedFence> {
    val headingLines = mutableListOf<HeadingLine>()
    var openFence: OpenFence? = null

    lines.forEachIndexed { index, line ->
        val lineNumber = index + 1
        val currentFence = openFence
        if (currentFence == null) {
            openFence = parseOpeningFence(line)?.let { fence -> OpenFence(fence, lineNumber) }
            parseHeadingLine(line, lineNumber)?.let(headingLines::add)
        } else if (currentFence.fence.isClosedBy(line)) {
            openFence = null
        }
    }

    return openFence
        ?.let { unclosedFence -> Result.Error(UnclosedFence(unclosedFence.lineNumber)) }
        ?: Result.Success(headingLines.withSections(lineCount = lines.size))
}

private data class HeadingLine(
    val title: String,
    val level: Int,
    val lineNumber: Int,
)

private data class Fence(
    val marker: Char,
    val width: Int,
)

private data class OpenFence(
    val fence: Fence,
    val lineNumber: Int,
)

/** Works backwards in one pass, tracking the line that would end a section of each level. */
private fun List<HeadingLine>.withSections(lineCount: Int): List<MarkdownHeading> {
    val boundaryByLevel = IntArray(MAXIMUM_HEADING_LEVEL + 1) { lineCount + 1 }

    return asReversed()
        .map { heading ->
            val section = LineRange(heading.lineNumber, boundaryByLevel[heading.level] - 1)
            boundaryByLevel.fill(heading.lineNumber, fromIndex = heading.level)

            MarkdownHeading(heading.title, heading.level, section)
        }
        .asReversed()
}

private fun parseHeadingLine(
    line: String,
    lineNumber: Int,
): HeadingLine? {
    val text = line.withoutIndentationOrNull().orEmpty()
    val level = text.widthOfLeading('#')
    val afterMarker = text.drop(level)
    val isHeading =
        level in 1..MAXIMUM_HEADING_LEVEL && (afterMarker.isEmpty() || afterMarker.first() in INLINE_WHITESPACE)

    return if (isHeading) {
        HeadingLine(
            title = afterMarker.trim(*INLINE_WHITESPACE).withoutClosingHashes(),
            level = level,
            lineNumber = lineNumber,
        )
    } else {
        null
    }
}

/** Hashes attached to a word, as in `C#`, belong to the title. */
private fun String.withoutClosingHashes(): String {
    val beforeHashes = trimEnd('#')
    val hashesAreSeparate = beforeHashes.isEmpty() || beforeHashes.last() in INLINE_WHITESPACE

    return if (hashesAreSeparate) beforeHashes.trimEnd(*INLINE_WHITESPACE) else this
}

private fun parseOpeningFence(line: String): Fence? =
    parseFenceMarker(line)?.let { (fence, trailingText) ->
        fence.takeUnless { fence.marker == BACKTICK && BACKTICK in trailingText }
    }

private fun Fence.isClosedBy(line: String): Boolean =
    parseFenceMarker(line)?.let { (candidate, trailingText) ->
        candidate.marker == marker &&
            candidate.width >= width &&
            trailingText.trim(*INLINE_WHITESPACE).isEmpty()
    } ?: false

private fun parseFenceMarker(line: String): Pair<Fence, String>? {
    val text = line.withoutIndentationOrNull().orEmpty()
    val marker = text.firstOrNull()?.takeIf { character -> character == BACKTICK || character == TILDE }
    val width = if (marker == null) 0 else text.widthOfLeading(marker)

    return if (marker != null && width >= MINIMUM_FENCE_WIDTH) Fence(marker, width) to text.drop(width) else null
}

/** Deeper indentation makes a line body text, so it can neither be a heading nor a fence. */
private fun String.withoutIndentationOrNull(): String? =
    widthOfLeading(' ').let { indentation -> if (indentation <= MAXIMUM_INDENTATION) drop(indentation) else null }

private fun String.widthOfLeading(character: Char): Int = takeWhile { it == character }.length
