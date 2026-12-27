package domain.repository

import domain.entity.ContentDigest
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result

interface FileDigestRepository {
    fun digestFile(path: String): Result<ContentDigest, LoadoutError>

    fun digestContent(content: String): ContentDigest
}
