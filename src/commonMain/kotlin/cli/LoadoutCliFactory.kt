package cli

import cli.commands.ConfigCommand
import cli.commands.CopyFragmentCommand
import cli.commands.CreateCommand
import cli.commands.FragmentCommand
import cli.commands.InitCommand
import cli.commands.LinkCommand
import cli.commands.ListCommand
import cli.commands.RemoveCommand
import cli.commands.RemovedCommand
import cli.commands.ReplacementCommand
import cli.commands.SyncCommand
import cli.commands.UnlinkCommand
import cli.commands.UseCommand
import cli.commands.read.ReadCommand
import cli.di.ApplicationScope
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.subcommands

fun createLoadoutCommand(applicationScope: ApplicationScope): CliktCommand =
    LoadoutCli(
        resolveEffectiveSettings = applicationScope.resolveEffectiveSettings,
        readCurrentLoadoutStatus = applicationScope.readCurrentLoadoutStatus,
        checkLoadoutSync = applicationScope.checkLoadoutSync
    ).subcommands(
        InitCommand(
            initializeLoadoutProject = applicationScope.initializeLoadoutProject
        ),
        FragmentCommand().subcommands(
            CopyFragmentCommand(copyFragment = applicationScope.copyFragment),
            LinkCommand(linkFragmentToLoadout = applicationScope.linkFragmentToLoadout),
            UnlinkCommand(unlinkFragmentFromLoadout = applicationScope.unlinkFragmentFromLoadout),
        ),
        ListCommand(
            listLoadouts = applicationScope.listLoadouts
        ),
        CreateCommand(
            createLoadout = applicationScope.createLoadout
        ),
        UseCommand(
            useLoadout = applicationScope.useLoadout
        ),
        SyncCommand(
            syncLoadout = applicationScope.syncLoadout
        ),
        RemovedCommand(name = "add", replacement = ReplacementCommand.FragmentLink),
        RemovedCommand(name = "link", replacement = ReplacementCommand.FragmentLink),
        RemovedCommand(name = "unlink", replacement = ReplacementCommand.FragmentUnlink),
        RemoveCommand(
            removeLoadout = applicationScope.removeLoadout
        ),
        ConfigCommand(
            resolveEffectiveSettings = applicationScope.resolveEffectiveSettings,
            updateRepositorySettings = applicationScope.updateRepositorySettings,
            ignoreFragmentsHomes = applicationScope.ignoreFragmentsHomes,
            resolveOutputFiles = applicationScope.resolveOutputFiles,
            getUserSettings = applicationScope.getUserSettings,
            updateUserSettings = applicationScope.updateUserSettings
        ),
        ReadCommand(readText = applicationScope.readText)
    )
