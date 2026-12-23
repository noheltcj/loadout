package data.platform

internal sealed interface ChildProcessResult {
    class Exited(
        val status: Int,
        val standardOutput: ByteArray,
        val standardError: ByteArray,
    ) : ChildProcessResult

    data class NotStarted(val reason: String) : ChildProcessResult
}

internal expect fun platformRunProcess(
    arguments: List<String>,
    workingDirectory: String,
    removedEnvironmentVariables: List<String>,
): ChildProcessResult

internal fun List<ByteArray>.concatenated(): ByteArray {
    val content = ByteArray(sumOf(ByteArray::size))
    fold(0) { offset, chunk ->
        chunk.copyInto(content, offset)
        offset + chunk.size
    }
    return content
}
