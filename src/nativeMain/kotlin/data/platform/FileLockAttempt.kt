package data.platform

internal sealed interface FileLockAttempt {
    class Acquired(val release: () -> Unit) : FileLockAttempt

    data object HeldElsewhere : FileLockAttempt

    data object Failed : FileLockAttempt
}
