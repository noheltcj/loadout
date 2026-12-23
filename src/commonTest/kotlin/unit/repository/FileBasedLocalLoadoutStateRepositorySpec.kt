@file:OptIn(io.kotest.common.ExperimentalKotest::class)

package unit.repository

import data.repository.FileBasedLocalLoadoutStateRepository
import data.serialization.JsonSerializer
import domain.entity.ContentDigest
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.policy.OutputFilePath
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import unit.policy.loadoutFileLocations
import unit.support.InMemoryFileRepository

private data class StoredState(
    val description: String,
    val content: String,
)

private val unreadableStates =
    listOf(
        StoredState(
            description = "without managed outputs",
            content = """{"activeLoadoutName":"team"}""",
        ),
        StoredState(
            description = "without an active loadout name",
            content = """{"managedOutputs":{}}""",
        ),
        StoredState(
            description = "with a managed output outside the repository",
            content = """{"activeLoadoutName":"team","managedOutputs":{"AGENTS.md":"a","../outside.md":"b"}}""",
        ),
        StoredState(
            description = "with a managed output inside the git directory",
            content = """{"activeLoadoutName":"team","managedOutputs":{"AGENTS.md":"a",".git/notes.md":"b"}}""",
        ),
    )

private fun readStateFrom(files: Map<String, String>): LocalLoadoutStateReading {
    val repository = InMemoryFileRepository(files)

    return FileBasedLocalLoadoutStateRepository(
        fileQueryRepository = repository,
        fileMutationRepository = repository,
        serializer = JsonSerializer(),
        loadoutFileLocations = loadoutFileLocations,
    ).loadLocalState()
}

class FileBasedLocalLoadoutStateRepositorySpec : BehaviorSpec({
    unreadableStates.forEach { state ->
        Given("a stored state ${state.description}") {
            val files = mapOf(loadoutFileLocations.localStateFile to state.content)

            When("the local state is loaded") {
                val reading = readStateFrom(files)

                Then("it is unreadable") {
                    reading.shouldBeInstanceOf<LocalLoadoutStateReading.Unreadable>()
                }
            }
        }
    }

    Given("a stored state with a managed output inside the fragments home") {
        val files =
            mapOf(
                loadoutFileLocations.localStateFile to
                    """{"activeLoadoutName":null,"managedOutputs":{"fragments/notes.md":"a"}}"""
            )

        When("the local state is loaded") {
            val reading = readStateFrom(files)

            Then("it keeps the record") {
                reading shouldBe
                    LocalLoadoutStateReading.Readable(
                        LocalLoadoutState(
                            activeLoadoutName = null,
                            managedOutputs = mapOf(OutputFilePath("fragments/notes.md") to ContentDigest("a")),
                        )
                    )
            }
        }
    }

    Given("no stored state") {
        When("the local state is loaded") {
            val reading = readStateFrom(emptyMap())

            Then("it has no selection and no records") {
                reading shouldBe LocalLoadoutStateReading.Readable(LocalLoadoutState(null, emptyMap()))
            }
        }
    }
})
