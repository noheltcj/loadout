package data.platform

/**
 * Follows the Microsoft C runtime rules, where backslashes are literal unless a quotation mark follows them:
 * https://learn.microsoft.com/en-us/cpp/c-language/parsing-c-command-line-arguments
 */
internal fun quoteWindowsArgument(argument: String): String =
    buildString {
        append('"')
        var pendingBackslashes = 0
        argument.forEach { character ->
            if (character == '\\') {
                pendingBackslashes++
            } else {
                append("\\".repeat(if (character == '"') pendingBackslashes * 2 + 1 else pendingBackslashes))
                append(character)
                pendingBackslashes = 0
            }
        }
        append("\\".repeat(pendingBackslashes * 2))
        append('"')
    }
