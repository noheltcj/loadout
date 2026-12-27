package domain.reading

import domain.entity.error.LoadoutError
import domain.entity.error.ReadingError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.policy.MARKDOWN_EXTENSION
import domain.repository.ReadablePathRepository

data class ReadTextInput(
    val path: String,
    val request: ReadRequest,
)

sealed interface ReadTextResult {
    data class TextExcerpt(val passages: NonEmptyList<TextPassage>) : ReadTextResult

    data class HeadingOutline(val headings: NonEmptyList<MarkdownHeading>) : ReadTextResult
}

class ReadTextUseCase(
    private val readablePathRepository: ReadablePathRepository,
) {
    operator fun invoke(input: ReadTextInput): Result<ReadTextResult, LoadoutError> =
        readablePathRepository
            .authorizeRead(input.path)
            .flatMap(readablePathRepository::readText)
            .flatMap { content ->
                val document = TextDocument(input.path, splitTextLines(content))
                val request = input.request

                when {
                    document.lines.isEmpty() -> Result.Error(ReadingError.EmptyTextFile(document.path))
                    request is ReadRequest.Bounded -> document.readBounds(request.bounds)
                    else -> document.readOverview()
                }
            }
}

private data class TextDocument(
    val path: String,
    val lines: List<String>,
) {
    val isMarkdown: Boolean = path.endsWith(MARKDOWN_EXTENSION, ignoreCase = true)
}

private fun TextDocument.readOverview(): Result<ReadTextResult, ReadingError> =
    if (isMarkdown) {
        parseHeadings().flatMap(::selectMarkdownOverview).flatMap { overview ->
            when (overview) {
                is MarkdownOverview.AuthoredIndex -> Result.Success(
                    excerptOf(NonEmptyList(overview.section, rest = emptyList()))
                )
                is MarkdownOverview.Outline -> Result.Success(ReadTextResult.HeadingOutline(overview.headings))
                MarkdownOverview.NoHeadings -> Result.Error(ReadingError.NoMarkdownHeadings(path, lines.size))
            }
        }
    } else {
        Result.Error(ReadingError.LineBoundsRequired(path, lines.size))
    }

private fun TextDocument.readBounds(bounds: NonEmptyList<ReadBound>): Result<ReadTextResult, ReadingError> =
    parseHeadingsFor(bounds)
        .flatMap { headings -> resolveReadBounds(lines, headings, bounds) }
        .map(::excerptOf)

/** Lines can be read from a document whose headings cannot be parsed, so that it can be repaired. */
private fun TextDocument.parseHeadingsFor(
    bounds: NonEmptyList<ReadBound>,
): Result<List<MarkdownHeading>, ReadingError> =
    when {
        bounds.toList().none { bound -> bound is ReadBound.Section } -> Result.Success(emptyList())
        isMarkdown ->
            parseHeadings().flatMap { headings ->
                if (headings.isEmpty()) {
                    Result.Error(ReadingError.NoMarkdownHeadings(path, lines.size))
                } else {
                    Result.Success(headings)
                }
            }

        else -> Result.Error(ReadingError.SectionBoundRequiresMarkdown(path, lines.size))
    }

private fun TextDocument.parseHeadings(): Result<List<MarkdownHeading>, ReadingError> =
    parseMarkdownHeadings(lines).mapError { fence ->
        ReadingError.UnclosedCodeFence(path, fence.openingLine, lines.size)
    }

private fun TextDocument.excerptOf(ranges: NonEmptyList<LineRange>): ReadTextResult.TextExcerpt =
    ReadTextResult.TextExcerpt(ranges.map { range -> TextPassage.select(lines, range) })
