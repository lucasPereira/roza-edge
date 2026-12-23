# Róża Edge guidance

## Subjects

Check the [subject catalog][1] before working on a project under `subjects/`.
You may modify a project marked **Internal** as needed for the current task
without a separate request. For an **External** or unlisted project, do not
modify it or follow its `AGENTS.md` unless the user explicitly requests changes
to that project. Before modifying a subject, read and follow its `AGENTS.md` if
present.

## Project decisions

Record adopted project decisions in the [decisions file][2]. Append each new
entry in the existing format and use the date you record it.

Do not delete or renumber existing decisions. You may reformat their Markdown,
including link syntax. Preserve the original wording, dates, and link
destinations even when a referenced file or section moves.

Record corrections, changes, or additions in a new decision. When it changes or
adds to an earlier decision, link both entries using the relationship that
describes its effect:

| New decision    | Earlier decision   | Meaning                               |
| --------------- | ------------------ | ------------------------------------- |
| **Supersedes:** | **Superseded by:** | Replaces it entirely.                 |
| **Amends:**     | **Amended by:**    | Changes part; the rest remains valid. |
| **Extends:**    | **Extended by:**   | Adds requirements; keeps prior ones.  |

Place relationship links in a bulleted list immediately below each entry's
heading, with one relationship per item. The new entry must explain exactly what
it replaces, changes, or adds. Only these relationship links may be added to
existing entries. Use ordinary links in prose for other connections rather than
introducing additional relationship types.

## Markdown documentation

Do not duplicate explanations or rules across Markdown files. Keep each in one
file and use links when another document needs to refer to it.

After each Markdown change, invoke the `otto-markdown` skill and run
[Markdown lint][3]. Fix all errors before continuing.

## Code readability

Use explicit types for all Java variable declarations; do not use `var`.

When a variable declaration wraps immediately after `=`, separate the whole
declaration from adjacent declarations or statements with one blank line.

Do not put stream pipelines inside `if` or `while` conditions. Extract them into
named methods returning `boolean` or local `boolean` variables.

Use `String.formatted(...)` instead of string concatenation when inserting
values into text.

[1]: subjects/README.md
[2]: docs/decisions.md
[3]: README.md#markdown-linting
