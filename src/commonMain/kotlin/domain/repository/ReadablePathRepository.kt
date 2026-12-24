package domain.repository

import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.reading.AuthorizedReadPath

interface ReadablePathRepository {
    fun authorizeRead(path: String): Result<AuthorizedReadPath, LoadoutError>

    fun readText(path: AuthorizedReadPath): Result<String, LoadoutError>
}
