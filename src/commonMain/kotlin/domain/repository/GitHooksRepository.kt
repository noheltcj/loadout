package domain.repository

import domain.entity.GitHookScript
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface GitHooksRepository {
    fun resolveDirectoryPath(path: String): Result<String, LoadoutError>

    fun loadScripts(directoryPath: String): Result<List<GitHookScript>, LoadoutError>

    fun saveScript(script: GitHookScript): Result<Unit, LoadoutError>
}
