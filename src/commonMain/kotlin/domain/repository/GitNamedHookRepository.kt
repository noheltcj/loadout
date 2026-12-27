package domain.repository

import domain.entity.GitConfigScope
import domain.entity.GitHookDefinition
import domain.entity.GitHookEvent
import domain.entity.GitHookSetting
import domain.entity.NamedHookSupport
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

/** Works only inside a Git repository. */
interface GitNamedHookRepository {
    fun detectSupport(): Result<NamedHookSupport, LoadoutError>

    /** The scope whose configuration disables the hook, or null when Git may run it. */
    fun findDisablingScope(event: GitHookEvent): Result<GitConfigScope?, LoadoutError>

    /** Every value in every scope, because Git merges definitions that share a name. */
    fun findDefinitions(event: GitHookEvent): Result<List<GitHookDefinition>, LoadoutError>

    /** Saves to the configuration that all worktrees of this clone share. */
    fun saveSetting(
        event: GitHookEvent,
        setting: GitHookSetting,
        value: String,
    ): Result<Unit, LoadoutError>

    /** True when Git itself lists the hook for [event] as enabled and registered in this clone. */
    fun isRegistered(event: GitHookEvent): Result<Boolean, LoadoutError>
}
