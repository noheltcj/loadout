package domain.usecase

import domain.entity.ComposedOutput
import domain.entity.Loadout
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FragmentRepository

class ComposeLoadoutUseCase(
    private val fragmentRepository: FragmentRepository,
) {
    operator fun invoke(loadout: Loadout): Result<ComposedOutput, LoadoutError> =
        loadFragmentContents(loadout.fragments).map { fragmentContents ->
            ComposedOutput(
                loadoutName = loadout.name,
                content =
                fragmentContents
                    .map(String::trim)
                    .filter(String::isNotBlank)
                    .joinToString(separator = "\n\n"),
                fragmentCount = loadout.fragments.size,
            )
        }

    private fun loadFragmentContents(fragmentPaths: List<String>): Result<List<String>, LoadoutError> {
        val contents = mutableListOf<String>()

        for (path in fragmentPaths) {
            when (val result = fragmentRepository.loadContent(path)) {
                is Result.Success -> contents += result.value
                is Result.Error -> return result
            }
        }

        return Result.Success(contents)
    }
}
