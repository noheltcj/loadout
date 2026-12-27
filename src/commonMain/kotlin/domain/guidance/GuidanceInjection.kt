package domain.guidance

import domain.entity.packaging.NonEmptyList
import domain.entity.packaging.toNonEmptyListOrNull
import domain.policy.SettingsLayer
import domain.settings.EffectiveSettings

sealed interface GuidanceInjection {
    data object Enabled : GuidanceInjection

    data class Disabled(val disabledBy: NonEmptyList<SettingsLayer>) : GuidanceInjection

    data class Unknown(val unreadableLayers: NonEmptyList<SettingsLayer>) : GuidanceInjection
}

val EffectiveSettings.guidanceInjection: GuidanceInjection
    get() =
        combineGuidanceInjection(
            repositoryReading = repositorySettings.guidanceInjection,
            userReading = userSettings.guidanceInjection,
        )

/** Turning guidance off in either layer wins, even if the other layer is unreadable. */
fun combineGuidanceInjection(
    repositoryReading: GuidanceInjectionReading,
    userReading: GuidanceInjectionReading,
): GuidanceInjection {
    val readings = mapOf(SettingsLayer.Repository to repositoryReading, SettingsLayer.User to userReading)

    fun layersReading(reading: GuidanceInjectionReading): NonEmptyList<SettingsLayer>? =
        readings.filterValues { layerReading -> layerReading == reading }.keys.toList().toNonEmptyListOrNull()

    return layersReading(GuidanceInjectionReading.Known(isEnabled = false))?.let(GuidanceInjection::Disabled)
        ?: layersReading(GuidanceInjectionReading.Unknown)?.let(GuidanceInjection::Unknown)
        ?: GuidanceInjection.Enabled
}
