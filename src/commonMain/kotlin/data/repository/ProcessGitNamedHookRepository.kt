package data.repository

import data.git.GitCommandResult
import data.git.GitCommandRunner
import data.git.requireOutput
import domain.entity.GitConfigScope
import domain.entity.GitHookDefinition
import domain.entity.GitHookEvent
import domain.entity.GitHookSetting
import domain.entity.NamedHookSupport
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.repository.GitNamedHookRepository

private const val PROBE_NAME = "loadout-probe"
private const val FATAL_STATUS = 128
private const val NO_CONFIG_VALUE_STATUS = 1
private const val NO_HOOKS_STATUS = 1

class ProcessGitNamedHookRepository(private val gitCommandRunner: GitCommandRunner) : GitNamedHookRepository {
    /** Before Git 2.54, the exit code for the unsupported `git hook list` varied by version. */
    override fun detectSupport(): Result<NamedHookSupport, LoadoutError> {
        val probe =
            listOf(
                "-c",
                "hook.$PROBE_NAME.command=true",
                "-c",
                "hook.$PROBE_NAME.event=${GitHookEvent.PostCheckout.eventName}",
            ) + listHooks(GitHookEvent.PostCheckout)

        return when (val result = gitCommandRunner.run(probe)) {
            is GitCommandResult.NotStarted -> Result.Error(LoadoutError.GitNotStarted(result.reason))
            is GitCommandResult.Exited ->
                when {
                    result.status == FATAL_STATUS ->
                        Result.Error(LoadoutError.GitCommandFailed("git hook list", result.standardError.trim()))

                    result.status == 0 && result.standardOutput.lines().any { it.endsWith("\t$PROBE_NAME") } ->
                        Result.Success(NamedHookSupport.Supported)

                    else -> Result.Success(NamedHookSupport.Unsupported)
                }
        }
    }

    override fun findDisablingScope(event: GitHookEvent): Result<GitConfigScope?, LoadoutError> =
        gitCommandRunner
            .requireOutput(
                arguments =
                listOf("config", "--show-scope", "--type=bool", "--get", "hook.${event.registrationName}.enabled"),
                successStatuses = setOf(0, NO_CONFIG_VALUE_STATUS),
            ).flatMap { output ->
                val fields = output.trim().split('\t')
                if (fields.last() == "false") parseScope(fields.first()) else Result.Success(null)
            }

    override fun findDefinitions(event: GitHookEvent): Result<List<GitHookDefinition>, LoadoutError> =
        gitCommandRunner
            .requireOutput(
                arguments =
                listOf(
                    "config",
                    "--null",
                    "--show-scope",
                    "--get-regexp",
                    "^hook\\.${event.registrationName}\\.",
                ),
                successStatuses = setOf(0, NO_CONFIG_VALUE_STATUS),
            ).flatMap(::parseDefinitions)

    override fun saveSetting(
        event: GitHookEvent,
        setting: GitHookSetting,
        value: String,
    ): Result<Unit, LoadoutError> =
        gitCommandRunner
            .requireOutput(
                listOf("config", "--local", "--replace-all", "hook.${event.registrationName}.${setting.key}", value)
            ).map { Unit }

    override fun isRegistered(event: GitHookEvent): Result<Boolean, LoadoutError> =
        gitCommandRunner
            .requireOutput(listHooks(event), successStatuses = setOf(0, NO_HOOKS_STATUS))
            .map { output -> "${GitConfigScope.Local.scopeName}\t${event.registrationName}" in output.lines() }
}

private fun listHooks(event: GitHookEvent): List<String> = listOf("hook", "list", "--show-scope", event.eventName)

/** Each record is a scope, a null character, a key, a line feed, a value and another null character. */
private fun parseDefinitions(output: String): Result<List<GitHookDefinition>, LoadoutError> =
    output
        .split('\u0000')
        .chunked(2)
        .filter { fields -> fields.size == 2 }
        .mapNotNull { (scopeName, entry) ->
            val key = entry.substringBefore('\n').substringAfterLast('.')

            GitHookSetting.entries
                .firstOrNull { setting -> setting.key == key }
                ?.let { setting -> Triple(scopeName, setting, entry.substringAfter('\n', "")) }
        }
        .mapResults { (scopeName, setting, value) ->
            parseScope(scopeName).map { scope -> GitHookDefinition(scope, setting, value) }
        }

private fun parseScope(scopeName: String): Result<GitConfigScope, LoadoutError> =
    GitConfigScope.entries
        .firstOrNull { scope -> scope.scopeName == scopeName }
        ?.let { scope -> Result.Success(scope) }
        ?: Result.Error(LoadoutError.ConfigurationError("Git reported an unknown configuration scope '$scopeName'"))
