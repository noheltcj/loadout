@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.usecase

import data.repository.FileBasedLoadoutRepository
import data.serialization.JsonSerializer
import domain.entity.LinkedFragmentSource
import domain.entity.Loadout
import domain.entity.LoadoutMetadata
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.OutputFilePath
import domain.usecase.FindLinkedFragmentSourcesUseCase
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import unit.policy.loadoutFileLocations
import unit.support.InMemoryFileRepository

private val outputPath = OutputFilePath("AGENTS.md")

private data class FragmentSpelling(
    val description: String,
    val fragmentPath: String,
)

private val matchingSpellings =
    listOf(
        FragmentSpelling("with a leading ./", "./AGENTS.md"),
        FragmentSpelling("through a parent directory segment", "docs/../AGENTS.md"),
        FragmentSpelling("in another case", "agents.md"),
    )

private fun InMemoryFileRepository.loadoutRepository(): FileBasedLoadoutRepository =
    FileBasedLoadoutRepository(
        fileQueryRepository = this,
        fileMutationRepository = this,
        serializer = JsonSerializer(),
        loadoutsDirectory = loadoutFileLocations.loadoutsDirectory,
    )

private fun filesWithLoadoutLinking(
    fragmentPath: String,
    otherFiles: Map<String, String> = emptyMap(),
): InMemoryFileRepository =
    InMemoryFileRepository(otherFiles).apply {
        val loadout =
            Loadout(
                name = "team",
                description = "",
                fragments = listOf(fragmentPath),
                metadata = LoadoutMetadata(createdAt = 0L, updatedAt = 0L),
            )
        check(loadoutRepository().save(loadout) is Result.Success) { "Could not seed loadout 'team'" }
    }

private fun InMemoryFileRepository.findSources(): Result<Map<OutputFilePath, LinkedFragmentSource>, LoadoutError> =
    FindLinkedFragmentSourcesUseCase(loadoutRepository(), fileQueryRepository = this)(listOf(outputPath))

private fun linkedBy(fragmentPath: String): Result<Map<OutputFilePath, LinkedFragmentSource>, LoadoutError> =
    Result.Success(mapOf(outputPath to LinkedFragmentSource(fragmentPath, loadoutName = "team")))

class FindLinkedFragmentSourcesSpec : BehaviorSpec({
    matchingSpellings.forEach { spelling ->
        Given("a loadout links the missing file AGENTS.md ${spelling.description}") {
            val files = filesWithLoadoutLinking(spelling.fragmentPath)

            When("fragment sources are looked up for AGENTS.md") {
                val sources = files.findSources()

                Then("it finds the loadout that links the file") {
                    sources shouldBe linkedBy(spelling.fragmentPath)
                }
            }
        }
    }

    Given("a loadout links another path that names the same file as AGENTS.md") {
        val fragmentPath = "fragments/team.md"
        val files =
            filesWithLoadoutLinking(fragmentPath, otherFiles = mapOf(outputPath.value to "Guidance"))
                .apply { addAlias(alias = fragmentPath, path = outputPath.value) }

        When("fragment sources are looked up for AGENTS.md") {
            val sources = files.findSources()

            Then("it finds the loadout that links the file") {
                sources shouldBe linkedBy(fragmentPath)
            }
        }
    }

    Given("a loadout links only a different file") {
        val files =
            filesWithLoadoutLinking(
                fragmentPath = "docs/AGENTS.md",
                otherFiles = mapOf(outputPath.value to "Guidance", "docs/AGENTS.md" to "Other guidance"),
            )

        When("fragment sources are looked up for AGENTS.md") {
            val sources = files.findSources()

            Then("it finds no source") {
                sources shouldBe Result.Success(emptyMap())
            }
        }
    }
})
