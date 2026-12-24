package domain.settings

import domain.entity.RepositorySettings
import domain.entity.error.LoadoutError
import domain.policy.FragmentsHomeReading
import domain.policy.OutputFilesReading
import domain.policy.RepositorySettingsRepair
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.SettingsLayer

sealed interface RepositorySettingsReading {
    val warnings: List<RepositorySettingsRepairWarning>
    val fragmentsHome: FragmentsHomeReading
    val outputFiles: OutputFilesReading

    /** Repairs apply in memory only. A missing file is readable and leaves every setting at its default. */
    data class Readable(val repair: RepositorySettingsRepair) : RepositorySettingsReading {
        override val warnings: List<RepositorySettingsRepairWarning.OfReadableSettings>
            get() = repair.warnings
        override val fragmentsHome: FragmentsHomeReading
            get() = repair.fragmentsHome
        override val outputFiles: OutputFilesReading
            get() = repair.outputFiles
    }

    data class Unreadable(
        val error: LoadoutError.RepairableRepositorySettingsError,
    ) : RepositorySettingsReading {
        override val warnings: List<RepositorySettingsRepairWarning>
            get() = listOf(RepositorySettingsRepairWarning.UnreadableSettingsIgnored(error))
        override val fragmentsHome: FragmentsHomeReading
            get() = FragmentsHomeReading.Unknown
        override val outputFiles: OutputFilesReading
            get() = OutputFilesReading.Unknown(validEntries = emptyList(), layerToRepair = SettingsLayer.Repository)
    }
}

val RepositorySettingsReading.readableSettings: RepositorySettings?
    get() =
        when (this) {
            is RepositorySettingsReading.Readable -> repair.settings
            is RepositorySettingsReading.Unreadable -> null
        }
