package domain.entity

enum class GitConfigScope(val scopeName: String) {
    System("system"),
    Global("global"),
    Local("local"),
    Worktree("worktree"),
    Command("command"),
}
