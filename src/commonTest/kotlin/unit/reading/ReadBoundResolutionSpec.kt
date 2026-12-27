@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.reading

import domain.entity.error.ReadingError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.reading.LineRange
import domain.reading.MarkdownHeading
import domain.reading.ReadBound
import domain.reading.resolveReadBounds
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class ReadBoundResolutionSpec : BehaviorSpec({
    Given("two sections where one is nested in the other") {
        val lines = listOf("## Local", "### Ports", "Body", "## CI")
        val headings =
            listOf(
                MarkdownHeading("Local", level = 2, section = LineRange(1, 3)),
                MarkdownHeading("Ports", level = 3, section = LineRange(2, 3)),
                MarkdownHeading("CI", level = 2, section = LineRange(4, 4)),
            )

        When("both are selected") {
            val bounds = NonEmptyList(ReadBound.Section("Ports"), rest = listOf(ReadBound.Section("Local")))
            val ranges = resolveReadBounds(lines, headings, bounds)

            Then("it selects the parent once") {
                ranges shouldBe Result.Success(NonEmptyList(LineRange(1, 3), rest = emptyList()))
            }
        }
    }

    Given("a document with several lines") {
        val lines = List(10) { index -> "Line ${index + 1}" }

        fun resolve(
            first: LineRange,
            vararg rest: LineRange,
        ) = resolveReadBounds(lines, headings = emptyList(), bounds = NonEmptyList(first, rest.toList()))

        When("overlapping and adjacent line ranges are selected") {
            val ranges = resolve(LineRange(6, 7), LineRange(2, 4), LineRange(3, 5))

            Then("it merges them into one span") {
                ranges shouldBe Result.Success(NonEmptyList(LineRange(2, 7), rest = emptyList()))
            }
        }

        When("line ranges separated by one line are selected in reverse order") {
            val ranges = resolve(LineRange(6, 7), LineRange(2, 4))

            Then("it keeps two spans in file order") {
                ranges shouldBe Result.Success(NonEmptyList(LineRange(2, 4), rest = listOf(LineRange(6, 7))))
            }
        }

        When("a line range ends past the end of the file") {
            val ranges = resolve(LineRange(9, 40))

            Then("it selects through the last line") {
                ranges shouldBe Result.Success(NonEmptyList(LineRange(9, 10), rest = emptyList()))
            }
        }

        When("a line range starts past the end of the file") {
            val ranges = resolve(LineRange(11, 40))

            Then("it reports the out-of-range start") {
                ranges shouldBe Result.Error(ReadingError.LineRangeOutOfBounds(start = 11, lineCount = 10))
            }
        }
    }
})
