package domain.settings

import domain.entity.UserSettingsFile

/** Both layers from one read. Every value that combines them derives from the same instance. */
data class EffectiveSettings(
    val repositorySettings: RepositorySettingsReading,
    val userSettings: UserSettingsFile,
)
