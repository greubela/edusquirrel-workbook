# Writing and placing documentation

How guides are placed, named and moved. What a guide says and how (no history, update in place, concise) is in
[AGENTS.md](../../AGENTS.md#documentation); the directory structure is explained there too.

## Placing a guide

- **One topic, one file, one directory**, chosen by the
  [documentation structure](../../AGENTS.md#documentation-structure).
- **Split mixed topics.** A topic with both technical and non-technical design gets one file in each directory under
  the same name (`architecture/block-editor.md`, `lookandfeel/block-editor.md`); each links the other near its top.
- **Self-explanatory names.** A file name says the topic in a few words (`history-storage-and-synchronization.md`),
  without status, dates or numbers.

## From open work to description

- A design for open work lives in `docs/project/`.
- Once implemented, the design moves to `architecture/` and `lookandfeel/` as a description of the current state and
  leaves `docs/project/`; only points still open stay, in an "Open" section of the description or in `docs/project/`
  when they form work of their own.
- Moving or renaming a guide updates every link to it, also in code comments; no forwarding files.

## Checking links

Relative links resolve from the file's own directory. Before committing documentation, check that every relative link
and anchor in the changed files resolves.
