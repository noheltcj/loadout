package cli.commands.extension

import com.github.ajalt.clikt.core.CliktCommand
import domain.entity.CreationCause
import domain.entity.DroppedOutputAction
import domain.entity.OutputActions
import domain.entity.OutputPlan
import domain.entity.PendingCleanup
import domain.entity.RequestedOutputAction
import domain.policy.OutputFilePath
import domain.policy.SettingsLayer

fun CliktCommand.echoNextSyncWarnings(
    plan: OutputPlan,
    unreadableSettingsLayers: List<SettingsLayer>,
) {
    val actions = plan.actionsForNextSync
    val outputChanged = actions.requested.any { action -> action is RequestedOutputAction.Replace }
    val warnings =
        listOfNotNull(
            "The active loadout's output has changed since the last sync.".takeIf { outputChanged },
            actions.describeOutputFilesChange(),
        ) + actions.describeMissingFiles() + plan.describeConflicts() + actions.describeReleases()
    val deferredRemovals = actions.dropped.filterIsInstance<DroppedOutputAction.DeferRemoval>()
    if (warnings.isEmpty() && deferredRemovals.isEmpty()) return

    echo("", err = true)
    warnings.forEach { warning -> echo("Warning: $warning", err = true) }
    deferredRemovals.forEach { action -> echoPendingCleanup(PendingCleanup(action.path, action.error)) }

    val syncCommand =
        if (unreadableSettingsLayers.isEmpty()) {
            "Run 'loadout sync'"
        } else {
            "Fix ${unreadableSettingsLayers.describe()}, then run 'loadout sync'"
        }

    when {
        plan is OutputPlan.Blocked -> echo("$syncCommand to see how to resolve this.", err = true)
        outputChanged -> echo("$syncCommand and restart your agent.", err = true)
        warnings.isNotEmpty() -> echo("$syncCommand to apply.", err = true)
    }
}

private val OutputPlan.actionsForNextSync: OutputActions
    get() =
        when (this) {
            is OutputPlan.Ready -> actions
            is OutputPlan.Blocked -> withheldActions
        }

private fun OutputPlan.describeConflicts(): List<String> =
    when (this) {
        is OutputPlan.Ready -> emptyList()
        is OutputPlan.Blocked ->
            conflicts.toList().map { conflict ->
                "${conflict.path.value} is in conflict: ${conflict.reason.describe()}."
            }
    }

private fun OutputActions.describeOutputFilesChange(): String? {
    val addedFiles = createdFiles(CreationCause.NewlyRequested)
    val removedFiles = dropped.filterIsInstance<DroppedOutputAction.Remove>().map(DroppedOutputAction.Remove::path)
    val changes =
        listOfNotNull(
            addedFiles.takeIf { it.isNotEmpty() }?.let { "adds ${it.describe()}" },
            removedFiles.takeIf { it.isNotEmpty() }?.let { "removes ${it.describe()}" },
        )

    return changes.takeIf { it.isNotEmpty() }?.let { "Your output files are out of date (${it.joinToString("; ")})." }
}

private fun OutputActions.describeMissingFiles(): List<String> =
    createdFiles(CreationCause.MissingFromDisk).map { path -> "${path.value} is missing." }

private fun OutputActions.describeReleases(): List<String> =
    releases.map { release ->
        "The next successful sync keeps ${release.path.value} and stops managing it: ${release.reason.describe()}."
    }

private fun OutputActions.createdFiles(cause: CreationCause): List<OutputFilePath> =
    requested
        .filterIsInstance<RequestedOutputAction.Create>()
        .filter { action -> action.cause == cause }
        .map(RequestedOutputAction.Create::path)
