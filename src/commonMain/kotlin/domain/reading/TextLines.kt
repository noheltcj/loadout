package domain.reading

private const val BYTE_ORDER_MARK = "\uFEFF"

/** Windows editors can add a byte order mark, which would hide a heading on the first line. */
fun splitTextLines(content: String): List<String> {
    val text = content.removePrefix(BYTE_ORDER_MARK).replace("\r\n", "\n")

    return if (text.isEmpty()) emptyList() else text.removeSuffix("\n").split('\n')
}
