package cli.commands.extension

/** zsh replaces an argument that starts with `=` with the path of a command. */
private val shellSafeArgument = Regex("[A-Za-z0-9_./:@+-][A-Za-z0-9_./:@=+-]*")

private const val END_OF_OPTIONS = "--"

sealed interface SuggestedValue {
    /** Quoted when a shell would change it. */
    data class Literal(val text: String) : SuggestedValue

    /** Printed as `<name>`, for the user to replace. */
    data class Placeholder(val name: String) : SuggestedValue
}

sealed interface SuggestedArgument {
    data class Operand(val value: SuggestedValue) : SuggestedArgument

    data class Option(
        val name: String,
        val value: String? = null,
    ) : SuggestedArgument

    /** Stays where the user typed it, so the user also decides where the options end. */
    data class Typed(val text: String) : SuggestedArgument
}

/** A `loadout` command that the user can paste into a shell. */
data class SuggestedCommand(
    val subcommands: List<String>,
    val arguments: List<SuggestedArgument> = emptyList(),
) {
    constructor(
        subcommand: String,
        vararg arguments: SuggestedArgument,
    ) : this(listOf(subcommand), arguments.toList())

    val commandLine: String
        get() = (listOf("loadout") + subcommands.map(String::quotedForShell) + renderArguments()).joinToString(" ")

    /** An operand that starts with a dash would be read as an option unless it follows `--`. */
    private fun renderArguments(): List<String> {
        val (operands, otherArguments) = arguments.partition { argument -> argument is SuggestedArgument.Operand }

        return if (operands.any(SuggestedArgument::startsWithDash)) {
            otherArguments.flatMap(SuggestedArgument::render) + END_OF_OPTIONS +
                operands.flatMap(SuggestedArgument::render)
        } else {
            arguments.flatMap(SuggestedArgument::render)
        }
    }
}

fun operand(value: String): SuggestedArgument = SuggestedArgument.Operand(SuggestedValue.Literal(value))

fun linkFragmentCommand(
    fragmentPath: SuggestedValue,
    loadoutName: String,
): SuggestedCommand =
    SuggestedCommand(
        subcommands = listOf("fragment", "link"),
        arguments = listOf(SuggestedArgument.Operand(fragmentPath), SuggestedArgument.Option("--to", loadoutName)),
    )

private fun SuggestedArgument.startsWithDash(): Boolean =
    this is SuggestedArgument.Operand && value is SuggestedValue.Literal && value.text.startsWith('-')

private fun SuggestedArgument.render(): List<String> =
    when (this) {
        is SuggestedArgument.Operand -> listOf(value.render())
        is SuggestedArgument.Option -> listOfNotNull(name, value?.quotedForShell())
        is SuggestedArgument.Typed -> listOf(text.quotedForShell())
    }

private fun SuggestedValue.render(): String =
    when (this) {
        is SuggestedValue.Literal -> text.quotedForShell()
        is SuggestedValue.Placeholder -> "<$name>"
    }

private fun String.quotedForShell(): String =
    if (shellSafeArgument.matches(this)) this else "'${replace("'", "'\\''")}'"
