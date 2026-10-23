package data.repository

import data.filesystem.normalizePathLexically
import domain.entity.GitHookScript
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.policy.isAbsolutePath
import domain.repository.FileMutationRepository
import domain.repository.FileQueryRepository
import domain.repository.GitHooksRepository

class FileBasedGitHooksRepository(
    private val fileQueryRepository: FileQueryRepository,
    private val fileMutationRepository: FileMutationRepository,
) : GitHooksRepository {
    override fun resolveDirectoryPath(path: String): Result<String, LoadoutError> =
        if (fileQueryRepository.fileExists(path)) {
            fileQueryRepository.canonicalPath(path)
        } else {
            fileQueryRepository.canonicalPath(".").map { workingDirectory ->
                normalizePathLexically(if (isAbsolutePath(path)) path else "$workingDirectory/$path")
            }
        }

    override fun loadScripts(directoryPath: String): Result<List<GitHookScript>, LoadoutError> =
        if (!fileQueryRepository.fileExists(directoryPath)) {
            Result.Success(emptyList())
        } else {
            fileQueryRepository.listFiles(directoryPath).flatMap { paths ->
                paths.mapResults { path ->
                    fileQueryRepository.readFile(path).map { content -> GitHookScript(path, content) }
                }
            }
        }

    override fun saveScript(script: GitHookScript): Result<Unit, LoadoutError> =
        fileMutationRepository.createDirectories(script.path.substringBeforeLast('/'))
            .flatMap { fileMutationRepository.writeFile(script.path, script.content) }
            .flatMap { fileMutationRepository.setExecutable(script.path) }
}
