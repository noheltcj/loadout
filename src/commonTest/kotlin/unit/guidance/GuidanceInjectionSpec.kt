package unit.guidance

import domain.entity.packaging.NonEmptyList
import domain.guidance.GuidanceInjection
import domain.guidance.GuidanceInjectionReading
import domain.guidance.combineGuidanceInjection
import domain.policy.SettingsLayer
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private val on = GuidanceInjectionReading.Known(isEnabled = true)
private val off = GuidanceInjectionReading.Known(isEnabled = false)
private val unknown = GuidanceInjectionReading.Unknown

private data class InjectionCase(
    val repositoryReading: GuidanceInjectionReading,
    val userReading: GuidanceInjectionReading,
    val expected: GuidanceInjection,
)

private val injectionCases =
    listOf(
        InjectionCase(on, on, GuidanceInjection.Enabled),
        InjectionCase(off, on, GuidanceInjection.Disabled(layers(SettingsLayer.Repository))),
        InjectionCase(on, off, GuidanceInjection.Disabled(layers(SettingsLayer.User))),
        InjectionCase(off, off, GuidanceInjection.Disabled(layers(SettingsLayer.Repository, SettingsLayer.User))),
        InjectionCase(unknown, on, GuidanceInjection.Unknown(layers(SettingsLayer.Repository))),
        InjectionCase(on, unknown, GuidanceInjection.Unknown(layers(SettingsLayer.User))),
        InjectionCase(
            unknown,
            unknown,
            GuidanceInjection.Unknown(layers(SettingsLayer.Repository, SettingsLayer.User)),
        ),
        InjectionCase(unknown, off, GuidanceInjection.Disabled(layers(SettingsLayer.User))),
        InjectionCase(off, unknown, GuidanceInjection.Disabled(layers(SettingsLayer.Repository))),
    )

private fun layers(
    first: SettingsLayer,
    vararg rest: SettingsLayer,
): NonEmptyList<SettingsLayer> = NonEmptyList(first, rest.toList())

private fun GuidanceInjectionReading.describe(): String =
    when (this) {
        is GuidanceInjectionReading.Known -> if (isEnabled) "on" else "off"
        GuidanceInjectionReading.Unknown -> "unknown"
    }

class GuidanceInjectionSpec : BehaviorSpec({
    injectionCases.forEach { case ->
        Given(
            "injection is ${case.repositoryReading.describe()} in the repository settings and " +
                "${case.userReading.describe()} in the user settings"
        ) {
            When("the settings are combined") {
                val injection = combineGuidanceInjection(case.repositoryReading, case.userReading)

                Then("it resolves to ${case.expected}") {
                    injection shouldBe case.expected
                }
            }
        }
    }
})
