@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.cli

import cli.commands.read.parseLineRange
import cli.commands.read.suggestFirstLines
import cli.commands.read.suggestLinesAround
import domain.reading.LineRange
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class LineRangeFormatSpec : BehaviorSpec({
    mapOf(
        "a start before its end" to ("3:5" to LineRange(3, 5)),
        "the same start and end" to ("3:3" to LineRange(3, 3)),
        "an end too large for an Int" to ("3:99999999999999999999" to LineRange(3, Int.MAX_VALUE)),
    ).forEach { (description, case) ->
        val (text, expectedRange) = case

        Given("a line range with $description") {
            When("the range is parsed") {
                val range = parseLineRange(text)

                Then("it selects lines ${expectedRange.start} through ${expectedRange.end}") {
                    range shouldBe expectedRange
                }
            }
        }
    }

    mapOf(
        "an end before its start" to "5:3",
        "a start too large for an Int and a small end" to "99999999999999999999:3",
        "a start of zero" to "0:3",
        "a negative start" to "-1:3",
        "no end" to "3:",
        "no separator" to "3",
        "words instead of numbers" to "a:b",
        "surrounding spaces" to " 3:5 ",
    ).forEach { (description, text) ->
        Given("a line range with $description") {
            When("the range is parsed") {
                val range = parseLineRange(text)

                Then("it is not a line range") {
                    range.shouldBeNull()
                }
            }
        }
    }

    Given("a file with 100 lines") {
        val lineCount = 100

        When("its first lines are suggested") {
            val range = suggestFirstLines(lineCount)

            Then("it suggests 40 lines") {
                range shouldBe LineRange(1, 40)
            }
        }

        When("lines around line 50 are suggested") {
            val range = suggestLinesAround(line = 50, lineCount)

            Then("it suggests 40 lines, starting 5 lines earlier") {
                range shouldBe LineRange(45, 84)
            }
        }

        When("lines around line 2 are suggested") {
            val range = suggestLinesAround(line = 2, lineCount)

            Then("it starts at the first line") {
                range shouldBe LineRange(1, 40)
            }
        }

        When("lines around the last line are suggested") {
            val range = suggestLinesAround(line = lineCount, lineCount)

            Then("it ends at the last line") {
                range shouldBe LineRange(95, 100)
            }
        }
    }
})
