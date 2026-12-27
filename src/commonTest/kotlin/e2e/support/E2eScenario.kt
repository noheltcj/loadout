package e2e.support

import cli.Constants
import cli.createLoadoutCommand
import cli.di.ApplicationScope
import cli.di.provideFileLock
import cli.di.provideGitCommandRunner
import cli.di.withApplicationScope
import com.github.ajalt.clikt.testing.CliktCommandTestResult
import com.github.ajalt.clikt.testing.test
import data.git.GitCommandResult
import data.repository.Sha256FileDigestRepository
import data.serialization.JsonSerializer
import domain.entity.ContentDigest
import domain.entity.Loadout
import domain.entity.LoadoutMetadata
import domain.entity.LocalLoadoutState
import domain.entity.LocalLoadoutStateReading
import domain.entity.PathEntry
import domain.entity.RepositorySettings
import domain.entity.UserSettings
import domain.entity.packaging.Result
import domain.policy.GENERATED_OUTPUT_HEADER
import e2e.platform.EnvironmentOverlay
import e2e.platform.createTemporaryDirectory
import e2e.platform.currentWorkingDirectory
import e2e.platform.deleteRecursively
import e2e.platform.environmentOverlay
import e2e.platform.isExecutablePath
import e2e.platform.readEnvironmentVariable
import e2e.platform.runExternalProcess
import e2e.platform.setExecutable
import e2e.platform.withWorkingDirectoryAndEnvironment

typealias ScenarioSeed = E2eScenario.() -> Unit

infix fun ScenarioSeed.andThen(next: ScenarioSeed): ScenarioSeed =
    {
        this@andThen()
        next()
    }

data class CommandResult(
    val stdout: String,
    val stderr: String,
    val output: String,
    val exitCode: Int,
)

private sealed interface HookLoadoutBinary {
    data class Named(val pathOrName: String) : HookLoadoutBinary

    data object FoundOnPath : HookLoadoutBinary
}

class E2eScenario private constructor(
    val workspaceRoot: String,
    val homeRoot: String,
    val xdgConfigRoot: String,
) : AutoCloseable {
    private val projectRoot = currentWorkingDirectory()
    private val serializer = JsonSerializer()
    private val gitCeilingDirectories = workspaceRoot.substringBeforeLast("/", missingDelimiterValue = workspaceRoot)
    private val restrictedDirectories = mutableSetOf<String>()
    private var userConfigDirectoryVariablesAreRemoved = false
    private var globalGitConfigPath = "/dev/null"
    private var commandPath: String? = null
    private var sandboxPathPrefix = ""
    private var hookLoadoutBinary: HookLoadoutBinary = HookLoadoutBinary.Named(loadoutHelperExecutablePath())
    private var commandLockPath: String? = null

    val userSettingsPath: String = "$xdgConfigRoot/loadout/config.json"

    /** The commands that `init` told the user to run after it adopted output files. */
    var commandsSuggestedAfterAdoption: List<String> = emptyList()

    fun runCommand(
        vararg args: String,
        workingDirectory: String = workspaceRoot,
    ): CommandResult =
        whileHoldingCommandLock {
            withProcessContext(workingDirectory, commandEnvironment()) {
                withApplicationScope {
                    createLoadoutCommand(this).test(args.toList())
                }.toCommandResult()
            }
        }

    fun runGitAsLoadout(
        vararg args: String,
        workingDirectory: String = workspaceRoot,
    ): GitCommandResult =
        withProcessContext(workingDirectory, commandEnvironment()) {
            provideGitCommandRunner().run(args.toList())
        }

    /**
     * Runs an external command inside the harness sandbox.
     *
     * The harness-owned environment overlay is authoritative. Caller-provided entries are additive
     * only for keys the sandbox does not already manage.
     */
    fun runExternalCommand(
        vararg args: String,
        workingDirectory: String = workspaceRoot,
        environment: EnvironmentOverlay = environmentOverlay(),
    ): CommandResult =
        runExternalProcess(
            workingDirectory = workingDirectory,
            command = args.toList(),
            environment = environment + processEnvironment()
        ).toCommandResult()

    fun runGit(
        vararg args: String,
        workingDirectory: String = workspaceRoot,
        environment: EnvironmentOverlay = environmentOverlay(),
    ): CommandResult =
        runExternalCommand(
            "git",
            *args,
            workingDirectory = workingDirectory,
            environment = environment
        )

    fun initializeGitRepository(workingDirectory: String = workspaceRoot) {
        runGit("init", workingDirectory = workingDirectory).requireSuccess("git init")
        runGit("config", "user.name", "Loadout E2E", workingDirectory = workingDirectory)
            .requireSuccess("git config user.name")
        runGit("config", "user.email", "loadout@example.test", workingDirectory = workingDirectory)
            .requireSuccess("git config user.email")
    }

    fun commitAllFiles(
        message: String,
        workingDirectory: String = workspaceRoot,
    ) {
        runGit("add", "-A", workingDirectory = workingDirectory).requireSuccess("git add -A")
        runGit("commit", "-m", message, workingDirectory = workingDirectory).requireSuccess("git commit")
    }

    fun readGitLocalConfig(
        key: String,
        workingDirectory: String = workspaceRoot,
    ): String? {
        val result = runGit("config", "--local", "--get", key, workingDirectory = workingDirectory)
        return if (result.exitCode == 0) {
            result.stdout.trim().ifBlank { null }
        } else {
            null
        }
    }

    /** Expands untracked directories to their files. */
    fun untrackedPathsInGitStatus(workingDirectory: String = workspaceRoot): List<String> =
        pathsInGitStatus(UNTRACKED_STATUS_PREFIX, workingDirectory)

    /** Expands ignored directories to their files. */
    fun ignoredPathsInGitStatus(workingDirectory: String = workspaceRoot): List<String> =
        pathsInGitStatus(IGNORED_STATUS_PREFIX, workingDirectory)

    fun readGitExcludeFile(): String? = readWorkspaceFile(gitExcludeFilePath)

    /** Applies to every later command in the scenario. */
    fun removeUserConfigDirectoryVariables() {
        userConfigDirectoryVariablesAreRemoved = true
    }

    fun useGlobalGitConfig(path: String) {
        globalGitConfigPath = path
    }

    /**
     * Sets PATH for every later [runCommand] and [runGitAsLoadout].
     * [runGit] and [runExternalCommand] keep the PATH of the sandbox.
     */
    fun useCommandPath(path: String) {
        commandPath = path
    }

    /** Affects the same commands as [useCommandPath]. */
    fun prependToCommandPath(directory: String) {
        commandPath = "$directory:${commandPath ?: sanitizedProcessPath()}"
    }

    /** Overrides LOADOUT_BIN for Git hooks. By default they use the test build. */
    fun useLoadoutBinaryInHooks(pathOrName: String) {
        hookLoadoutBinary = HookLoadoutBinary.Named(pathOrName)
    }

    fun useLoadoutBinaryOnPathInHooks(directory: String) {
        hookLoadoutBinary = HookLoadoutBinary.FoundOnPath
        sandboxPathPrefix = "$directory:"
    }

    /** Simulates another process holding the lock at [relativePath] during subsequent [runCommand] calls. */
    fun lockDuringCommands(relativePath: String) {
        commandLockPath = workspacePath(relativePath)
    }

    fun makeDirectoryReadOnly(relativePath: String) {
        runExternalCommand("chmod", "u-w", relativePath).requireSuccess("chmod u-w $relativePath")
        restrictedDirectories += relativePath
    }

    fun makeDirectoryInaccessible(path: String) {
        runExternalCommand("chmod", "u-rwx", path).requireSuccess("chmod u-rwx $path")
        restrictedDirectories += path
    }

    fun restoreDirectoryPermissions(path: String) {
        runExternalCommand("chmod", "u+rwx", path).requireSuccess("chmod u+rwx $path")
        restrictedDirectories -= path
    }

    fun writeUserSettingsFile(content: String) {
        writeFile(userSettingsPath, content)
    }

    fun readUserSettings(): UserSettings? =
        readFile(userSettingsPath)?.let {
            serializer.deserialize(it, UserSettings.serializer()).unwrap("deserialize user settings")
        }

    fun listWorkspaceEntries(): List<String> {
        val result =
            runExternalCommand("find", ".", "-mindepth", "1", "-not", "-path", "./.git", "-not", "-path", "./.git/*")
        result.requireSuccess("find workspace entries")
        return result.stdout.lineSequence().filter(String::isNotBlank).sorted().toList()
    }

    fun readWorktreeExcludePatterns(worktreeKey: String): List<String> =
        readGitExcludeFile()
            .orEmpty()
            .lineSequence()
            .dropWhile { line -> line != worktreeExcludeSectionStartMarker(worktreeKey) }
            .drop(1)
            .takeWhile { line -> !line.startsWith(EXCLUDE_SECTION_END_PREFIX) }
            .toList()

    /** Returns absolute paths. */
    fun listHomeFiles(relativeDirectory: String): List<String> {
        val result = runExternalCommand("find", homePath(relativeDirectory), "-type", "f")
        result.requireSuccess("find home files")
        return result.stdout.lineSequence().filter(String::isNotBlank).sorted().toList()
    }

    /** Returns workspace-relative paths. */
    fun listBackupFiles(): List<String> {
        if (!pathExists(Constants.BACKUPS_DIR)) return emptyList()

        val result = runExternalCommand("find", Constants.BACKUPS_DIR, "-type", "f")
        result.requireSuccess("find backups")
        return result.stdout.lineSequence().filter(String::isNotBlank).sorted().toList()
    }

    /** Returns one `ls -l` line for each path, which includes its modification time. */
    fun listFileDetails(vararg relativePaths: String): String {
        val result = runExternalCommand("ls", "-l", *relativePaths)
        result.requireSuccess("list file details")
        return result.stdout
    }

    fun currentTimeMillis(): Long = withScope { environmentRepository.currentTimeMillis() }

    fun loadoutHelperExecutablePath(): String =
        readEnvironmentVariable(LOADOUT_E2E_HELPER_PATH_ENVIRONMENT_VARIABLE) ?: DEFAULT_LOADOUT_HELPER_PATH

    fun inspectExternalEnvironment(
        vararg keys: String,
        environment: EnvironmentOverlay = environmentOverlay(),
    ): Map<String, String> {
        val arguments = listOf(loadoutHelperExecutablePath(), HELPER_PRINT_ENVIRONMENT_COMMAND) + keys
        val result = runExternalCommand(*arguments.toTypedArray(), environment = environment)
        result.requireSuccess("inspect external environment")
        return result.stdout
            .lineSequence()
            .filter { it.isNotBlank() }
            .associate { line ->
                val delimiterIndex = line.indexOf('=')
                check(delimiterIndex >= 0) {
                    "Expected KEY=value output from helper, but received '$line'"
                }
                val key = line.substring(0, delimiterIndex)
                val value = line.substring(delimiterIndex + 1)
                key to value
            }
    }

    fun workspacePath(relativePath: String): String =
        if (relativePath.isBlank()) workspaceRoot else "$workspaceRoot/$relativePath"

    fun homePath(relativePath: String): String = if (relativePath.isBlank()) homeRoot else "$homeRoot/$relativePath"

    fun writeWorkspaceFile(
        relativePath: String,
        content: String,
    ) {
        writeFile(relativePath, content)
    }

    fun createWorkspaceDirectory(relativePath: String) {
        withScope {
            createDirectories(workspacePath(relativePath))
        }
    }

    fun deleteWorkspaceFile(relativePath: String) {
        withScope {
            if (fileQueryRepository.fileExists(relativePath)) {
                fileMutationRepository.deleteFile(relativePath).unwrap("delete workspace file '$relativePath'")
            }
        }
    }

    fun workspaceFileIsExecutable(relativePath: String): Boolean = isExecutablePath(workspacePath(relativePath))

    fun setWorkspaceFileExecutable(relativePath: String) {
        setExecutable(workspacePath(relativePath))
    }

    fun readWorkspaceFile(relativePath: String): String? = readFile(relativePath)

    fun digestWorkspaceFile(relativePath: String): ContentDigest =
        withScope {
            Sha256FileDigestRepository(fileQueryRepository).digestFile(relativePath).unwrap("digest $relativePath")
        }

    fun workspacePathIsSymbolicLink(relativePath: String): Boolean =
        withScope { fileQueryRepository.entryAt(relativePath) == Result.Success(PathEntry.SymbolicLink) }

    fun writeHomeFile(
        relativePath: String,
        content: String,
    ) {
        writeFile(homePath(relativePath), content)
    }

    fun readHomeFile(relativePath: String): String? = readFile(homePath(relativePath))

    fun pathExists(path: String): Boolean = withScope { fileQueryRepository.fileExists(path) }

    fun readLocalLoadoutState(directory: String = workspaceRoot): LocalLoadoutState =
        withScope(directory) {
            when (val reading = localLoadoutStateRepository.loadLocalState()) {
                is LocalLoadoutStateReading.Readable -> reading.state
                is LocalLoadoutStateReading.Unreadable -> error(reading.error.message)
            }
        }

    fun writeLocalLoadoutState(state: LocalLoadoutState) {
        withScope { localLoadoutStateRepository.saveLocalState(state).unwrap("save local state") }
    }

    fun readRepositorySettings(): RepositorySettings? =
        readWorkspaceFile(Constants.REPOSITORY_SETTINGS_FILE)?.let {
            serializer.deserialize(it, RepositorySettings.serializer()).unwrap("deserialize repository settings")
        }

    fun writeRepositorySettings(repositorySettings: RepositorySettings) {
        writeWorkspaceFile(
            Constants.REPOSITORY_SETTINGS_FILE,
            serializer
                .serialize(repositorySettings, RepositorySettings.serializer())
                .unwrap("serialize repository settings")
        )
    }

    fun readLoadout(name: String): Loadout? =
        readWorkspaceFile("${Constants.LOADOUTS_DIR}/$name.json")?.let {
            serializer.deserialize(it, Loadout.serializer()).unwrap("deserialize loadout '$name'")
        }

    fun listLoadoutNames(): List<String> =
        withScope {
            fileQueryRepository
                .listFiles(Constants.LOADOUTS_DIR, extension = "json")
                .unwrap("list loadouts")
                .map { path -> path.substringAfterLast('/').removeSuffix(".json") }
                .sorted()
        }

    fun seedLoadout(
        name: String,
        description: String = "",
        fragments: List<String> = emptyList(),
        createdAt: Long = 1_000L,
        updatedAt: Long = createdAt,
    ): Loadout {
        val loadout =
            Loadout(
                name = name,
                description = description,
                fragments = fragments,
                metadata = LoadoutMetadata(createdAt = createdAt, updatedAt = updatedAt)
            )

        writeWorkspaceFile(
            "${Constants.LOADOUTS_DIR}/$name.json",
            serializer.serialize(loadout, Loadout.serializer()).unwrap("serialize loadout '$name'")
        )
        return loadout
    }

    fun seedFragment(
        relativePath: String,
        content: String,
    ) {
        writeWorkspaceFile(relativePath, content)
    }

    fun readGeneratedFile(fileName: String): String? = readWorkspaceFile(fileName)

    fun readGeneratedFileFromDirectory(
        directory: String,
        fileName: String,
    ): String? = readFile("$directory/$fileName")

    override fun close() {
        restrictedDirectories.filter(::pathExists).forEach(::restoreDirectoryPermissions)
        deleteRecursively(workspaceRoot)
        deleteRecursively(homeRoot)
        deleteRecursively(xdgConfigRoot)
    }

    fun writeFile(
        path: String,
        content: String,
    ) {
        withScope {
            createDirectories(path.substringBeforeLast("/", missingDelimiterValue = ""))
            fileMutationRepository.writeFile(path, content).unwrap("write file '$path'")
        }
    }

    private fun readFile(path: String): String? =
        withScope {
            if (!fileQueryRepository.fileExists(path)) {
                null
            } else {
                fileQueryRepository.readFile(path).unwrap("read file '$path'")
            }
        }

    private fun pathsInGitStatus(
        statusPrefix: String,
        workingDirectory: String,
    ): List<String> {
        val result =
            runGit("status", "--porcelain", "--ignored", "--untracked-files=all", workingDirectory = workingDirectory)
        result.requireSuccess("git status")
        return result.stdout
            .lineSequence()
            .filter { line -> line.startsWith(statusPrefix) }
            .map { line -> line.removePrefix(statusPrefix) }
            .toList()
    }

    private fun <T> withScope(
        workingDirectory: String = workspaceRoot,
        block: ApplicationScope.() -> T,
    ): T =
        withProcessContext(workingDirectory) {
            withApplicationScope(block)
        }

    private fun <T> withProcessContext(
        workingDirectory: String = workspaceRoot,
        environment: EnvironmentOverlay = processEnvironment(),
        block: () -> T,
    ): T =
        withWorkingDirectoryAndEnvironment(
            workingDirectory = workingDirectory,
            environment = environment,
            block = block
        )

    private fun <T> whileHoldingCommandLock(block: () -> T): T {
        val lockPath = commandLockPath ?: return block()

        return provideFileLock().whileHolding(lockPath) { Result.Success(block()) }.unwrap("lock $lockPath")
    }

    private fun commandEnvironment(): EnvironmentOverlay =
        processEnvironment() + environmentOverlay {
            commandPath?.let { path -> "PATH" setTo path }
        }

    private fun processEnvironment(): EnvironmentOverlay =
        gitEnvironment() + environmentOverlay {
            if (userConfigDirectoryVariablesAreRemoved) {
                unset("HOME", "XDG_CONFIG_HOME")
            } else {
                "HOME" setTo homeRoot
                "XDG_CONFIG_HOME" setTo xdgConfigRoot
            }
            "XDG_DATA_HOME" setTo homePath(".local/share")
            "XDG_STATE_HOME" setTo homePath(".local/state")
            "XDG_CACHE_HOME" setTo homePath(".cache")
            "PATH" setTo sandboxPathPrefix + sanitizedProcessPath()
            when (val binary = hookLoadoutBinary) {
                is HookLoadoutBinary.Named -> "LOADOUT_BIN" setTo binary.pathOrName
                HookLoadoutBinary.FoundOnPath -> unset("LOADOUT_BIN")
            }
        }

    private fun gitEnvironment(): EnvironmentOverlay =
        environmentOverlay {
            unset(
                "GIT_DIR",
                "GIT_WORK_TREE",
                "GIT_IMPLICIT_WORK_TREE",
                "GIT_COMMON_DIR",
                "GIT_INDEX_FILE",
                "GIT_OBJECT_DIRECTORY",
                "GIT_ALTERNATE_OBJECT_DIRECTORIES",
                "GIT_SHALLOW_FILE",
                "GIT_GRAFT_FILE",
                "GIT_NO_REPLACE_OBJECTS",
                "GIT_REPLACE_REF_BASE",
                "GIT_PREFIX",
                "GIT_NAMESPACE",
                "GIT_CONFIG",
                "GIT_CONFIG_PARAMETERS",
                "GIT_CONFIG_COUNT",
                "GIT_TEMPLATE_DIR",
                "GIT_LITERAL_PATHSPECS",
                "GIT_GLOB_PATHSPECS",
                "GIT_NOGLOB_PATHSPECS",
                "GIT_ICASE_PATHSPECS",
                "GIT_AUTHOR_NAME",
                "GIT_AUTHOR_EMAIL",
                "GIT_COMMITTER_NAME",
                "GIT_COMMITTER_EMAIL",
            )
            "GIT_CONFIG_GLOBAL" setTo globalGitConfigPath
            "GIT_CONFIG_SYSTEM" setTo "/dev/null"
            "GIT_CONFIG_NOSYSTEM" setTo "true"
            "GIT_CEILING_DIRECTORIES" setTo gitCeilingDirectories
        }

    private fun ApplicationScope.createDirectories(path: String) {
        val normalizedPath = path.trim().trimEnd('/')
        if (normalizedPath.isBlank()) return

        val pathSegments = normalizedPath.split('/').filter { it.isNotBlank() }
        if (pathSegments.isEmpty()) return

        var currentPath = if (normalizedPath.startsWith("/")) "/" else ""

        pathSegments.forEach { segment ->
            currentPath =
                when {
                    currentPath.isEmpty() -> segment
                    currentPath == "/" -> "/$segment"
                    else -> "$currentPath/$segment"
                }

            fileMutationRepository.createDirectory(currentPath).unwrap("create directory '$currentPath'")
        }
    }

    private fun sanitizedProcessPath(): String {
        val hostPath = readEnvironmentVariable("PATH").orEmpty()
        val separator = hostPath.pathListSeparator()
        val blockedRoots =
            listOf(workspaceRoot, projectRoot)
                .map(::normalizeLexicalPath)
                .distinct()

        val sanitizedEntries =
            hostPath
                .split(separator)
                .map(String::trim)
                .filter(String::isNotEmpty)
                .filter(::isAbsolutePath)
                .map(::normalizeLexicalPath)
                .filterNot { candidate ->
                    blockedRoots.any { root -> candidate == root || candidate.startsWith("$root/") }
                }

        check(sanitizedEntries.isNotEmpty()) {
            "PATH sanitization removed all safe entries from '$hostPath'"
        }

        return sanitizedEntries.joinToString(separator.toString())
    }

    companion object {
        private const val LOADOUT_E2E_HELPER_PATH_ENVIRONMENT_VARIABLE = "LOADOUT_E2E_HELPER_PATH"
        private const val HELPER_PRINT_ENVIRONMENT_COMMAND = "__printenv__"
        private const val UNTRACKED_STATUS_PREFIX = "?? "
        private const val IGNORED_STATUS_PREFIX = "!! "
        private const val EXCLUDE_SECTION_END_PREFIX = "# <<< loadout ("
        private val DEFAULT_LOADOUT_HELPER_PATH =
            "${currentWorkingDirectory()}/scripts/e2e/${defaultLoadoutHelperFileName()}"

        fun create(): E2eScenario =
            E2eScenario(
                workspaceRoot = createTemporaryDirectory("loadout-e2e-workspace"),
                homeRoot = createTemporaryDirectory("loadout-e2e-home"),
                xdgConfigRoot = createTemporaryDirectory("loadout-e2e-xdg")
            )
    }
}

private fun String.pathListSeparator(): Char = if (contains(';')) ';' else ':'

private fun isAbsolutePath(path: String): Boolean {
    val normalized = path.replace('\\', '/')
    return normalized.startsWith("/") || windowsAbsolutePath.matches(normalized)
}

private fun normalizeLexicalPath(path: String): String {
    val normalized = path.replace('\\', '/')
    val prefix =
        when {
            normalized.startsWith("//") -> "//"
            windowsAbsolutePath.matches(normalized) -> normalized.substring(0, 2)
            normalized.startsWith("/") -> "/"
            else -> ""
        }
    val remainder =
        when {
            prefix == "//" -> normalized.removePrefix("//")
            prefix.length == 2 -> normalized.substring(2).removePrefix("/")
            prefix == "/" -> normalized.removePrefix("/")
            else -> normalized
        }

    val segments = mutableListOf<String>()
    remainder
        .split('/')
        .filter { it.isNotEmpty() && it != "." }
        .forEach { segment ->
            if (segment == "..") {
                if (segments.isNotEmpty() && segments.last() != "..") {
                    segments.removeAt(segments.lastIndex)
                } else if (prefix.isEmpty()) {
                    segments += segment
                }
            } else {
                segments += segment
            }
        }

    val joined = segments.joinToString("/")
    return when {
        prefix == "//" -> if (joined.isEmpty()) "//" else "//$joined"
        prefix.length == 2 -> if (joined.isEmpty()) "$prefix/" else "$prefix/$joined"
        prefix == "/" -> if (joined.isEmpty()) "/" else "/$joined"
        else -> joined.ifEmpty { "." }
    }
}

private val windowsAbsolutePath = Regex("^[A-Za-z]:/.*")

private fun defaultLoadoutHelperFileName(): String =
    if (isWindowsLikeHost()) {
        "loadout-e2e-helper.cmd"
    } else {
        "loadout-e2e-helper.sh"
    }

private fun isWindowsLikeHost(): Boolean =
    listOf(
        readEnvironmentVariable("OS"),
        readEnvironmentVariable("ComSpec"),
        readEnvironmentVariable("PATHEXT"),
    ).filterNotNull().any { value ->
        value.contains("windows", ignoreCase = true) ||
            value.contains("cmd.exe", ignoreCase = true) ||
            value.contains(".cmd", ignoreCase = true)
    }

/** Returns the fragment text. Fails unless exactly these parts of the injected guidance follow the header. */
fun bodyAfterGuidance(
    content: String,
    guidance: List<GuidancePart> = listOf(GuidancePart.Usage),
): String {
    val sections = content.normalizeLineEndings().split("\n\n")
    val paragraphs = sections.drop(1)
    val writtenGuidance = paragraphs.map(::guidancePartOf).takeWhile { part -> part != null }

    check(sections.first().startsWith(GENERATED_OUTPUT_HEADER)) { "Expected a generated header in:\n$content" }
    check(writtenGuidance == guidance) {
        "Expected the injected guidance $guidance after the header, but found $writtenGuidance in:\n$content"
    }

    return paragraphs.drop(guidance.size).joinToString("\n\n")
}

private fun guidancePartOf(paragraph: String): GuidancePart? =
    GuidancePart.entries.find { part -> paragraph.startsWith(part.opening) && '\n' !in paragraph }

private fun CliktCommandTestResult.toCommandResult(): CommandResult =
    CommandResult(
        stdout = stdout.normalizeLineEndings(),
        stderr = stderr.normalizeLineEndings(),
        output = output.normalizeLineEndings(),
        exitCode = statusCode,
    )

private fun e2e.platform.ExternalProcessResult.toCommandResult(): CommandResult =
    CommandResult(
        stdout = stdout.normalizeLineEndings(),
        stderr = stderr.normalizeLineEndings(),
        output =
        listOf(stdout.normalizeLineEndings(), stderr.normalizeLineEndings())
            .filter { it.isNotBlank() }
            .joinToString("\n"),
        exitCode = exitCode,
    )

private fun String.normalizeLineEndings(): String = replace("\r\n", "\n")

private fun CommandResult.requireSuccess(context: String) {
    check(exitCode == 0) {
        "$context failed with exit $exitCode:\n$output"
    }
}

private fun <T, E> Result<T, E>.unwrap(context: String): T =
    when (this) {
        is Result.Success -> value
        is Result.Error -> error("$context failed: $error")
    }
