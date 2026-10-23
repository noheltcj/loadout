package domain.usecase

import domain.entity.GitHookScript
import domain.entity.GitRepositoryLayout
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.entity.packaging.mapResults
import domain.repository.GitConfigRepository
import domain.repository.GitHooksRepository
import domain.repository.GitRepositoryLayoutRepository

sealed interface ConfigureGitHooksResult {
    data object Configured : ConfigureGitHooksResult
    data object NotAGitRepository : ConfigureGitHooksResult
}

class ConfigureGitHooksUseCase(
    private val gitRepositoryLayoutRepository: GitRepositoryLayoutRepository,
    private val gitConfigRepository: GitConfigRepository,
    private val gitHooksRepository: GitHooksRepository,
    private val registerGitHooks: RegisterGitHooksUseCase,
) {
    operator fun invoke(
        hooksDirectoryPath: String,
        hooks: List<GitHookScript>,
    ): Result<ConfigureGitHooksResult, LoadoutError> =
        gitRepositoryLayoutRepository.resolveLayout().flatMap { layout ->
            when (layout) {
                GitRepositoryLayout.NotARepository ->
                    Result.Success(ConfigureGitHooksResult.NotAGitRepository)

                is GitRepositoryLayout.Worktree ->
                    configureHooks(layout, hooksDirectoryPath, hooks)
            }
        }

    private fun configureHooks(
        layout: GitRepositoryLayout.Worktree,
        hooksDirectoryPath: String,
        hooks: List<GitHookScript>,
    ): Result<ConfigureGitHooksResult, LoadoutError> =
        gitConfigRepository.readHooksPath(layout).flatMap { configuredHooksPath ->
            registerGitHooks(
                RegisterGitHooksInput(
                    hooksDirectoryPath = configuredHooksPath ?: "${layout.commonDirectory}/hooks",
                    managedHooksDirectoryPath = hooksDirectoryPath,
                    managedScripts = hooks,
                )
            ).flatMap { hooks.mapResults(gitHooksRepository::saveScript) }
                .map { ConfigureGitHooksResult.Configured }
        }
}
