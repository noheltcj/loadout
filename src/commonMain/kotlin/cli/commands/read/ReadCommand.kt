package cli.commands.read

import cli.commands.SkipsPostCommandSyncCheck
import cli.commands.extension.printExactly
import cli.echoError
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import domain.entity.packaging.toNonEmptyListOrNull
import domain.reading.MarkdownHeading
import domain.reading.ReadBound
import domain.reading.ReadRequest
import domain.reading.ReadTextInput
import domain.reading.ReadTextResult
import domain.reading.ReadTextUseCase
import domain.reading.TextPassage

class ReadCommand(
    private val readText: ReadTextUseCase,
) : CliktCommand(name = "read"),
    SkipsPostCommandSyncCheck {
    override fun help(context: Context): String = "Read an overview, sections or lines of a text file"

    override fun helpEpilog(context: Context): String = readHelpEpilog

    private val path by argument(help = "Text file to read, relative to the working directory")

    private val sections by option("--section", "-s", metavar = "<title>")
        .convert { title -> ReadBound.Section(title) }
        .multiple()
        .help("Print the section with this exact title from a .md file (can be specified multiple times)")

    private val lineRanges by option(LINES_OPTION, "-l", metavar = LINE_RANGE_FORMAT)
        .convert { value ->
            parseLineRange(value)
                ?: fail("use $LINE_RANGE_FORMAT, where start is at least 1 and end is at least start")
        }
        .multiple()
        .help("Print these lines, counting from 1 and including both ends (can be specified multiple times)")

    override fun run() {
        val bounds = (sections + lineRanges).toNonEmptyListOrNull()
        val request = if (bounds == null) ReadRequest.Overview else ReadRequest.Bounded(bounds)

        readText(ReadTextInput(path, request)).fold(
            onSuccess = { result -> printExactly(result.render().joinToString(separator = "\n", postfix = "\n")) },
            onError = { error ->
                echoError(error)
                throw ProgramResult(1)
            },
        )
    }
}

private fun ReadTextResult.render(): List<String> =
    when (this) {
        is ReadTextResult.HeadingOutline -> headings.toList().map(MarkdownHeading::render)
        is ReadTextResult.TextExcerpt ->
            if (passages.rest.isEmpty()) {
                passages.first.lines
            } else {
                passages.toList().flatMap { passage -> listOf(passage.header()) + passage.lines }
            }
    }

private fun MarkdownHeading.render(): String =
    listOf(section.format(), "#".repeat(level), title).filter(String::isNotEmpty).joinToString(" ")

private fun TextPassage.header(): String = "@@ lines ${range.format()} @@"
