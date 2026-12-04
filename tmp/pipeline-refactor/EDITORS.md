# Editor commits

Implemented (goal 3 of [USER_PROMPT.txt](USER_PROMPT.txt); decisions D3, D4 and D8 in [GOALS.md](GOALS.md)) for the
Java and Python structure editors; Snap and Eva's block editor publish directly. The maintained description, with its
key code, is [drafts and commits](../../docs/code-component-editor-commits.md).

Model in short:

- The answer holds the committed program only (`ProgrammingStateInternalRepresentation`); the editor keeps its drafts
  in a local `Var[CodeComponentEditorState]` keyed by `StructurePath`, released on unmount.
- Pure commit logic in `vm/editing/commits` (`ProgramCommits`, `DraftParts`): draft sizes `Easy` < `Unreadable`,
  `Impossible` never commits; automatic commits take what reads completely without relevant rewrites, forced commits
  everything up to `Unreadable`.
- The editor decides the importance when it writes: `MAJOR` when no drafts remain, `MINOR` otherwise.
