package data.git

interface GitCommandRunner {
    fun run(
        arguments: List<String>,
        workingDirectory: String = ".",
    ): GitCommandResult
}

sealed interface GitCommandResult {
    data class Exited(
        val status: Int,
        val standardOutput: String,
        val standardError: String,
    ) : GitCommandResult

    data class NotStarted(val reason: String) : GitCommandResult
}
