package domain.reading

import domain.entity.error.ReadingError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.entity.packaging.toNonEmptyListOrNull

const val INDEX_TITLE = "Index"

sealed interface MarkdownOverview {
    data class AuthoredIndex(val section: LineRange) : MarkdownOverview

    data class Outline(val headings: NonEmptyList<MarkdownHeading>) : MarkdownOverview

    data object NoHeadings : MarkdownOverview
}

fun selectMarkdownOverview(headings: List<MarkdownHeading>): Result<MarkdownOverview, ReadingError> =
    if (headings.any { heading -> heading.title == INDEX_TITLE }) {
        findSection(headings, INDEX_TITLE).map(MarkdownOverview::AuthoredIndex)
    } else {
        Result.Success(
            headings.toNonEmptyListOrNull()?.let(MarkdownOverview::Outline) ?: MarkdownOverview.NoHeadings
        )
    }
