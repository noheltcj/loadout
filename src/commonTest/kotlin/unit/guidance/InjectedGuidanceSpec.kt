package unit.guidance

import domain.guidance.InjectedGuidanceInput
import domain.guidance.composeInjectedGuidance
import domain.policy.FragmentsHomeReading
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class InjectedGuidanceSpec : BehaviorSpec({
    Given("a loadout named team in a repository whose fragments home is docs/agents") {
        val input = InjectedGuidanceInput("team", FragmentsHomeReading.Known("docs/agents"))

        When("the guidance is composed") {
            val guidance = composeInjectedGuidance(input)

            Then("it names the directory and the loadout") {
                guidance shouldBe
                    "Loadout generates this file. Edit the source fragment in `docs/agents/`. " +
                    "Link new fragments with `loadout fragment link <path> --to team`. " +
                    "Run `loadout sync` after edits. Skip rereading instructions you already have."
            }
        }
    }

    Given("a loadout named team in a repository whose fragments home is unknown") {
        val input = InjectedGuidanceInput("team", FragmentsHomeReading.Unknown)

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
