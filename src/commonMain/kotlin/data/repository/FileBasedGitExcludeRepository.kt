package data.repository

import data.filesystem.FileLock
import data.filesystem.readUtf8File
import domain.entity.GitExcludeFileUpdate
import domain.entity.GitExcludeSections
import domain.entity.GitRepositoryLayout
import domain.entity.GitWorktree
import domain.entity.PathEntry
import domain.entity.RepositoryExcludeSection
import domain.entity.RepositoryMode
import domain.entity.WorktreeExcludeSection
import domain.entity.error.LoadoutError
import domain.entity.packaging.Result
import domain.repository.FileMutationRepository
import domain.repository.FileQueryRepository
import domain.repository.GitExcludeRepository

private const val INFO_DIRECTORY = "info"
private const val LOCK_FILE_NAME = "loadout.lock"
private const val SECTION_START_PREFIX = "# >>> loadout ("
private const val SECTION_START_SUFFIX = ") - managed by Loadout, do not edit"
private const val SECTION_END_PREFIX = "# <<< loadout ("
private const val SECTION_END_SUFFIX = ")"
private const val WORKTREE_LABEL_PREFIX = "worktree: "
private const val MAIN_WORKTREE_KEY = "main"
private const val LINKED_WORKTREE_KEY_PREFIX = "worktrees/"

private data class ExcludeFileRevision(
    /** The exclude file itself, or the file its symbolic link leads to. */
    val targetPath: String,
    val currentContent: String,
    val updatedContent: String,
)

/**
 * Everything outside Loadout's sections belongs to the user and is kept byte for byte. Lines inside a section are
 * Loadout's and may be replaced. A file whose section markers cannot be parsed unambiguously is reported instead of
 * rewritten.
 */
class FileBasedGitExcludeRepository(
    private val fileQueryRepository: FileQueryRepository,
    private val fileMutationRepository: FileMutationRepository,
    private val fileLock: FileLock,
) : GitExcludeRepository {
    override fun updateSections(
        layout: GitRepositoryLayout.Worktree,
        transform: (GitExcludeSections) -> GitExcludeSections,
    ): Result<GitExcludeFileUpdate, LoadoutError> {
        val excludeFilePath = layout.excludeFilePath

        return reviseExcludeFile(excludeFilePath, transform).flatMap { revision ->
            if (revision.updatedContent == revision.currentContent) {
                Result.Success(GitExcludeFileUpdate.Unchanged(excludeFilePath))
            } else {
                whileHoldingLock(layout) {
                    reviseExcludeFile(excludeFilePath, transform).flatMap { lockedRevision ->
                        save(excludeFilePath, lockedRevision)
                    }
                }
            }
        }
    }

    private fun reviseExcludeFile(
        excludeFilePath: String,
        transform: (GitExcludeSections) -> GitExcludeSections,
    ): Result<ExcludeFileRevision, LoadoutError> =
        resolveTarget(excludeFilePath).flatMap { targetPath ->
            readExcludeFile(targetPath).flatMap { content ->
                parseExcludeBlocks(excludeFilePath, content).map { blocks ->
                    ExcludeFileRevision(
                        targetPath = targetPath,
                        currentContent = content,
                        updatedContent = blocks.withSections(transform(blocks.toSections())).render(),
                    )
                }
            }
        }

    /** Replacing the file at a symbolic link would replace the link, so the update goes to the file it leads to. */
    private fun resolveTarget(excludeFilePath: String): Result<String, LoadoutError> =
        fileQueryRepository.entryAt(excludeFilePath).flatMap { entry ->
            if (entry == PathEntry.SymbolicLink) {
                fileQueryRepository.canonicalPath(excludeFilePath).mapError {
                    LoadoutError.UnresolvableSymbolicLink(excludeFilePath)
                }
            } else {
                Result.Success(excludeFilePath)
            }
        }

    private fun readExcludeFile(path: String): Result<String, LoadoutError> =
        fileQueryRepository.entryAt(path).flatMap { entry ->
            if (entry == PathEntry.Absent) Result.Success("") else fileQueryRepository.readUtf8File(path)
        }

    // Repositories created without Git's templates have no info directory yet.
    private fun <T> whileHoldingLock(
        layout: GitRepositoryLayout.Worktree,
        block: () -> Result<T, LoadoutError>,
    ): Result<T, LoadoutError> {
        val infoDirectory = "${layout.commonDirectory}/$INFO_DIRECTORY"

        return fileMutationRepository
            .createDirectory(infoDirectory)
            .flatMap { fileLock.whileHolding("$infoDirectory/$LOCK_FILE_NAME", block) }
    }

    private fun save(
        excludeFilePath: String,
        revision: ExcludeFileRevision,
    ): Result<GitExcludeFileUpdate, LoadoutError> =
        if (revision.updatedContent == revision.currentContent) {
            Result.Success(GitExcludeFileUpdate.Unchanged(excludeFilePath))
        } else {
            fileMutationRepository
                .replaceFile(revision.targetPath, revision.updatedContent)
                .map { GitExcludeFileUpdate.Updated(excludeFilePath) }
        }
}

private sealed interface ExcludeBlock

private data class UserText(
    val text: String,
) : ExcludeBlock

private sealed interface SectionSlot {
    data object Repository : SectionSlot

    data class Worktree(
        val worktree: GitWorktree,
    ) : SectionSlot
}

private sealed interface ManagedSection : ExcludeBlock {
    val slot: SectionSlot
    val label: String
    val patterns: List<String>

    fun withPatterns(patterns: List<String>): ManagedSection
}

private data class RepositorySection(
    val mode: RepositoryMode,
    override val patterns: List<String>,
) : ManagedSection {
    override val slot: SectionSlot
        get() = SectionSlot.Repository

    override val label: String
        get() = "repository: ${mode.labelName} mode"

    override fun withPatterns(patterns: List<String>): ManagedSection = copy(patterns = patterns)
}

private data class WorktreeSection(
    val worktree: GitWorktree,
    override val patterns: List<String>,
) : ManagedSection {
    override val slot: SectionSlot
        get() = SectionSlot.Worktree(worktree)

    override val label: String
        get() = WORKTREE_LABEL_PREFIX + worktree.key

    override fun withPatterns(patterns: List<String>): ManagedSection = copy(patterns = patterns)
}

private val RepositoryMode.labelName: String
    get() =
        when (this) {
            RepositoryMode.Shared -> "shared"
            RepositoryMode.Local -> "local"
        }

// Linked worktrees are keyed by their path under the common directory, so one named `main` stays distinct.
private val GitWorktree.key: String
    get() =
        when (this) {
            GitWorktree.Main -> MAIN_WORKTREE_KEY
            is GitWorktree.Linked -> "$LINKED_WORKTREE_KEY_PREFIX$id"
        }

private fun managedSectionForLabel(label: String): ManagedSection? =
    RepositoryMode.entries
        .map { mode -> RepositorySection(mode, patterns = emptyList()) }
        .firstOrNull { section -> section.label == label }
        ?: label
            .takeIf { it.startsWith(WORKTREE_LABEL_PREFIX) }
            ?.removePrefix(WORKTREE_LABEL_PREFIX)
            ?.let(::worktreeKeyed)
            ?.let { worktree -> WorktreeSection(worktree, patterns = emptyList()) }

private fun worktreeKeyed(key: String): GitWorktree? =
    when {
        key == MAIN_WORKTREE_KEY -> GitWorktree.Main
        key.startsWith(LINKED_WORKTREE_KEY_PREFIX) ->
            key
                .removePrefix(LINKED_WORKTREE_KEY_PREFIX)
                .takeIf { id -> id.isNotEmpty() && '/' !in id }
                ?.let(GitWorktree::Linked)
        else -> null
    }

private fun sectionStartMarker(label: String): String = "$SECTION_START_PREFIX$label$SECTION_START_SUFFIX"

private fun sectionEndMarker(label: String): String = "$SECTION_END_PREFIX$label$SECTION_END_SUFFIX"

private fun String.sectionStartLabel(): String? =
    trimEnd()
        .takeIf { line -> line.startsWith(SECTION_START_PREFIX) && line.endsWith(SECTION_START_SUFFIX) }
        ?.removeSurrounding(SECTION_START_PREFIX, SECTION_START_SUFFIX)

private fun String.sectionEndLabel(): String? =
    trimEnd()
        .takeIf { line -> line.startsWith(SECTION_END_PREFIX) && line.endsWith(SECTION_END_SUFFIX) }
        ?.removeSurrounding(SECTION_END_PREFIX, SECTION_END_SUFFIX)

private sealed interface ParseState {
    data class BetweenSections(
        val blocks: List<ExcludeBlock>,
        val userText: String,
    ) : ParseState

    data class InsideSection(
        val blocks: List<ExcludeBlock>,
        val section: ManagedSection,
        val patterns: List<String>,
    ) : ParseState

    data class Malformed(
        val problem: String,
    ) : ParseState
}

private val nothingParsed: ParseState = ParseState.BetweenSections(blocks = emptyList(), userText = "")

private fun parseExcludeBlocks(
    path: String,
    content: String,
): Result<List<ExcludeBlock>, LoadoutError> =
    content
        .linesWithEndings()
        .fold(nothingParsed, ParseState::next)
        .finish()
        .flatMap { blocks ->
            blocks.duplicatedSectionProblem()?.let { problem -> Result.Error(problem) } ?: Result.Success(blocks)
        }
        .mapError { problem -> LoadoutError.MalformedGitExcludeSections(path, problem) }

private fun String.linesWithEndings(): List<String> {
    val lines = split('\n')
    return (lines.dropLast(1).map { line -> "$line\n" } + lines.last()).filter(String::isNotEmpty)
}

private fun ParseState.next(line: String): ParseState =
    when (this) {
        is ParseState.BetweenSections -> nextOutsideSection(line)
        is ParseState.InsideSection -> nextInsideSection(line)
        is ParseState.Malformed -> this
    }

private fun ParseState.BetweenSections.nextOutsideSection(line: String): ParseState {
    val startLabel = line.sectionStartLabel()

    return when {
        startLabel != null ->
            managedSectionForLabel(startLabel)
                ?.let { section -> ParseState.InsideSection(blocks.withUserText(userText), section, emptyList()) }
                ?: ParseState.Malformed("section '$startLabel' is not one Loadout writes")

        line.sectionEndLabel() != null ->
            ParseState.Malformed("'${line.trimEnd()}' closes a section that was never opened")

        else -> copy(userText = userText + line)
    }
}

private fun ParseState.InsideSection.nextInsideSection(line: String): ParseState =
    when {
        line.sectionEndLabel() == section.label ->
            ParseState.BetweenSections(blocks + section.withPatterns(patterns), userText = "")

        line.sectionStartLabel() != null || line.sectionEndLabel() != null ->
            ParseState.Malformed("section '${section.label}' is not closed")

        line.isBlank() -> this

        else -> copy(patterns = patterns + line.trimEnd())
    }

private fun ParseState.finish(): Result<List<ExcludeBlock>, String> =
    when (this) {
        is ParseState.BetweenSections -> Result.Success(blocks.withUserText(userText))
        is ParseState.InsideSection -> Result.Error("section '${section.label}' is not closed")
        is ParseState.Malformed -> Result.Error(problem)
    }

private fun List<ExcludeBlock>.withUserText(text: String): List<ExcludeBlock> =
    if (text.isEmpty()) this else this + UserText(text)

private fun List<ExcludeBlock>.duplicatedSectionProblem(): String? =
    filterIsInstance<ManagedSection>()
        .groupBy(ManagedSection::slot)
        .values
        .firstOrNull { sections -> sections.size > 1 }
        ?.let { sections -> "section '${sections.first().label}' appears more than once" }

private fun List<ExcludeBlock>.toSections(): GitExcludeSections {
    val managedSections = filterIsInstance<ManagedSection>()

    return GitExcludeSections(
        repositorySection =
        managedSections
            .filterIsInstance<RepositorySection>()
            .singleOrNull()
            ?.let { section -> RepositoryExcludeSection.Present(section.mode, section.patterns) }
            ?: RepositoryExcludeSection.Absent,
        worktreeSections =
        managedSections
            .filterIsInstance<WorktreeSection>()
            .associate { section -> section.worktree to section.patterns.toWorktreeExcludeSection() },
    )
}

private fun List<String>.toWorktreeExcludeSection(): WorktreeExcludeSection {
    val (directoryPatterns, filePatterns) = partition { pattern -> pattern.endsWith('/') }
    return WorktreeExcludeSection(filePatterns, directoryPatterns)
}

private fun WorktreeExcludeSection.toPatterns(): List<String> = outputFilePatterns + fragmentsDirectoryPatterns

private fun List<ExcludeBlock>.withSections(sections: GitExcludeSections): List<ExcludeBlock> {
    val wantedSections = sections.toManagedSections()
    val wantedSectionsBySlot = wantedSections.associateBy(ManagedSection::slot)
    val keptBlocks =
        mapNotNull { block ->
            when (block) {
                is UserText -> block
                is ManagedSection -> wantedSectionsBySlot[block.slot]
            }
        }
    val keptSlots = keptBlocks.filterIsInstance<ManagedSection>().map(ManagedSection::slot).toSet()

    return keptBlocks + wantedSections.filterNot { section -> section.slot in keptSlots }
}

private fun GitExcludeSections.toManagedSections(): List<ManagedSection> {
    val worktreeExcludeSections =
        worktreeSections.map { (worktree, section) -> WorktreeSection(worktree, section.toPatterns()) }

    return when (repositorySection) {
        RepositoryExcludeSection.Absent -> worktreeExcludeSections
        is RepositoryExcludeSection.Present ->
            worktreeExcludeSections + RepositorySection(repositorySection.mode, repositorySection.patterns)
    }
}

/** Adds no blank lines, because nothing could tell them from the user's own when a section is dropped. */
private fun List<ExcludeBlock>.render(): String =
    fold("") { content, block ->
        when (block) {
            is UserText -> content + block.text
            is ManagedSection -> content.withCompleteLastLine() + block.render()
        }
    }

private fun String.withCompleteLastLine(): String = if (isEmpty() || endsWith('\n')) this else "$this\n"

private fun ManagedSection.render(): String =
    (listOf(sectionStartMarker(label)) + patterns + sectionEndMarker(label))
        .joinToString(separator = "") { line -> "$line\n" }
