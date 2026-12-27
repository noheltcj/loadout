package data.repository

import data.filesystem.readUtf8File
import data.git.GitCommandRunner
import data.git.requireClosestRepositoryRoot
import data.git.requireOutputLines
import data.git.workingDirectoryIsInGitRepository
import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.isAbsolutePath
import domain.repository.FileQueryRepository
import domain.repository.GitRepositoryLayoutRepository

private const val LINKED_WORKTREES_DIRECTORY = "worktrees"
private val LAYOUT_QUERY =
    listOf(
        "rev-parse",
        "--show-toplevel",
        "--show-prefix",
        "--git-dir",
        "--git-common-dir",
        "--git-path",
        "info/exclude",
    )
private const val LAYOUT_LINE_COUNT = 5

class ProcessGitRepositoryLayoutRepository(
    private val gitCommandRunner: GitCommandRunner,
    private val fileQueryRepository: FileQueryRepository,
) : GitRepositoryLayoutRepository {
    override fun resolveLayout(): Result<GitRepositoryLayout, LoadoutError> =
        if (fileQueryRepository.workingDirectoryIsInGitRepository()) {
            gitCommandRunner.requireOutputLines(LAYOUT_QUERY, LAYOUT_LINE_COUNT).flatMap { lines ->
                fileQueryRepository.requireClosestRepositoryRoot(lines.first()).map { parseLayout(lines.drop(1)) }
            }
        } else {
            Result.Success(GitRepositoryLayout.NotARepository)
        }

    override fun isWorktreeLive(
        layout: GitRepositoryLayout.Worktree,
        worktree: GitWorktree,
    ): Boolean =
        when (worktree) {
            GitWorktree.Main -> true
            is GitWorktree.Linked -> {
                val administrativeDirectory = "${layout.commonDirectory}/$LINKED_WORKTREES_DIRECTORY/${worktree.id}"

                mayExist(administrativeDirectory) &&
                    (mayExist("$administrativeDirectory/locked") || worktreeDirectoryMayExist(administrativeDirectory))
            }
        }

    private fun worktreeDirectoryMayExist(administrativeDirectory: String): Boolean {
        val gitEntryPathFile = "$administrativeDirectory/gitdir"

        return mayExist(gitEntryPathFile) &&
            fileQueryRepository.readUtf8File(gitEntryPathFile).fold(
                onSuccess = { content ->
                    val gitEntryPath = content.trimEnd('\n', '\r')
                    mayExist(
                        if (isAbsolutePath(gitEntryPath)) gitEntryPath else "$administrativeDirectory/$gitEntryPath"
                    )
                },
                onError = { true },
            )
    }

    /** An inaccessible directory may still exist. Only drop a worktree when we know it's gone. */
    private fun mayExist(path: String): Boolean = fileQueryRepository.entryAt(path) != Result.Success(PathEntry.Absent)
}

private fun parseLayout(lines: List<String>): GitRepositoryLayout {
    val (prefix, gitDirectory, commonDirectory, excludeFilePath) = lines

    return when {
        prefix.isNotEmpty() -> GitRepositoryLayout.NestedWorkspace(prefix.removeSuffix("/"))
        gitDirectory == commonDirectory -> GitRepositoryLayout.MainWorktree(commonDirectory, excludeFilePath)
        else ->
            GitRepositoryLayout.LinkedWorktree(
                commonDirectory = commonDirectory,
                excludeFilePath = excludeFilePath,
                worktree = GitWorktree.Linked(id = gitDirectory.substringAfterLast('/')),
            )
    }
}
