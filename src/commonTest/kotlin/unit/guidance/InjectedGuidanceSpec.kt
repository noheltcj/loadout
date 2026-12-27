@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.guidance

import domain.guidance.InjectedGuidanceInput
import domain.guidance.composeInjectedGuidance
import domain.policy.FragmentsHomeReading
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class InjectedGuidanceSpec : BehaviorSpec({
    Given("a loadout named team in a repository whose fragments home is docs/agents") {
        val input = InjectedGuidanceInput("team", FragmentsHomeReading.Known("docs/agents"), indexedDocs = false)

        When("the guidance is composed") {
            val guidance = composeInjectedGuidance(input)

            Then("it names the directory and the loadout") {
                guidance shouldBe
                    "Loadout generates this file. Edit the source fragment in `docs/agents/`. " +
                    "Link new fragments with `loadout fragment link <path> --to team`. " +
                    "Run `loadout sync` after edits. Skip rereading instructions you already have."
            }
        }

        Given("the repository has indexed documents") {
            val indexedDocsInput = input.copy(indexedDocs = true)

            When("the guidance is composed") {
                val guidance = composeInjectedGuidance(indexedDocsInput)

                Then("it adds how to read the documents after the usage guidance") {
                    guidance shouldBe
                        "Loadout generates this file. Edit the source fragment in `docs/agents/`. " +
                        "Link new fragments with `loadout fragment link <path> --to team`. " +
                        "Run `loadout sync` after edits. Skip rereading instructions you already have.\n\n" +
                        "Browse with `loadout read <file>`. " +
                        "Repeat `--section 'Exact Title'` per file for relevant sections and prerequisites. " +
                        "Update authored indexes when headings change."
                }
            }
        }
    }

    Given("a loadout named team in a repository whose fragments home is unknown") {
        val input = InjectedGuidanceInput("team", FragmentsHomeReading.Unknown, indexedDocs = false)

        When("the guidance is composed") {
            val guidance = composeInjectedGuidance(input)

            Then("it names no directory") {
                guidance shouldBe
                    "Loadout generates this file. Edit the source fragment. " +
                    "Link new fragments with `loadout fragment link <path> --to team`. " +
                    "Run `loadout sync` after edits. Skip rereading instructions you already have."
            }
        }
    }
})
