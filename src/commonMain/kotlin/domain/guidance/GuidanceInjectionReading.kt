package domain.guidance

import domain.entity.UserSettingsFile
import domain.entity.settingsOrDefaults
import domain.settings.RepositorySettingsReading

sealed interface GuidanceInjectionReading {
    data class Known(val isEnabled: Boolean) : GuidanceInjectionReading

    /** The unreadable settings may have turned guidance off. */
    data object Unknown : GuidanceInjectionReading
}

val RepositorySettingsReading.guidanceInjection: GuidanceInjectionReading
    get() =
        when (this) {
            is RepositorySettingsReading.Readable -> GuidanceInjectionReading.Known(repair.settings.injectGuidance)
            is RepositorySettingsReading.Unreadable -> GuidanceInjectionReading.Unknown
        }

val UserSettingsFile.guidanceInjection: GuidanceInjectionReading
    get() =
        when (this) {
            is UserSettingsFile.Unreadable -> GuidanceInjectionReading.Unknown
            is UserSettingsFile.Present,
            is UserSettingsFile.Absent,
            is UserSettingsFile.Unlocatable,
            -> GuidanceInjectionReading.Known(settingsOrDefaults.injectGuidance)
        }
