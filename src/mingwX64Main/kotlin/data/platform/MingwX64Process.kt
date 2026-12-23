package data.platform

import domain.policy.isAbsolutePath
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.CREATE_ALWAYS
import platform.windows.CREATE_NO_WINDOW
import platform.windows.CREATE_UNICODE_ENVIRONMENT
import platform.windows.CloseHandle
import platform.windows.CreateFileW
import platform.windows.CreateProcessW
import platform.windows.DWORDVar
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.FILE_ATTRIBUTE_NORMAL
import platform.windows.FILE_ATTRIBUTE_TEMPORARY
import platform.windows.FILE_BEGIN
import platform.windows.FILE_FLAG_DELETE_ON_CLOSE
import platform.windows.FILE_SHARE_READ
import platform.windows.FILE_SHARE_WRITE
import platform.windows.FreeEnvironmentStringsW
import platform.windows.GENERIC_READ
import platform.windows.GENERIC_WRITE
import platform.windows.GetEnvironmentStringsW
import platform.windows.GetExitCodeProcess
import platform.windows.GetFileAttributesW
import platform.windows.GetFullPathNameW
import platform.windows.GetLastError
import platform.windows.GetTempFileNameW
import platform.windows.GetTempPathW
import platform.windows.HANDLE
import platform.windows.INFINITE
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.MAX_PATH
import platform.windows.OPEN_EXISTING
import platform.windows.PROCESS_INFORMATION
import platform.windows.ReadFile
import platform.windows.SECURITY_ATTRIBUTES
import platform.windows.STARTF_USESTDHANDLES
import platform.windows.STARTUPINFOW
import platform.windows.SetFilePointer
import platform.windows.TRUE
import platform.windows.WCHARVar
import platform.windows.WaitForSingleObject

private const val READ_BYTES = 65_536
private const val UNKNOWN_EXIT_STATUS = -1

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformRunProcess(
    arguments: List<String>,
    workingDirectory: String,
    removedEnvironmentVariables: List<String>,
): ChildProcessResult =
    memScoped {
        val environment =
            readEnvironmentEntries().filterNot { entry ->
                removedEnvironmentVariables.any { name -> entry.definesVariable(name) }
            }
        val executableName = "${arguments.first()}.exe"
        val executablePath =
            findOnPath(executableName, environment)
                ?: return ChildProcessResult.NotStarted("$executableName was not found on PATH")

        val input = openNullDevice()
        val output = openTemporaryFile()
        val errors = openTemporaryFile()
        try {
            if (input == null || output == null || errors == null) {
                ChildProcessResult.NotStarted("Could not open the standard streams of $executableName")
            } else {
                runToExit(
                    executablePath = executablePath,
                    commandLine = arguments.joinToString(" ", transform = ::quoteWindowsArgument),
                    workingDirectory = workingDirectory,
                    environment = environment,
                    streams = StandardStreams(input, output, errors),
                )
            }
        } finally {
            listOfNotNull(input, output, errors).forEach { handle -> CloseHandle(handle) }
        }
    }

@OptIn(ExperimentalForeignApi::class)
private class StandardStreams(
    val input: HANDLE,
    val output: HANDLE,
    val errors: HANDLE,
)

@OptIn(ExperimentalForeignApi::class)
private fun MemScope.runToExit(
    executablePath: String,
    commandLine: String,
    workingDirectory: String,
    environment: List<String>,
    streams: StandardStreams,
): ChildProcessResult {
    val startup =
        alloc<STARTUPINFOW>().apply {
            cb = sizeOf<STARTUPINFOW>().convert()
            dwFlags = STARTF_USESTDHANDLES.convert()
            hStdInput = streams.input
            hStdOutput = streams.output
            hStdError = streams.errors
        }
    val process = alloc<PROCESS_INFORMATION>()
    // An explicit application name keeps CreateProcessW from running a git.exe found in the current directory.
    val started =
        CreateProcessW(
            lpApplicationName = executablePath,
            lpCommandLine = commandLine.wcstr.ptr,
            lpProcessAttributes = null,
            lpThreadAttributes = null,
            bInheritHandles = TRUE,
            dwCreationFlags = (CREATE_UNICODE_ENVIRONMENT or CREATE_NO_WINDOW).convert(),
            lpEnvironment = environment.joinToString(separator = "\u0000", postfix = "\u0000").wcstr.ptr,
            lpCurrentDirectory = absolutePath(workingDirectory),
            lpStartupInfo = startup.ptr,
            lpProcessInformation = process.ptr,
        )
    if (started == 0) return ChildProcessResult.NotStarted("Windows error ${GetLastError()}")

    WaitForSingleObject(process.hProcess, INFINITE)
    val status = alloc<DWORDVar>()
    val hasStatus = GetExitCodeProcess(process.hProcess, status.ptr) != 0
    CloseHandle(process.hThread)
    CloseHandle(process.hProcess)

    return ChildProcessResult.Exited(
        status = if (hasStatus) status.value.toInt() else UNKNOWN_EXIT_STATUS,
        standardOutput = readFromStart(streams.output),
        standardError = readFromStart(streams.errors),
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun readEnvironmentEntries(): List<String> {
    val block = GetEnvironmentStringsW() ?: return emptyList()
    return try {
        val entries = mutableListOf<String>()
        var offset = 0
        while (block[offset] != 0.toUShort()) {
            val entry = checkNotNull(block + offset).toKString()
            entries += entry
            offset += entry.length + 1
        }
        entries
    } finally {
        FreeEnvironmentStringsW(block)
    }
}

/** Ignore relative PATH entries to avoid running executables from the repository. */
private fun findOnPath(
    executableName: String,
    environment: List<String>,
): String? =
    environment
        .firstOrNull { entry -> entry.definesVariable("PATH") }
        .orEmpty()
        .substringAfter('=')
        .split(';')
        .map { directory -> directory.trim('"') }
        .filter(::isAbsolutePath)
        .map { directory -> "${directory.trimEnd('\\', '/')}\\$executableName" }
        .firstOrNull(::isExistingFile)

private fun String.definesVariable(variableName: String): Boolean = startsWith("$variableName=", ignoreCase = true)

@OptIn(ExperimentalForeignApi::class)
private fun isExistingFile(path: String): Boolean {
    val attributes = GetFileAttributesW(path)
    return attributes != INVALID_FILE_ATTRIBUTES && (attributes and FILE_ATTRIBUTE_DIRECTORY.toUInt()) == 0u
}

@OptIn(ExperimentalForeignApi::class)
private fun MemScope.absolutePath(path: String): String {
    val buffer = allocArray<WCHARVar>(WINDOWS_MAX_PATH_LENGTH)
    val length = GetFullPathNameW(path, WINDOWS_MAX_PATH_LENGTH.convert(), buffer, null)
    return if (length == 0u || length >= WINDOWS_MAX_PATH_LENGTH.toUInt()) path else buffer.toKString()
}

@OptIn(ExperimentalForeignApi::class)
private fun MemScope.openNullDevice(): HANDLE? =
    openInheritable(path = "NUL", creationDisposition = OPEN_EXISTING, attributes = FILE_ATTRIBUTE_NORMAL.toUInt())

@OptIn(ExperimentalForeignApi::class)
private fun MemScope.openTemporaryFile(): HANDLE? {
    val directory = allocArray<WCHARVar>(MAX_PATH + 1)
    val directoryLength = GetTempPathW((MAX_PATH + 1).convert(), directory)
    if (directoryLength == 0u || directoryLength > MAX_PATH.toUInt()) return null

    val path = allocArray<WCHARVar>(MAX_PATH)
    if (GetTempFileNameW(directory.toKString(), "loadout", 0u, path) == 0u) return null

    return openInheritable(
        path = path.toKString(),
        creationDisposition = CREATE_ALWAYS,
        attributes = FILE_ATTRIBUTE_TEMPORARY.toUInt() or FILE_FLAG_DELETE_ON_CLOSE.toUInt(),
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun MemScope.openInheritable(
    path: String,
    creationDisposition: Int,
    attributes: UInt,
): HANDLE? {
    val inheritable =
        alloc<SECURITY_ATTRIBUTES>().apply {
            nLength = sizeOf<SECURITY_ATTRIBUTES>().convert()
            lpSecurityDescriptor = null
            bInheritHandle = TRUE
        }

    return CreateFileW(
        lpFileName = path,
        dwDesiredAccess = GENERIC_READ.toUInt() or GENERIC_WRITE.toUInt(),
        dwShareMode = FILE_SHARE_READ.toUInt() or FILE_SHARE_WRITE.toUInt(),
        lpSecurityAttributes = inheritable.ptr,
        dwCreationDisposition = creationDisposition.toUInt(),
        dwFlagsAndAttributes = attributes,
        hTemplateFile = null,
    ).takeIf { handle -> handle != INVALID_HANDLE_VALUE }
}

@OptIn(ExperimentalForeignApi::class)
private fun MemScope.readFromStart(file: HANDLE): ByteArray {
    SetFilePointer(file, 0, null, FILE_BEGIN.convert())
    val chunks = mutableListOf<ByteArray>()
    val size = alloc<DWORDVar>()
    do {
        val buffer = ByteArray(READ_BYTES)
        val succeeded =
            buffer.usePinned { pinned -> ReadFile(file, pinned.addressOf(0), READ_BYTES.convert(), size.ptr, null) }
        check(succeeded != 0) { "Could not read the output of a child process" }
        chunks += buffer.copyOf(size.value.toInt())
    } while (size.value > 0u)
    return chunks.concatenated()
}
