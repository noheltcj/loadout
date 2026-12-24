@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.reading

import domain.entity.error.ReadingError
import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.Result
import domain.reading.LineRange
import domain.reading.MarkdownHeading
import domain.reading.MarkdownOverview
import domain.reading.selectMarkdownOverview
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class MarkdownOverviewSelectionSpec : BehaviorSpec({
    Given("a document with headings") {
        val guide = MarkdownHeading("Guide", level = 1, section = LineRange(1, 20))
        val indexing = MarkdownHeading("Indexing", level = 2, section = LineRange(5, 20))
        val headings = listOf(guide, indexing)

        When("the overview is selected") {
            val overview = selectMarkdownOverview(headings)

            Then("it outlines every heading in document order") {
                overview shouldBe
                    Result.Success(MarkdownOverview.Outline(NonEmptyList(guide, rest = listOf(indexing))))
            }
        }

        Given("one heading is titled Index") {
            val indexSection = LineRange(3, 4)
            val indexedHeadings = headings + MarkdownHeading("Index", level = 2, section = indexSection)

            When("the overview is selected") {
                val overview = selectMarkdownOverview(indexedHeadings)

                Then("it selects the Index section") {
                    overview shouldBe Result.Success(MarkdownOverview.AuthoredIndex(indexSection))
                }
            }

            Given("another heading is titled Index") {
                val otherIndexSection = LineRange(8, 9)
                val ambiguousHeadings =
                    indexedHeadings + MarkdownHeading("Index", level = 3, section = otherIndexSection)

                When("the overview is selected") {
                    val overview = selectMarkdownOverview(ambiguousHeadings)

                    Then("it reports the ambiguous index") {
                        overview shouldBe
                            Result.Error(
                                ReadingError.AmbiguousSection(
                                    "Index",
                                    NonEmptyList(indexSection, rest = listOf(otherIndexSection)),
                                )
                            )
                    }
                }
            }
        }
    }

    Given("no headings") {
        val headings = emptyList<MarkdownHeading>()

        When("the overview is selected") {
            val overview = selectMarkdownOverview(headings)

            Then("it reports that there are no headings") {
                overview shouldBe Result.Success(MarkdownOverview.NoHeadings)
            }
        }
    }
})
