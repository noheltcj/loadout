package domain.reading

@ConsistentCopyVisibility
data class TextPassage private constructor(
    val range: LineRange,
    val lines: List<String>,
) {
    companion object {
        fun select(
            documentLines: List<String>,
            range: LineRange,
        ): TextPassage = TextPassage(range, documentLines.subList(range.start - 1, range.end))
    }
}
