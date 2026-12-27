package e2e.support

import cli.Constants
import e2e.platform.setExecutable
import io.kotest.matchers.shouldBe

const val GIT_CONFIG_FILE_PATH = ".git/config"
const val GIT_CONFIG_LOCK_PATH = ".git/config.lock"
const val POST_CHECKOUT_REGISTRATION_NAME = "loadout-post-checkout"
const val POST_MERGE_REGISTRATION_NAME = "loadout-post-merge"
const val POST_CHECKOUT_MANUAL_CALL =
    "if [ -x $postCheckoutHookPath ]; then $postCheckoutHookPath \"\$@\" || :; fi"
const val POST_MERGE_MANUAL_CALL = "if [ -x $postMergeHookPath ]; then $postMergeHookPath \"\$@\" || :; fi"

const val CHECKOUT_ARGUMENTS_PATH = "checkout-arguments.txt"
const val EXISTING_CHECKOUT_HOOK_CONTENT = "#!/bin/sh\nprintf '%s\\n' \"\$@\" > $CHECKOUT_ARGUMENTS_PATH\n"

private const val GIT_NO_HOOKS_STATUS = 1

fun E2eScenario.givenHookScriptExists(
    path: String,
    content: String = EXISTING_CHECKOUT_HOOK_CONTENT,
) {
    writeWorkspaceFile(path, content)
    setWorkspaceFileExecutable(path)
}

fun E2eScenario.givenGitHooksPathIs(path: String) {
    requireSetupGit("config", "core.hooksPath", path)
}

fun E2eScenario.givenLocalGitHookIsDefined(
    registrationName: String,
    command: String,
    event: String,
) {
    requireSetupGit("config", "--local", "hook.$registrationName.command", command)
    requireSetupGit("config", "--local", "hook.$registrationName.event", event)
}

fun E2eScenario.givenGitHookIsEnabledLocally(
    registrationName: String,
    enabled: Boolean,
) {
    requireSetupGit("config", "--local", "hook.$registrationName.enabled", enabled.toString())
}

fun E2eScenario.givenLocalGitHookWasRemoved(registrationName: String) {
    requireSetupGit("config", "--local", "--remove-section", "hook.$registrationName")
}

/** Simulate a registration interrupted after Git saved the command. */
fun E2eScenario.givenLocalGitHookHasNoEvent(registrationName: String) {
    requireSetupGit("config", "--local", "--unset-all", "hook.$registrationName.event")
}

/** Git refuses to change the config while this file exists. */
fun E2eScenario.givenGitConfigIsLocked() {
    writeWorkspaceFile(GIT_CONFIG_LOCK_PATH, "")
}

fun E2eScenario.givenGitConfigIsUnlocked() {
    deleteWorkspaceFile(GIT_CONFIG_LOCK_PATH)
}

fun E2eScenario.givenInitCouldNotRegisterGitHooks(vararg command: String) {
    val result = runCommand(*command)
    check(result.exitCode == 1 && "Could not register the post-checkout hook" in result.stderr) {
        "Expected setup command '${command.joinToString(" ")}' to fail to register the hooks, " +
            "but got exit ${result.exitCode}:\n${result.output}"
    }
}

/** Commit only the loadout. If the output file reappears after checkout, sync must have generated it. */
fun E2eScenario.givenOutputFileIsMissingAfterCommit(path: String = claudeFilePath) {
    commitAllFiles("initialize loadout")
    deleteWorkspaceFile(path)
}

fun E2eScenario.givenLoadoutBinaryIsMissing(path: String) {
    useLoadoutBinaryInHooks(path)
}

fun E2eScenario.givenLoadoutBinaryIsOnlyOnThePath() {
    val directory = "path-with-loadout"
    givenLoadoutBinaryIsInstalledInHome("$directory/loadout")
    useLoadoutBinaryOnPathInHooks(homePath(directory))
}

/** Use a different name so the hook can't pick up an installed copy of `loadout`. */
fun E2eScenario.givenLoadoutBinaryIsOnlyInHomeLocalBin() {
    val name = "loadout-under-test"
    givenLoadoutBinaryIsInstalledInHome(".local/bin/$name")
    useLoadoutBinaryInHooks(name)
}

private fun E2eScenario.givenLoadoutBinaryIsInstalledInHome(relativePath: String) {
    setExecutable(
        givenFileExistsOutsideWorkspace(
            relativePath = relativePath,
            content = "#!/bin/sh\nexec \"${loadoutHelperExecutablePath()}\" \"\$@\"\n",
        )
    )
}

/** Returns to the starting branch, so the fragment keeps its content there. */
fun E2eScenario.givenBranchChangesFragment(
    branch: String,
    fragmentPath: String,
    content: String,
) {
    requireSetupGit("switch", "-c", branch)
    seedFragment(fragmentPath, content)
    commitAllFiles("change $fragmentPath")
    requireSetupGit("switch", "-")
}

fun E2eScenario.freshClonePath(): String = homePath("fresh-clone")

fun E2eScenario.givenRepositoryWasCloned() {
    requireSetupGit("clone", workspaceRoot, freshClonePath())
}

fun E2eScenario.shouldListLocalGitHook(
    event: String,
    registrationName: String,
    workingDirectory: String = workspaceRoot,
) {
    listGitHooks(event, workingDirectory).filter { hook -> registrationName in hook } shouldBe
        listOf("local\t$registrationName")
}

fun E2eScenario.shouldListNoLoadoutGitHook(event: String) {
    listGitHooks(event).filter { hook -> "loadout" in hook } shouldBe emptyList()
}

fun E2eScenario.shouldHaveNoHookLaunchers() {
    pathExists(workspacePath(Constants.HOOKS_DIR)) shouldBe false
}

private fun E2eScenario.listGitHooks(
    event: String,
    workingDirectory: String = workspaceRoot,
): List<String> {
    val result = runGit("hook", "list", "--show-scope", event, workingDirectory = workingDirectory)
    check(result.exitCode in setOf(0, GIT_NO_HOOKS_STATUS)) {
        "Expected git to list the $event hooks, but got exit ${result.exitCode}:\n${result.output}"
    }
    return result.stdout.lines().filter(String::isNotBlank)
}
