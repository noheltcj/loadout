package unit.guidance

import domain.entity.RepositorySettings
import domain.entity.UserSettings
import domain.entity.UserSettingsFile
import domain.entity.UserSettingsLocation
import domain.entity.error.LoadoutError
import domain.entity.packaging.NonEmptyList
import domain.guidance.ReadingHint
import domain.guidance.readingHint
import domain.policy.SettingsLayer
import domain.policy.repairRepositorySettings
import domain.settings.EffectiveSettings
import domain.settings.RepositorySettingsReading
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import unit.policy.loadoutFileLocations

private val repository = NonEmptyList(SettingsLayer.Repository, emptyList())
private val user = NonEmptyList(SettingsLayer.User, emptyList())
private val both = NonEmptyList(SettingsLayer.Repository, listOf(SettingsLayer.User))

private val userSettingsLocation = UserSettingsLocation(path = "/home/config.json", pathInHome = null)

private enum class RepositoryLayer(
    val description: String,
    val reading: RepositorySettingsReading,
) {
    DocsAndInjectionOn("turn indexed documents on", readable(indexedDocs = true, injectGuidance = true)),
    InjectionOff(
        "turn indexed documents on and injection off",
        readable(indexedDocs = true, injectGuidance = false),
    ),
    DocsOff("turn indexed documents off", readable(indexedDocs = false, injectGuidance = true)),
    Unreadable(
        "cannot be read",
        RepositorySettingsReading.Unreadable(LoadoutError.RepairableRepositorySettingsError("Unexpected JSON token")),
    ),
}

private enum class UserLayer(
    val description: String,
    val file: UserSettingsFile,
) {
    InjectionOn("turn injection on", UserSettingsFile.Present(userSettingsLocation, UserSettings())),
    InjectionOff(
        "turn injection off",
        UserSettingsFile.Present(userSettingsLocation, UserSettings(injectGuidance = false)),
    ),
    Unreadable(
        "cannot be read",
        UserSettingsFile.Unreadable(
            userSettingsLocation,
            LoadoutError.UnreadableUserSettings(userSettingsLocation.path),
        ),
    ),
}

private data class ReadingHintCase(
    val repositoryLayer: RepositoryLayer,
    val userLayer: UserLayer,
    val expected: ReadingHint,
)

private val readingHintCases =
    listOf(
        ReadingHintCase(RepositoryLayer.DocsAndInjectionOn, UserLayer.InjectionOn, ReadingHint.Included),
        ReadingHintCase(RepositoryLayer.InjectionOff, UserLayer.InjectionOn, ReadingHint.Suppressed(repository)),
        ReadingHintCase(RepositoryLayer.DocsAndInjectionOn, UserLayer.InjectionOff, ReadingHint.Suppressed(user)),
        ReadingHintCase(RepositoryLayer.InjectionOff, UserLayer.InjectionOff, ReadingHint.Suppressed(both)),
        ReadingHintCase(RepositoryLayer.DocsAndInjectionOn, UserLayer.Unreadable, ReadingHint.Unknown(user)),
        ReadingHintCase(RepositoryLayer.DocsOff, UserLayer.InjectionOn, ReadingHint.IndexedDocsOff),
        ReadingHintCase(RepositoryLayer.DocsOff, UserLayer.InjectionOff, ReadingHint.IndexedDocsOff),
        ReadingHintCase(RepositoryLayer.DocsOff, UserLayer.Unreadable, ReadingHint.IndexedDocsOff),
        ReadingHintCase(RepositoryLayer.Unreadable, UserLayer.InjectionOn, ReadingHint.Unknown(repository)),
        ReadingHintCase(RepositoryLayer.Unreadable, UserLayer.InjectionOff, ReadingHint.Suppressed(user)),
        ReadingHintCase(RepositoryLayer.Unreadable, UserLayer.Unreadable, ReadingHint.Unknown(both)),
    )

private fun readable(
    indexedDocs: Boolean,
    injectGuidance: Boolean,
): RepositorySettingsReading =
    RepositorySettingsReading.Readable(
        repairRepositorySettings(
            RepositorySettings(indexedDocs = indexedDocs, injectGuidance = injectGuidance),
            loadoutFileLocations,
        )
    )

class ReadingHintSpec : BehaviorSpec({
    readingHintCases.forEach { case ->
        Given(
            "the repository settings ${case.repositoryLayer.description} and " +
                "the user settings ${case.userLayer.description}"
        ) {
            val settings = EffectiveSettings(case.repositoryLayer.reading, case.userLayer.file)

            When("the reading hint is resolved") {
                val readingHint = settings.readingHint

                Then("it resolves to ${case.expected}") {
                    readingHint shouldBe case.expected
                }
            }
        }
    }
})
