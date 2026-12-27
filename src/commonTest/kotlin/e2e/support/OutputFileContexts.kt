package e2e.support

import cli.Constants

private const val SUBMODULE_SOURCE_DIRECTORY = "submodule-source"
private const val REGULAR_FILE_MODE = "100644"
private const val SUGGESTED_COMMAND_INDENT = "  "

/** Links the path without creating or changing the file. */
fun E2eScenario.givenAnotherLoadoutLinksFragment(fragmentPath: String) {
    seedLoadout(name = "team", fragments = listOf(fragmentPath))
}

fun E2eScenario.givenInitAdoptedOutputFiles(vararg paths: String) {
    val result = requireSetupCommand("init", *paths.flatMap { path -> listOf("--adopt", path) }.toTypedArray())
    commandsSuggestedAfterAdoption =
        result.stderr
            .lines()
            .filter { line -> line.startsWith(SUGGESTED_COMMAND_INDENT) }
            .map(String::trim)
    check(commandsSuggestedAfterAdoption.isNotEmpty()) {
        "Expected init to suggest commands after it adopted ${paths.joinToString()}:\n${result.output}"
    }
}

fun E2eScenario.givenGitIndexUsesVersion4() {
    requireSetupGit("update-index", "--index-version", "4")
}

/** Set the capitalization directly in Git's index, independent of the filesystem. */
fun E2eScenario.givenGitIndexContains(path: String) {
    val blob = requireSetupGit("rev-parse", "HEAD:README.md").stdout.trim()
    requireSetupGit("update-index", "--add", "--cacheinfo", "$REGULAR_FILE_MODE,$blob,$path")
}

fun E2eScenario.givenSubmoduleExists(path: String) {
    writeHomeFile("$SUBMODULE_SOURCE_DIRECTORY/README.md", "# Library\n")
    val sourcePath = homePath(SUBMODULE_SOURCE_DIRECTORY)
    initializeGitRepository(workingDirectory = sourcePath)
    commitAllFiles("initial commit", workingDirectory = sourcePath)
    requireSetupGit("-c", "protocol.file.allow=always", "submodule", "add", sourcePath, path)
}

/** Keeps the files at [outsidePath], so reads through the link still find them. */
fun E2eScenario.givenDirectoryWasReplacedWithLink(
    directory: String,
    outsidePath: String,
) {
    val result = runExternalCommand("mv", workspacePath(directory), homePath(outsidePath))
    check(result.exitCode == 0) { "Expected setup to move $directory to $outsidePath:\n${result.output}" }
    givenSymbolicLinkExists(directory, homePath(outsidePath))
}

fun E2eScenario.givenLoadoutDefinitionIsUnreadable(name: String) {
    writeWorkspaceFile("${Constants.LOADOUTS_DIR}/$name.json", "{ this is not json")
}

fun E2eScenario.givenLoadoutFileHoldsName(
    name: String,
    heldName: String,
) {
    val definition = requireWorkspaceFile("${Constants.LOADOUTS_DIR}/$name.json")
    val renamedDefinition = definition.replace("\"$name\"", "\"$heldName\"")
    check(renamedDefinition != definition) { "Expected '$name' to hold its own name, but it was:\n$definition" }
    writeWorkspaceFile("${Constants.LOADOUTS_DIR}/$name.json", renamedDefinition)
}

fun E2eScenario.givenLoadoutDefinitionIsDanglingLink(name: String) {
    givenSymbolicLinkExists("${Constants.LOADOUTS_DIR}/$name.json", homePath("missing/$name.json"))
}
