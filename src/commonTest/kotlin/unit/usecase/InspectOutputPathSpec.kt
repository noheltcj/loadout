@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.usecase

import data.repository.Sha256FileDigestRepository
import domain.entity.OutputPathOccupant
import domain.policy.OutputFilePath
import domain.usecase.InspectOutputPathUseCase
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import unit.support.FileOperation
import unit.support.InMemoryFileRepository

private val nestedPath = OutputFilePath("docs/api/AGENTS.md")

private fun InMemoryFileRepository.inspect(path: OutputFilePath): OutputPathOccupant =
    InspectOutputPathUseCase(this, Sha256FileDigestRepository(this))(path)

class InspectOutputPathSpec : BehaviorSpec({
    Given("an output path whose parent directory is a regular file") {
        fun files() = InMemoryFileRepository(mapOf("docs/api" to "Not a directory"))

        When("the path is inspected") {
            val occupant = files().inspect(nestedPath)

            Then("it names the file as the obstruction") {
                occupant shouldBe OutputPathOccupant.BeneathNonDirectory("docs/api")
            }
        }

        Given("the directory above that file is a symbolic link") {
            val files = files().apply { addSymbolicLink("docs") }

            When("the path is inspected") {
                val occupant = files.inspect(nestedPath)

                Then("it names the outer link as the obstruction") {
                    occupant shouldBe OutputPathOccupant.BeneathSymbolicLink("docs")
                }
            }
        }
    }

    Given("an output file that cannot be read") {
        val files =
            InMemoryFileRepository(mapOf(nestedPath.value to "Guidance")).apply {
                failOn(FileOperation.Read, nestedPath.value)
            }

        When("the path is inspected") {
            val occupant = files.inspect(nestedPath)

            Then("it reports that the path is uninspectable") {
                occupant.shouldBeInstanceOf<OutputPathOccupant.Uninspectable>()
            }
        }
    }
})
