package data.repository

import data.filesystem.comparableCanonicalPath
import data.filesystem.isPathWithin
import domain.entity.PathEntry
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.policy.AuthorizedRepositoryFilePath
import domain.policy.RepositoryDirectoryPath
import domain.policy.RepositoryMarkdownPath
import domain.repository.FileQueryRepository
import domain.repository.FragmentDestinationRepository

class FileSystemFragmentDestinationRepository(
    private val fileQueryRepository: FileQueryRepository,
) : FragmentDestinationRepository {
    /**
     * Resolve links before checking that the fragments directory and the destination's closest existing parent
     * are both inside the repository. If the fragments directory exists, the destination must also stay inside it.
     */
    override fun authorizeDestination(
        fragmentsHome: RepositoryDirectoryPath,
        destination: RepositoryMarkdownPath,
    ): Result<AuthorizedRepositoryFilePath, LoadoutError> {
        val destinationPath = "${fragmentsHome.value}/${destination.value}"

        return fileQueryRepository.entryAt(destinationPath).flatMap { entry ->
            if (entry == PathEntry.SymbolicLink) {
                unsafeDestination(destinationPath)
            } else {
                authorizeWithinRepository(destinationPath, fragmentsHome)
            }
        }
    }

    private fun authorizeWithinRepository(
        destinationPath: String,
        fragmentsHome: RepositoryDirectoryPath,
    ): Result<AuthorizedRepositoryFilePath, LoadoutError> =
        fileQueryRepository.comparableCanonicalPath(".").flatMap { repositoryRoot ->
            fileQueryRepository.comparableCanonicalPath(
                nearestExistingAncestor(fragmentsHome.value)
            ).flatMap { fragmentsAncestor ->
                if (!isPathWithin(fragmentsAncestor, repositoryRoot)) {
                    unsafeDestination(destinationPath)
                } else {
                    authorizeDestinationAncestor(
                        destinationPath = destinationPath,
                        fragmentsHome = fragmentsHome,
                        fragmentsAncestor = fragmentsAncestor,
                    )
                }
            }
        }

    private fun authorizeDestinationAncestor(
        destinationPath: String,
        fragmentsHome: RepositoryDirectoryPath,
        fragmentsAncestor: String,
    ): Result<AuthorizedRepositoryFilePath, LoadoutError> =
        fileQueryRepository.comparableCanonicalPath(
            nearestExistingAncestor(destinationPath)
        ).flatMap { destinationAncestor ->
            val requiredParentResult =
                if (fileQueryRepository.fileExists(fragmentsHome.value)) {
                    fileQueryRepository.comparableCanonicalPath(fragmentsHome.value)
                } else {
                    Result.Success(fragmentsAncestor)
                }

            requiredParentResult.flatMap { requiredParent ->
                if (isPathWithin(destinationAncestor, requiredParent)) {
                    Result.Success(AuthorizedRepositoryFilePath(destinationPath))
                } else {
                    unsafeDestination(destinationPath)
                }
            }
        }

    private fun nearestExistingAncestor(path: String): String {
        var candidate = path
        while (true) {
            if (fileQueryRepository.fileExists(candidate)) return candidate
            if (!candidate.contains('/')) return "."
            candidate = candidate.substringBeforeLast('/')
        }
    }

    private fun unsafeDestination(path: String): Result<AuthorizedRepositoryFilePath, LoadoutError> =
        Result.Error(
            LoadoutError.ValidationError(
                field = "destination",
                validationMessage = "Destination must remain inside the configured fragments home: $path",
            )
        )
}
