package domain.usecase

import domain.entity.GitHookScript
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.repository.GitHooksRepository

data class RegisterGitHooksInput(
    val hooksDirectoryPath: String,
    val managedHooksDirectoryPath: String,
    val managedScripts: List<GitHookScript>,
)

class RegisterGitHooksUseCase(
    private val gitHooksRepository: GitHooksRepository,
) {
    operator fun invoke(input: RegisterGitHooksInput): Result<Unit, LoadoutError> =
        gitHooksRepository.resolveDirectoryPath(input.hooksDirectoryPath).flatMap { hooksDirectoryPath ->
            gitHooksRepository.resolveDirectoryPath(
                input.managedHooksDirectoryPath
            ).flatMap { managedHooksDirectoryPath ->
                // Git already invokes the managed scripts when its hooks directory is their directory.
                if (hooksDirectoryPath == managedHooksDirectoryPath) {
                    Result.Success(Unit)
                } else {
                    registerMissingReferences(hooksDirectoryPath, input.managedScripts)
                }
            }
        }

    private fun registerMissingReferences(
        hooksDirectoryPath: String,
        managedScripts: List<GitHookScript>,
    ): Result<Unit, LoadoutError> =
        gitHooksRepository.loadScripts(hooksDirectoryPath)
            .flatMap { registeredScripts ->
                val scriptsByPath = registeredScripts.associateBy(GitHookScript::path)
                managedScripts.mapResults { managedScript ->
                    val reference = hookReference(managedScript.path)
                    if (registeredScripts.any { script ->
                            script.content.lineSequence().any { it.trim() == reference }
                        }
                    ) {
                        Result.Success(null)
                    } else {
                        val path = "$hooksDirectoryPath/${managedScript.path.substringAfterLast('/')}"
                        val script = scriptsByPath[path] ?: GitHookScript(path, "")
                        addReference(script, reference)
                    }
                }
            }
            // Plan every edit before saving any, so an unsupported hook leaves registered scripts unchanged.
            .flatMap { registrations -> registrations.filterNotNull().mapResults(gitHooksRepository::saveScript) }
            .map { Unit }

    private fun addReference(
        script: GitHookScript,
        reference: String,
    ): Result<GitHookScript, LoadoutError> {
        if (!script.content.startsWith("#!")) {
            return Result.Success(script.copy(content = "#!/bin/sh\n$reference\n${script.content}"))
        }

        val interpreter = script.content.substringBefore('\n')
        if (!SHELL_INTERPRETER.matches(interpreter)) {
            return Result.Error(
                LoadoutError.ConfigurationError(
                    "Cannot add a Loadout reference to ${script.path} because it is not a shell script. " +
                        "Integrate $reference into the hook's dispatcher and run 'loadout init' again."
                )
            )
        }

        // An existing `exit` or `exec` must not bypass the reference.
        val body = script.content.substringAfter('\n', missingDelimiterValue = "")
        return Result.Success(script.copy(content = "$interpreter\n$reference\n$body"))
    }
}

private val SHELL_INTERPRETER =
    Regex("""#!\s*(?:\S*/(?:sh|bash|dash|ksh|zsh)|\S*/env\s+(?:-S\s+)?(?:sh|bash|dash|ksh|zsh))(?:\s.*)?""")

private fun hookReference(path: String): String {
    val quotedPath = "'${path.replace("'", "'\"'\"'")}'"
    return "if [ -x $quotedPath ]; then $quotedPath \"\$@\" || :; fi # Loadout hook"
}
