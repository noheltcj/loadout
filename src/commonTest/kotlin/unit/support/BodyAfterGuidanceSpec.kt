package unit.support

import e2e.support.GuidancePart
import e2e.support.READING_GUIDANCE
import e2e.support.bodyAfterGuidance
import e2e.support.firstFragmentContent
import e2e.support.generatedFile
import e2e.support.usageGuidance
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

private val usageOnly = listOf(GuidancePart.Usage)
private val usageAndReading = listOf(GuidancePart.Usage, GuidancePart.DocumentationReading)

class BodyAfterGuidanceSpec : BehaviorSpec({
    Given("a generated file with the usage guidance") {
        val file = generatedFile(usageGuidance(), firstFragmentContent)

        When("the body after the usage guidance is requested") {
            val body = bodyAfterGuidance(file, usageOnly)

            Then("it returns the fragment text") {
                body shouldBe firstFragmentContent
            }
        }

        When("the body after the usage and reading guidance is requested") {
            val failure = runCatching { bodyAfterGuidance(file, usageAndReading) }.exceptionOrNull()

            Then("it fails because the reading guidance is missing") {
                failure.shouldBeInstanceOf<IllegalStateException>()
            }
        }
    }

    Given("a generated file with the usage and reading guidance") {
        val file = generatedFile(usageGuidance(), READING_GUIDANCE, firstFragmentContent)

        When("the body after the usage and reading guidance is requested") {
            val body = bodyAfterGuidance(file, usageAndReading)

            Then("it returns the fragment text") {
                body shouldBe firstFragmentContent
            }
        }

        When("the body after the usage guidance is requested") {
            val failure = runCatching { bodyAfterGuidance(file, usageOnly) }.exceptionOrNull()

            Then("it fails because the file also has the reading guidance") {
                failure.shouldBeInstanceOf<IllegalStateException>()
            }
        }
    }

    Given("a generated file without guidance") {
        val file = generatedFile(firstFragmentContent)

        When("the body after the usage guidance is requested") {
            val failure = runCatching { bodyAfterGuidance(file, usageOnly) }.exceptionOrNull()

            Then("it fails because the usage guidance is missing") {
                failure.shouldBeInstanceOf<IllegalStateException>()
            }
        }
    }
})
