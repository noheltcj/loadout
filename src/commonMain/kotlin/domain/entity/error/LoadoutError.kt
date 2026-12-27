package domain.entity.error

import domain.entity.packaging.NonEmptyList
import domain.policy.RepositorySettingsRepairWarning
import domain.policy.SettingsLayer
import domain.policy.UserSettingsRepairWarning
import kotlinx.serialization.SerializationException

sealed interface LoadoutError {
    val message: String
    val cause: Throwable? get() = null

    data class ConfigurationError(
        override val message: String,
        override val cause: Throwable? = null,
    ) : LoadoutError

    data class RepairableRepositorySettingsError(
        override val message: String,
        override val cause: Throwable? = null,
    ) : LoadoutError

    data class UnreadableLocalState(
        val path: String,
        override val cause: Throwable? = null,
    ) : LoadoutError {
        override val message: String = "Could not read the local state in $path"
    }

    data class UnreadableUserSettings(
        val path: String,
        override val cause: Throwable? = null,
    ) : LoadoutError {
        override val message: String = "Could not read the user settings in $path"
    }

    data class UserConfigDirectoryNotFound(val environmentVariables: List<String>) : LoadoutError {
        override val message: String =
            "Cannot find a directory for user settings. " +
                "Set ${environmentVariables.joinToString(" or ")} to an absolute path."
    }

    data class LoadoutNotFound(val name: String) : LoadoutError {
        override val message: String = "Loadout '$name' not found"
    }

    data class LoadoutAlreadyExists(val name: String) : LoadoutError {
        override val message: String = "Loadout '$name' already exists"
    }

    data class FragmentNotFound(val path: String) : LoadoutError {
        override val message: String = "Fragment not found: $path"
    }

    data class FragmentNotInLoadout(val path: String, val loadoutName: String) : LoadoutError {
        override val message: String = "Fragment '$path' is not in loadout '$loadoutName'"
    }

    data class FragmentAlreadyInLoadout(val path: String, val loadoutName: String) : LoadoutError {
        override val message: String = "Fragment '$path' is already in loadout '$loadoutName'"
    }

    data class InvalidFragment(
        val path: String,
        override val cause: Throwable? = null,
    ) : LoadoutError {
        override val message: String = "Invalid fragment: $path"
    }

    data class InvalidFragmentSource(
        val source: String,
        val reason: String,
        override val cause: Throwable? = null,
    ) : LoadoutError {
        override val message: String = "Invalid fragment source '$source': $reason"
    }

    data class UntrustedFragmentSourceHost(val host: String) : LoadoutError {
        override val message: String = "Fragment source host '$host' is not trusted"
    }

    data class FragmentCopyTooLarge(
        val maximumBytes: Int,
    ) : LoadoutError {
        override val message: String = "Fragment exceeds the configured copy limit of $maximumBytes bytes"
    }

    data class FragmentDestinationAlreadyExists(val path: String) : LoadoutError {
        override val message: String = "Fragment destination already exists: $path (use --force to replace it)"
    }

    data class FileSystemError(
        override val message: String,
        override val cause: Throwable? = null,
    ) : LoadoutError

    data class InvalidUtf8(val path: String) : LoadoutError {
        override val message: String = "$path is not valid UTF-8"
    }

    data class UnresolvableSymbolicLink(val path: String) : LoadoutError {
        override val message: String = "$path is a symbolic link that Loadout cannot follow"
    }

    data class FileInUse(val path: String) : LoadoutError {
        override val message: String = "Another process is using $path"
    }

    data class MalformedGitExcludeSections(
        val path: String,
        val problem: String,
    ) : LoadoutError {
        override val message: String = "Loadout's sections in $path are malformed: $problem"
    }

    data class OutputFileChanged(val path: String) : LoadoutError {
        override val message: String = "$path changed after Loadout inspected it"
    }

    data class GitNotStarted(val reason: String) : LoadoutError {
        override val message: String = "Could not start Git: $reason"
    }

    data class GitCommandFailed(
        val command: String,
        val detail: String,
    ) : LoadoutError {
        override val message: String = "'$command' failed: $detail"
    }

    data class UntrustedRepositoryRoot(val root: String) : LoadoutError {
        override val message: String =
            "Git reports $root as the root of this repository, but it is not the closest directory with a .git entry"
    }

    /**
     * Warnings explain why a configured path may be missing from the output list.
     * If Loadout can't determine the list, [layerToRepair] identifies the settings to fix.
     */
    data class AdoptionsRejected(
        val rejections: NonEmptyList<AdoptionRejection>,
        val repositorySettingsWarnings: List<RepositorySettingsRepairWarning>,
        val userSettingsWarnings: List<UserSettingsRepairWarning>,
        val layerToRepair: SettingsLayer?,
    ) : LoadoutError {
        override val message: String = rejections.toList().joinToString("\n", transform = AdoptionRejection::describe)
    }

    data class SerializationError(
        override val message: String,
        override val cause: SerializationException,
    ) : LoadoutError

    data class ValidationError(
        val field: String,
        val validationMessage: String,
    ) : LoadoutError {
        override val message: String = "Validation error in '$field': $validationMessage"
    }
}

sealed interface AdoptionRejection {
    val path: String

    data class NotAnOutputFile(override val path: String) : AdoptionRejection

    data class TrackedByGit(override val path: String) : AdoptionRejection

    data class Absent(override val path: String) : AdoptionRejection

    data class AlreadyManaged(override val path: String) : AdoptionRejection

    data class NoLoadoutToActivate(override val path: String) : AdoptionRejection
}

private fun AdoptionRejection.describe(): String =
    when (this) {
        is AdoptionRejection.NotAnOutputFile -> "Cannot adopt $path because it is not an output file"
        is AdoptionRejection.TrackedByGit -> "Cannot adopt $path because Git tracks it"
        is AdoptionRejection.Absent -> "Cannot adopt $path because it does not exist"
        is AdoptionRejection.AlreadyManaged -> "Cannot adopt $path because Loadout already manages it"
        is AdoptionRejection.NoLoadoutToActivate -> "Cannot adopt $path because no loadout is active"
    }
