package unit.cli

import cli.commands.extension.SuggestedArgument
import cli.commands.extension.SuggestedCommand
import cli.commands.extension.SuggestedValue
import cli.commands.extension.linkFragmentCommand
import cli.commands.extension.operand
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private data class QuotingCase(
    val description: String,
    val argument: String,
    val expectedCommand: String,
)

private val quotingCases =
    listOf(
        QuotingCase("only shell-safe characters", "a-B_9./:@=+", "loadout use a-B_9./:@=+"),
        QuotingCase("a leading equals sign", "=ls", "loadout use '=ls'"),
        QuotingCase("a leading tilde", "~alpha", "loadout use '~alpha'"),
        QuotingCase("a leading hash", "#alpha", "loadout use '#alpha'"),
        QuotingCase("a space", "code review", "loadout use 'code review'"),
        QuotingCase("a shell operator", "a;b", "loadout use 'a;b'"),
        QuotingCase("a single quote", "it's", "loadout use 'it'\\''s'"),
        QuotingCase("no characters", "", "loadout use ''"),
        QuotingCase("a leading dash and a space", "-code review", "loadout use -- '-code review'"),
    )

class SuggestedCommandSpec : BehaviorSpec({
    quotingCases.forEach { case ->
        Given("a command argument with ${case.description}") {
            val suggestion = SuggestedCommand("use", operand(case.argument))

            When("the command line is rendered") {
                val command = suggestion.commandLine

                Then("it renders ${case.expectedCommand}") {
                    command shouldBe case.expectedCommand
                }
            }
        }
    }

    Given("a command with a placeholder") {
        val suggestion = SuggestedCommand("use", SuggestedArgument.Operand(SuggestedValue.Placeholder("name")))

        When("the command line is rendered") {
            val command = suggestion.commandLine

            Then("it prints the placeholder without quotes") {
                command shouldBe "loadout use <name>"
            }
        }
    }

    Given("a command with an option after an operand that starts with a dash") {
        val suggestion = linkFragmentCommand(SuggestedValue.Literal("-notes.md"), loadoutName = "default")

        When("the command line is rendered") {
            val command = suggestion.commandLine

            Then("it ends the options before the operand") {
                command shouldBe "loadout fragment link --to default -- -notes.md"
            }
        }
    }
})
