package data.platform

import data.platform.childprocess.loadout_child
import data.platform.childprocess.loadout_read
import data.platform.childprocess.loadout_start
import data.platform.childprocess.loadout_wait_for_either
import data.platform.childprocess.loadout_wait_for_exit
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CArrayPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.close
import platform.posix.strerror

private const val PIPE_READ_BYTES = 65_536

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformRunProcess(
    arguments: List<String>,
    workingDirectory: String,
    removedEnvironmentVariables: List<String>,
): ChildProcessResult =
    memScoped {
        val child = alloc<loadout_child>()
        val startError =
            loadout_start(
                workingDirectory,
                allocNullTerminatedArray(arguments),
                allocNullTerminatedArray(removedEnvironmentVariables),
                child.ptr,
            )
        if (startError != 0) {
            return ChildProcessResult.NotStarted(strerror(startError)?.toKString() ?: "Error $startError")
        }

        val standardOutput = ChildStream(child.standard_output)
        val standardError = ChildStream(child.standard_error)
        readUntilBothEnd(standardOutput, standardError)

        ChildProcessResult.Exited(
            status = loadout_wait_for_exit(child.process),
            standardOutput = standardOutput.content(),
            standardError = standardError.content(),
        )
    }

@OptIn(ExperimentalForeignApi::class)
private fun MemScope.allocNullTerminatedArray(values: List<String>): CArrayPointer<CPointerVar<ByteVar>> =
    allocArrayOf(values.map { value -> value.cstr.ptr } + null)

@OptIn(ExperimentalForeignApi::class)
private fun readUntilBothEnd(
    first: ChildStream,
    second: ChildStream,
) {
    while (first.isOpen && second.isOpen) {
        val ready = loadout_wait_for_either(first.descriptor, second.descriptor)
        if (ready == first.descriptor) first.read() else second.read()
    }
    while (first.isOpen) first.read()
    while (second.isOpen) second.read()
}

private class ChildStream(val descriptor: Int) {
    private val chunks = mutableListOf<ByteArray>()

    var isOpen = true
        private set

    @OptIn(ExperimentalForeignApi::class)
    fun read() {
        val buffer = ByteArray(PIPE_READ_BYTES)
        val size =
            buffer.usePinned { pinned -> loadout_read(descriptor, pinned.addressOf(0), buffer.size.convert()) }.toInt()
        check(size >= 0) { "Could not read the output of a child process" }

        if (size == 0) {
            close(descriptor)
            isOpen = false
        } else {
            chunks += buffer.copyOf(size)
        }
    }

    fun content(): ByteArray = chunks.concatenated()
}
