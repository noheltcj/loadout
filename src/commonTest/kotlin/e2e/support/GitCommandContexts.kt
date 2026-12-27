package e2e.support

import e2e.platform.setExecutable

private const val EMPTY_PATH_DIRECTORY = "path-without-git"
private const val GIT_FATAL_STATUS = 128
private const val GIT_USAGE_STATUS = 129

fun E2eScenario.givenGitCannotRun() {
    useCommandPath(givenDirectoryExistsOutsideWorkspace(EMPTY_PATH_DIRECTORY))
}

fun E2eScenario.givenGitCommandFails(subcommand: String) {
    givenGitSubcommandExits(subcommand, status = GIT_FATAL_STATUS, message = "fatal: $subcommand failed")
}

/** Answers `git hook` as Git 2.43 does. */
fun E2eScenario.givenGitDoesNotSupportNamedHooks() {
    givenGitSubcommandExits("hook", status = GIT_USAGE_STATUS, message = "error: unknown subcommand: \\`list'")
}

/** Git before 2.38 ignores `safe.bareRepository`. */
fun E2eScenario.givenGitAcceptsEveryBareRepository() {
    givenGitIsWrapped(
        wrapperDirectory = "path-with-permissive-git",
        script = """
            [ "${'$'}1 ${'$'}2" = "-c safe.bareRepository=explicit" ] && shift 2
        """.trimIndent(),
    )
}

fun E2eScenario.givenGlobalGitConfig(content: String) {
    useGlobalGitConfig(givenFileExistsOutsideWorkspace(relativePath = "global.gitconfig", content = content))
}

private fun E2eScenario.givenGitSubcommandExits(
    subcommand: String,
    status: Int,
    message: String,
) {
    givenGitIsWrapped(
        wrapperDirectory = "path-with-failing-git-$subcommand",
        script = """
            for argument in "${'$'}@"; do
              if [ "${'$'}argument" = "$subcommand" ]; then
                echo "$message" >&2
                exit $status
              fi
            done
        """.trimIndent(),
    )
}

/** Runs [script] before handing the remaining arguments to the real Git. */
private fun E2eScenario.givenGitIsWrapped(
    wrapperDirectory: String,
    script: String,
) {
    val wrapperPath =
        givenFileExistsOutsideWorkspace(
            relativePath = "$wrapperDirectory/git",
            content = "#!/bin/sh\n$script\nPATH=\${PATH#*:}\nexec git \"\$@\"\n",
        )
    setExecutable(wrapperPath)
    prependToCommandPath(homePath(wrapperDirectory))
}
