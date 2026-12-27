package domain.entity

/** Git uses [registrationName] to identify a hook across config scopes. */
enum class GitHookEvent(
    val eventName: String,
    val registrationName: String,
) {
    PostCheckout("post-checkout", "loadout-post-checkout"),
    PostMerge("post-merge", "loadout-post-merge"),
}
