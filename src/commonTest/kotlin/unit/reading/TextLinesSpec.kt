@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.reading

import domain.reading.splitTextLines
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe

class TextLinesSpec : BehaviorSpec({
    Given("text with CRLF line endings and a blank last line") {
        val content = "first\r\n\r\nthird\r\n\r\n"

        When("the text is split into lines") {
            val lines = splitTextLines(content)

            Then("it removes the line endings and keeps the blank lines") {
                lines shouldBe listOf("first", "", "third", "")
            }
        }
    }

    Given("text whose last line has no line ending") {
        val content = "first\nsecond"

        When("the text is split into lines") {
            val lines = splitTextLines(content)

            Then("it includes the last line") {
                lines shouldBe listOf("first", "second")
            }
        }
    }

    Given("text that starts with a byte order mark") {
        val content = "\uFEFF# Guide\n"

        When("the text is split into lines") {
            val lines = splitTextLines(content)

            Then("it removes the mark from the first line") {
                lines shouldBe listOf("# Guide")
            }
        }
    }

    Given("empty text") {
        val content = ""

        When("the text is split into lines") {
            val lines = splitTextLines(content)

            Then("it has no lines") {
                lines.shouldBeEmpty()
            }
        }
    }
})
