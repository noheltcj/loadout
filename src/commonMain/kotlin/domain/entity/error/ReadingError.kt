package domain.entity.error

import domain.entity.packaging.NonEmptyList
import domain.reading.LineRange

sealed interface ReadingError : LoadoutError {
    data class InvalidReadPath(
        val path: String,
        val reason: String,
    ) : ReadingError {
        override val message: String = "Cannot read $path: $reason"
    }

    data class NotATextFile(val path: String) : ReadingError {
        override val message: String =
            "$path is not a text file. Loadout reads only UTF-8 text without NUL bytes"
    }

    data class EmptyTextFile(val path: String) : ReadingError {
        override val message: String = "$path is empty"
    }

    data class LineRangeOutOfBounds(
        val start: Int,
        val lineCount: Int,
    ) : ReadingError {
        override val message: String = "Line range starts at line $start, but the file ends at line $lineCount"
    }

    data class LineBoundsRequired(
        val path: String,
        val lineCount: Int,
    ) : ReadingError {
        override val message: String = "Outlines and sections need a Markdown (.md) file, and $path is not one"
    }

    data class SectionBoundRequiresMarkdown(
        val path: String,
        val lineCount: Int,
    ) : ReadingError {
        override val message: String = "Sections can only be read from a Markdown (.md) file, and $path is not one"
    }

    data class NoMarkdownHeadings(
        val path: String,
        val lineCount: Int,
    ) : ReadingError {
        override val message: String = "$path has no headings"
    }

    data class UnclosedCodeFence(
        val path: String,
        val openingLine: Int,
        val lineCount: Int,
    ) : ReadingError {
        override val message: String =
            "The code fence opened on line $openingLine of $path is never closed, so its sections are unclear"
    }

    /** More than one of [indexRanges] makes the document's overview ambiguous. */
    data class SectionNotFound(
        val title: String,
        val indexRanges: List<LineRange>,
    ) : ReadingError {
        override val message: String = "Section '$title' not found"
    }

    data class AmbiguousSection(
        val title: String,
        val matchingRanges: NonEmptyList<LineRange>,
    ) : ReadingError {
        override val message: String = "Section title '$title' matches ${matchingRanges.toList().size} headings"
    }
}
