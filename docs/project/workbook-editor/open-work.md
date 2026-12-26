# Workbook editor: open work

Status: **design**. The editor exists ([architecture](../../architecture/workbook-editor.md),
[look](../../lookandfeel/workbook-editor.md)); this file lists what is still to be built.

## Open a downloaded workbook in the app

Today a workbook page only opens catalogue workbooks built by Scala factories (`HomepageStartupLogic.loadWorkbookById`
takes catalogue factories). Approach: a catalogue entry may name an `.evaworkbook` file instead of a factory, so there
is one loading path; `read[Workbook]` already parses the file, and its language maps are loaded from the archive's
`languageMaps/<group>/`. Needs a design of its own before it is built.

## More element types

The first version offers display elements and the programming exercise. Next candidates, each as an `ElementTemplate`
with typed `AuthoringField`s: choice, matching, sorting, table, number, checkbox, Likert, reorder and text with
grading. New field kinds (a list of options, a number, a flag, one of several values) get one control each in
`FieldEditors`. A start program that is no single text module (Snap projects, several modules) cannot be edited yet.

