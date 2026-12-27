package cli.commands.read

internal val readHelpEpilog =
    """
    Markdown without an index:
      A .md file without a section titled exactly Index prints an outline. Each
      line gives a line range, a heading level and a title.

        loadout read docs/deployment.md

        1:56 # Deployment
        3:30 ## Local
        12:30 ### Examples
        31:56 ## CI
        42:56 ### Examples

      Read a section and its subsections by title, or by line range when the title
      repeats. Repeat an option to read several parts at once.

        loadout read docs/deployment.md --section Local
        loadout read docs/deployment.md --section Local --lines 42:56

      Parts print in file order. Overlapping and adjacent parts merge into one.
      If separate parts remain, each follows a header, which is not in the file:

        @@ lines 3:30 @@

    Markdown with an index:
      A .md file with a section titled exactly Index prints that section. An index
      says when each section applies and what to read first.

        ## Index

        | Section | Use When | Prerequisites |
        |---|---|---|
        | [Local](#local) | Running the services on your machine. | None |
        | [CI](#ci) | Changing the pipeline. | [Local](#local) |

      Write one row per section. Each link label must match the section's title
      exactly and link to its heading's anchor. Each indexed title must be unique
      in the document. Under Prerequisites, link to the sections to read first, or
      write None. A prerequisite can be in another document. Read it with a
      separate command.

    Other text files:
      Outlines, indexes and --section need a .md file with headings. Read anything
      else by line range. Lines past the end of the file are left out.

        loadout read src/Main.kt --lines 1:40

    When a read fails:
      Nothing is printed to standard output, and the exit status is 1.

      Section not found      Read it without options to see its index or outline.
      Title matches several  Use --lines with one of the ranges in the error.
      Unclosed code fence    Read the lines in the error, then close the fence.
    """.trimIndent()
