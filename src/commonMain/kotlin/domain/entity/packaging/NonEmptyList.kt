package domain.entity.packaging

data class NonEmptyList<out T>(
    val first: T,
    val rest: List<T>,
) {
    fun toList(): List<T> = listOf(first) + rest
}

fun <T> List<T>.toNonEmptyListOrNull(): NonEmptyList<T>? =
    firstOrNull()?.let { first -> NonEmptyList(first, rest = drop(1)) }
