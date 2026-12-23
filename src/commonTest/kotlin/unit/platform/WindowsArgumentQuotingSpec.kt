@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.platform

import data.platform.quoteWindowsArgument
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class WindowsArgumentQuotingSpec : BehaviorSpec({
    mapOf(
        "an argument without special characters" to QuotingExample("ls-files", "\"ls-files\""),
        "an empty argument" to QuotingExample("", "\"\""),
        "an argument with spaces" to QuotingExample("docs/team notes.md", "\"docs/team notes.md\""),
        "an argument with a quotation mark" to QuotingExample("say \"hi\"", "\"say \\\"hi\\\"\""),
        "an argument with backslashes between letters" to QuotingExample("""C:\repo\docs""", "\"C:\\repo\\docs\""),
        "an argument ending in a backslash" to QuotingExample("""C:\my repo\""", "\"C:\\my repo\\\\\""),
        "an argument with a backslash before a quotation mark" to
            QuotingExample("docs\\\"notes", "\"docs\\\\\\\"notes\""),
    ).forEach { (description, example) ->
        Given(description) {
            When("the argument is quoted for a Windows command line") {
                val quoted = quoteWindowsArgument(example.argument)

                Then("it is quoted by the Microsoft C runtime rules") {
                    quoted shouldBe example.commandLineText
                }
            }
        }
    }
})

private data class QuotingExample(
    val argument: String,
    val commandLineText: String,
)
