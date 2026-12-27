package domain.entity

data class GitHookDefinition(
    val scope: GitConfigScope,
    val setting: GitHookSetting,
    val value: String,
)

enum class GitHookSetting(val key: String) {
    Command("command"),
    Event("event"),
}
