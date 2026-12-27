@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.reading

import domain.entity.error.LoadoutError
import domain.entity.error.ReadingError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.reading.LineRange
import domain.reading.MarkdownHeading
import domain.reading.ReadBound
import domain.reading.UnclosedFence
import domain.reading.parseMarkdownHeadings
import domain.reading.resolveReadBounds
import domain.reading.splitTextLines
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private fun collectHeadings(lines: List<String>): List<MarkdownHeading> =
    (parseMarkdownHeadings(lines) as Result.Success).value

private fun collectTitles(document: String): List<String> =
    collectHeadings(splitTextLines(document)).map(MarkdownHeading::title)

private fun selectSection(
    document: String,
    title: String,
): Result<NonEmptyList<LineRange>, LoadoutError> {
    val lines = splitTextLines(document)
    return resolveReadBounds(lines, collectHeadings(lines), NonEmptyList(ReadBound.Section(title), rest = emptyList()))
}

class MarkdownSectionSelectionSpec : BehaviorSpec({
    Given("a section with children and a following sibling") {
        val document = "# Guide\n## Local\n### Ports\n#### Defaults\n## CI\n"

        When("the parent is selected") {
            val selection = selectSection(document, "Local")

            Then("it selects the section and its children, excluding the sibling") {
                selection shouldBe Result.Success(NonEmptyList(LineRange(2, 4), rest = emptyList()))
            }
        }
    }

    Given("a subsection followed by a higher-level heading") {
        val document = "## Local\n### Ports\nBody\n# Appendix\n"

        When("the subsection is selected") {
            val selection = selectSection(document, "Ports")

            Then("it ends the subsection before the higher-level heading") {
                selection shouldBe Result.Success(NonEmptyList(LineRange(2, 3), rest = emptyList()))
            }
        }
    }

    Given("a final section without a following heading") {
        val document = "# Guide\n## CI\nBody\n\nMore body"

        When("the final section is selected") {
            val selection = selectSection(document, "CI")

            Then("it extends the section to the end of the document") {
                selection shouldBe Result.Success(NonEmptyList(LineRange(2, 5), rest = emptyList()))
            }
        }
    }

    Given("fenced examples containing headings identical to the selected title") {
        val document = "```md\n## Local\n```\n~~~\n## Local\n~~~\n## Local\nBody\n"

        When("that title is selected") {
            val selection = selectSection(document, "Local")

            Then("it ignores the fenced headings") {
                selection shouldBe Result.Success(NonEmptyList(LineRange(7, 8), rest = emptyList()))
            }
        }
    }

    Given("a longer fence containing a shorter closing-looking fence") {
        val document = "````md\n```\n## Fenced\n````\n## Local\n"

        When("headings are collected") {
            val titles = collectTitles(document)

            Then("it keeps the fence open until a matching close") {
                titles shouldBe listOf("Local")
            }
        }
    }

    Given("a backtick fence containing a tilde fence and a backtick fence with an info string") {
        val document = "```\n~~~\n```md\n## Fenced\n```\n## Local\n"

        When("headings are collected") {
            val titles = collectTitles(document)

            Then("it keeps the fence open until a bare fence of the same character") {
                titles shouldBe listOf("Local")
            }
        }
    }

    Given("a line that starts with backticks and holds another backtick") {
        val document = "```inline``` code\n## Local\n"

        When("headings are collected") {
            val titles = collectTitles(document)

            Then("it does not open a fence") {
                titles shouldBe listOf("Local")
            }
        }
    }

    Given("a fence indented by three spaces around a heading-like line") {
        val document = "   ```\n# Fenced\n   ```\n## Local\n"

        When("headings are collected") {
            val titles = collectTitles(document)

            Then("it ignores the fenced line") {
                titles shouldBe listOf("Local")
            }
        }
    }

    Given("a fence followed by a closing-looking line indented by four spaces") {
        val document = "```\n    ```\n# Fenced\n```\n## Local\n"

        When("headings are collected") {
            val titles = collectTitles(document)

            Then("it keeps the fence open past the indented line") {
                titles shouldBe listOf("Local")
            }
        }
    }

    Given("a literal title containing regular-expression and shell characters") {
        val title = "What does `.*` cost? (\$HOME [a-z]+)"
        val document = "## What does anything cost?\n## $title\n"

        When("the title is selected") {
            val selection = selectSection(document, title)

            Then("it matches the title literally") {
                selection shouldBe Result.Success(NonEmptyList(LineRange(2, 2), rest = emptyList()))
            }
        }
    }

    Given("CRLF text and an ATX heading with optional closing hashes") {
        val document = "# Guide\r\n##\tLocal ##  \r\nBody\r\n"

        When("the title is selected") {
            val selection = selectSection(document, "Local")

            Then("it matches the title without closing hashes") {
                selection shouldBe Result.Success(NonEmptyList(LineRange(2, 3), rest = emptyList()))
            }
        }
    }

    Given("a title that ends with a hash attached to its last word") {
        val document = "## Calling C#\n"

        When("headings are collected") {
            val titles = collectTitles(document)

            Then("it keeps the hash") {
                titles shouldBe listOf("Calling C#")
            }
        }
    }

    Given("a heading with no text") {
        val document = "##\nBody\n"

        When("headings are collected") {
            val headings = collectHeadings(splitTextLines(document))

            Then("it collects the heading with an empty title") {
                headings shouldBe listOf(MarkdownHeading(title = "", level = 2, section = LineRange(1, 2)))
            }
        }
    }

    Given("indented code and text that resembles invalid ATX headings") {
        val document = "   ### Local\n    # Indented code\n\t# Tabbed code\n#hashtag\n####### Seven\nSetext\n======\n"

        When("headings are collected") {
            val headings = collectHeadings(splitTextLines(document))

            Then("it treats them as section body") {
                headings shouldBe listOf(MarkdownHeading(title = "Local", level = 3, section = LineRange(1, 7)))
            }
        }
    }

    Given("duplicate section titles") {
        val document = "## Local\n### Examples\n## CI\n### Examples\nBody\n"

        When("the repeated title is selected") {
            val selection = selectSection(document, "Examples")

            Then("it reports the ambiguous title") {
                selection shouldBe
                    Result.Error(
                        ReadingError.AmbiguousSection(
                            "Examples",
                            NonEmptyList(LineRange(2, 2), rest = listOf(LineRange(4, 5)))
                        )
                    )
            }
        }
    }

    Given("a document without the requested title") {
        val document = "## Local\n"

        When("that title is selected with different capitalization") {
            val selection = selectSection(document, "local")

            Then("it reports the missing title") {
                selection shouldBe Result.Error(ReadingError.SectionNotFound("local", indexRanges = emptyList()))
            }
        }
    }

    Given("an unclosed fence after the first section") {
        val document = "## Local\nBody\n```\n## CI\n"

        When("headings are collected") {
            val headings = parseMarkdownHeadings(splitTextLines(document))

            Then("it reports the line that opens the fence") {
                headings shouldBe Result.Error(UnclosedFence(openingLine = 3))
            }
        }
    }
})
