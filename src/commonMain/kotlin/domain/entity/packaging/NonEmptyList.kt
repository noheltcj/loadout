package domain.entity.packaging

data class NonEmptyList<out T>(
    val first: T,
    val rest: List<T>,
) {
    fun toList(): List<T> = listOf(first) + rest

    fun <R> map(transform: (T) -> R): NonEmptyList<R> = NonEmptyList(transform(first), rest.map(transform))
}

/** Stops at the first error and skips the remaining elements. */
fun <T, R, E> NonEmptyList<T>.mapResults(transform: (T) -> Result<R, E>): Result<NonEmptyList<R>, E> =
    transform(first).flatMap { firstValue ->
        rest.mapResults(transform).map { restValues -> NonEmptyList(firstValue, restValues) }
    }

fun <T> List<T>.toNonEmptyListOrNull(): NonEmptyList<T>? =
    firstOrNull()?.let { first -> NonEmptyList(first, rest = drop(1)) }
