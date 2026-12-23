package data.repository

import data.digest.sha256Hex
import domain.entity.ContentDigest
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileDigestRepository
import domain.repository.FileQueryRepository

class Sha256FileDigestRepository(
    private val fileQueryRepository: FileQueryRepository,
) : FileDigestRepository {
    override fun digestFile(path: String): Result<ContentDigest, LoadoutError> =
        fileQueryRepository.readFileBytes(path).map(::digestBytes)

    override fun digestContent(content: String): ContentDigest = digestBytes(content.encodeToByteArray())
}

private fun digestBytes(bytes: ByteArray): ContentDigest = ContentDigest(sha256Hex(bytes))
