package data.repository

import data.filesystem.comparableCanonicalPath
import data.filesystem.isPathWithin
import data.filesystem.readUtf8File
import data.git.GitCommandRunner
import data.git.requireClosestRepositoryRoot
import data.git.requireOutputLines
import data.git.workingDirectoryIsInGitRepository
import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.error.ReadingError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.policy.GIT_ENTRY
import domain.reading.AuthorizedReadPath
import domain.repository.FileQueryRepository
import domain.repository.ReadablePathRepository

private const val NUL = '\u0000'
private val BOUNDARY_QUERY = listOf("rev-parse", "--show-toplevel", "--git-dir")
private const val BOUNDARY_LINE_COUNT = 2

class FileSystemReadablePathRepository(
    private val fileQueryRepository: FileQueryRepository,
    private val gitCommandRunner: GitCommandRunner,
) : ReadablePathRepository {
    /**
     * A link outside the boundary can lead back in, so check where the path is as well as where it leads.
     * Every lookup uses the location, where `..` is already resolved. The system would resolve it by visiting the
     * directories that the typed path passes through, and a refusal must not reveal what exists outside the boundary.
     */
    override fun authorizeRead(path: String): Result<AuthorizedReadPath, LoadoutError> =
        resolveBoundary().flatMap { boundary ->
            locateTypedPath(path, boundary).flatMap { location ->
                val reason = boundary.rejectionReasonFor(location) ?: rejectionReasonForTarget(location, boundary)

                if (reason == null) {
                    requireRegularFile(path, location).map { AuthorizedReadPath(path, location) }
                } else {
                    invalidPath(path, reason)
                }
            }
        }

    override fun readText(path: AuthorizedReadPath): Result<String, LoadoutError> =
        fileQueryRepository
            .readUtf8File(path.location)
            .mapError { error ->
                if (error is LoadoutError.InvalidUtf8) ReadingError.NotATextFile(path.typedPath) else error
            }
            .flatMap { content ->
                if (NUL in content) Result.Error(ReadingError.NotATextFile(path.typedPath)) else Result.Success(content)
            }

    private fun requireRegularFile(
        typedPath: String,
        location: String,
    ): Result<Unit, LoadoutError> =
        fileQueryRepository.entryAt(location).flatMap { entry ->
            when {
                entry == PathEntry.Absent -> invalidPath(typedPath, "it does not exist")
                fileQueryRepository.isRegularFile(location) -> Result.Success(Unit)
                else -> invalidPath(typedPath, "it is not a regular file")
            }
        }

    /** A missing file leads wherever its closest existing parent directory does. */
    private tailrec fun rejectionReasonForTarget(
        location: String,
        boundary: ReadBoundary,
    ): String? {
        val target = fileQueryRepository.comparableCanonicalPath(location)

        return when {
            target is Result.Success && isPathWithin(target.value, boundary.root) ->
                boundary.rejectionReasonFor(target.value)

            target is Result.Success || location == boundary.root || isSymbolicLink(location) ->
                boundary.unsafeLinkReason

            else -> {
                val parentDirectory = location.substringBeforeLast('/')
                rejectionReasonForTarget(
                    location = if (parentDirectory.length > boundary.root.length) parentDirectory else boundary.root,
                    boundary = boundary,
                )
            }
        }
    }

    private fun isSymbolicLink(path: String): Boolean =
        fileQueryRepository.entryAt(path) == Result.Success(PathEntry.SymbolicLink)

    /**
     * The path can name the boundary's root through a link, such as `/tmp` on macOS. Restate it from the canonical root,
     * but leave any link below the root unfollowed.
     */
    private fun locateTypedPath(
        path: String,
        boundary: ReadBoundary,
    ): Result<String, LoadoutError> =
        fileQueryRepository.absolutePath(path).map { absolutePath ->
            (parentDirectoriesOf(absolutePath) + absolutePath)
                .firstOrNull { directory ->
                    fileQueryRepository.comparableCanonicalPath(directory) == Result.Success(boundary.root)
                }
                ?.let { root -> "${boundary.root.trimEnd('/')}/${absolutePath.removePrefix(root)}" }
                ?: absolutePath
        }

    private fun resolveBoundary(): Result<ReadBoundary, LoadoutError> =
        if (fileQueryRepository.workingDirectoryIsInGitRepository()) {
            gitCommandRunner.requireOutputLines(BOUNDARY_QUERY, BOUNDARY_LINE_COUNT).flatMap { directories ->
                fileQueryRepository
                    .requireClosestRepositoryRoot(directories.first())
                    .flatMap { directories.mapResults(fileQueryRepository::comparableCanonicalPath) }
                    .map { (root, gitDirectory) -> ReadBoundary.Repository(root, gitDirectory) }
            }
        } else {
            fileQueryRepository.comparableCanonicalPath(".").map(ReadBoundary::WorkingDirectory)
        }
}

private sealed interface ReadBoundary {
    val root: String
    val description: String

    data class Repository(
        override val root: String,
        val gitDirectory: String,
    ) : ReadBoundary {
        override val description: String = "the repository"
    }

    data class WorkingDirectory(override val root: String) : ReadBoundary {
        override val description: String = "the working directory"
    }
}

/** Shared by broken links and links that lead outside, because telling them apart would reveal what exists there. */
private val ReadBoundary.unsafeLinkReason: String
    get() = "it leads outside $description or to a missing file"

private fun ReadBoundary.rejectionReasonFor(location: String): String? =
    when {
        !isPathWithin(location, root) -> "it is outside $description"
        isInGitDirectory(location) -> "it is inside the Git directory"
        else -> null
    }

private fun invalidPath(
    path: String,
    reason: String,
): Result.Error<ReadingError> = Result.Error(ReadingError.InvalidReadPath(path, reason))

/**
 * Nested repositories have their own `.git` entries, and `git init --separate-git-dir` can use any name.
 * Ignore case because a filesystem may open `.GIT` as `.git`.
 */
private fun ReadBoundary.isInGitDirectory(location: String): Boolean =
    location.removePrefix(root).split('/').any { segment -> segment.equals(GIT_ENTRY, ignoreCase = true) } ||
        (this is ReadBoundary.Repository && isPathWithin(location, gitDirectory))

/** Outermost first. Each keeps its trailing separator, which `/` and a Windows drive root need. */
private fun parentDirectoriesOf(absolutePath: String): List<String> =
    absolutePath.indices.filter { index -> absolutePath[index] == '/' }.map { index -> absolutePath.take(index + 1) }
