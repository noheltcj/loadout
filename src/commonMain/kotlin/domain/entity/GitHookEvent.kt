package domain.entity

/** Git keys a named hook by [registrationName], and any scope of its configuration can define the same name. */
enum class GitHookEvent(
    val eventName: String,
    val registrationName: String,
) {
    PostCheckout("post-checkout", "loadout-post-checkout"),
    PostMerge("post-merge", "loadout-post-merge"),
}
