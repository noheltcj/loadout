package data.repository

import domain.entity.GitRepositoryLayout
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileQueryRepository
import domain.repository.GitConfigRepository

private const val CONFIG_FILE = "config"

/** Git reads config from the common directory, so every worktree of a repository shares one hooks path. */
class FileBasedGitConfigRepository(
    private val fileQueryRepository: FileQueryRepository,
) : GitConfigRepository {
    override fun readHooksPath(layout: GitRepositoryLayout.Worktree): Result<String?, LoadoutError> =
        fileQueryRepository
            .readFile(layout.configFilePath)
            .map { content -> parseConfiguredHooksPath(content) }

    private fun parseConfiguredHooksPath(configContent: String): String? =
        configContent
            .lineSequence()
            .fold(GitConfigHooksPathParseState()) { state, rawLine ->
                state.next(rawLine)
            }
            .hooksPath
            ?.value
}

private val GitRepositoryLayout.Worktree.configFilePath: String
    get() = "$commonDirectory/$CONFIG_FILE"

private fun String.isSectionHeader(): Boolean = startsWith("[") && endsWith("]")

private fun String.isCoreSectionHeader(): Boolean = equals("[core]", ignoreCase = true)

private fun String.isHooksPathSetting(): Boolean =
    contains("=") && substringBefore("=").trim().equals("hooksPath", ignoreCase = true)

private fun String.gitConfigValue(): String? =
    substringAfter("=")
        .trim()
        .ifBlank { null }

private data class ParsedGitHooksPath(
    val value: String?,
)

private data class GitConfigHooksPathParseState(
    val inCoreSection: Boolean = false,
    val hooksPath: ParsedGitHooksPath? = null,
) {
    fun next(rawLine: String): GitConfigHooksPathParseState {
        if (hooksPath != null) {
            return this
        }

        val line = rawLine.trim()

        return when {
            line.isSectionHeader() ->
                copy(inCoreSection = line.isCoreSectionHeader())

            inCoreSection && line.isHooksPathSetting() ->
                copy(hooksPath = ParsedGitHooksPath(line.gitConfigValue()))

            else ->
                this
        }
    }
}
