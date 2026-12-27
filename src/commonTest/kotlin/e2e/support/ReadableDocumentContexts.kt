package e2e.support

const val INDEXED_GUIDE_PATH = "docs/deployment.md"
const val INDEXED_GUIDE_INDEX_SECTION =
    "## Index\n\n" +
        "| Section | Use When | Prerequisites |\n" +
        "|---|---|---|\n" +
        "| [Local](#local) | Running the services on your machine. | None |\n" +
        "| [Release](#release) | Publishing a build. | [Local](#local) |\n\n"
const val INDEXED_GUIDE_LOCAL_SECTION =
    "## Local\n\nStart the services.\n\n### Ports\n\nThe API listens on port 8080.\n\n"
const val INDEXED_GUIDE_LOCAL_RANGE = "10:17"
const val INDEXED_GUIDE_CI_SECTION = "## CI\n\nEvery push runs the checks.\n\n"
const val INDEXED_GUIDE_RELEASE_SECTION = "## Release\n\nTag the commit.\n"
const val INDEXED_GUIDE_RELEASE_RANGE = "22:24"
const val INDEXED_GUIDE =
    "# Deployment\n\n" +
        INDEXED_GUIDE_INDEX_SECTION +
        INDEXED_GUIDE_LOCAL_SECTION +
        INDEXED_GUIDE_CI_SECTION +
        INDEXED_GUIDE_RELEASE_SECTION

const val OUTLINED_GUIDE_PATH = "docs/testing.md"
const val OUTLINED_GUIDE =
    "# Testing\n\n## Local\n\nRun the specs.\n\n### Examples\n\nRun one spec.\n\n## CI\n\nEvery push runs the specs.\n"

const val OUTLINED_GUIDE_OUTLINE = "1:13 # Testing\n3:10 ## Local\n7:10 ### Examples\n11:13 ## CI\n"

/** The outline of [OUTLINED_GUIDE] after [givenGuideRepeatsExamplesSection]. */
const val REPEATED_EXAMPLES_OUTLINE =
    "1:17 # Testing\n3:10 ## Local\n7:10 ### Examples\n11:17 ## CI\n15:17 ### Examples\n"
const val REPEATED_EXAMPLES_SECTION = "### Examples\n\nRun every spec.\n"
const val REPEATED_EXAMPLES_FIRST_RANGE = "7:10"
const val REPEATED_EXAMPLES_SECOND_RANGE = "15:17"

const val HEADINGLESS_NOTES_PATH = "docs/notes.md"

const val COMMITTED_BARE_REPOSITORY_PATH = "vendor/payload"
const val SEPARATE_GIT_DIRECTORY_PATH = "git-data"

const val SOURCE_FILE_PATH = "src/Main.kt"
const val SOURCE_FILE_CONTENT = "package app\n\nfun main() {\n\tprintln(\"  ready\")\n}\n"

fun E2eScenario.givenIndexedGuideExists() {
    writeWorkspaceFile(INDEXED_GUIDE_PATH, INDEXED_GUIDE)
}

fun E2eScenario.givenIndexedGuideHasSecondIndex() {
    appendToWorkspaceFile(INDEXED_GUIDE_PATH, "\n## Index\n\nSee above.\n")
}

fun E2eScenario.givenOutlinedGuideExists(path: String = OUTLINED_GUIDE_PATH) {
    writeWorkspaceFile(path, OUTLINED_GUIDE)
}

fun E2eScenario.givenGuideRepeatsExamplesSection() {
    appendToWorkspaceFile(OUTLINED_GUIDE_PATH, "\n$REPEATED_EXAMPLES_SECTION")
}

fun E2eScenario.givenGuideHasFencedIndexExample() {
    appendToWorkspaceFile(OUTLINED_GUIDE_PATH, "\n```md\n## Index\n```\n")
}

fun E2eScenario.givenGuideHasUnclosedFence() {
    appendToWorkspaceFile(OUTLINED_GUIDE_PATH, "\n```sh\n# Never closed\n")
}

fun E2eScenario.givenHeadinglessNotesExist() {
    writeWorkspaceFile(HEADINGLESS_NOTES_PATH, "Only a paragraph.\n")
}

fun E2eScenario.givenSourceFileExists(path: String = SOURCE_FILE_PATH) {
    writeWorkspaceFile(path, SOURCE_FILE_CONTENT)
}

/** Links [firstFragmentPath] and [secondFragmentPath]. */
fun E2eScenario.givenComposedInstructionsExist() {
    givenCurrentLoadoutIsSet(
        fragments = listOf(firstFragmentPath to firstFragmentContent, secondFragmentPath to secondFragmentContent)
    )
}

fun E2eScenario.givenGitRepositoryHasSeparateGitDirectory() {
    requireSetupGit("init", "--separate-git-dir", SEPARATE_GIT_DIRECTORY_PATH)
}

/** Git treats a directory with these entries as a repository, and this one names the filesystem root as its worktree. */
fun E2eScenario.givenCommittedBareRepositoryClaimsTheFilesystem() {
    writeWorkspaceFile("$COMMITTED_BARE_REPOSITORY_PATH/HEAD", "ref: refs/heads/main\n")
    writeWorkspaceFile("$COMMITTED_BARE_REPOSITORY_PATH/objects/.gitkeep", "")
    writeWorkspaceFile("$COMMITTED_BARE_REPOSITORY_PATH/refs/.gitkeep", "")
    writeWorkspaceFile(
        "$COMMITTED_BARE_REPOSITORY_PATH/config",
        "[core]\n\trepositoryformatversion = 0\n\tbare = false\n\tworktree = /\n",
    )
    commitAllFiles("add vendored payload")
}

fun E2eScenario.givenRepositoryNamesAnotherWorktree() {
    requireSetupGit("config", "core.worktree", givenDirectoryExistsOutsideWorkspace("tree"))
}

fun E2eScenario.givenSymbolicLinkExistsOutsideWorkspace(
    linkPath: String,
    targetPath: String,
) {
    val result = runExternalCommand("ln", "-s", targetPath, homePath(linkPath))
    check(result.exitCode == 0) { "Expected setup to link $linkPath to $targetPath:\n${result.output}" }
}

private fun E2eScenario.appendToWorkspaceFile(
    path: String,
    content: String,
) {
    writeWorkspaceFile(path, requireWorkspaceFile(path) + content)
}
