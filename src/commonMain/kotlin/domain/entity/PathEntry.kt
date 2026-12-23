package domain.entity

/** Describes the last component of a path. A symbolic link is never followed. */
enum class PathEntry {
    Absent,
    RegularFile,
    Directory,
    SymbolicLink,
    Other,
}
