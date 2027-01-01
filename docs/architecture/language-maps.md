# Language maps

Authored text and code live in `resources/languageMaps/eva/<group>/map-<language>.json`.
An entry's value declares how it is shown, so workbooks name only its ID
(`<group>/<key>`); [AuthoredLanguageMapsSpec](../../modules/core/jvm/src/test/scala/it/evadid/core/datastructures/language/AuthoredLanguageMapsSpec.scala)
rejects malformed values.

## Authoring

```json
{
  "title": "Plain text, as most entries are",
  "intro": {"markdown": "Do **this** exercise"},
  "credits": {"html": "<a href=\"…\">Source</a>"},
  "progress": {"template": "Passed _ / _ tests"},
  "tower": {"image": "monks/tower.png", "caption": {"markdown": "*The tower*"},
            "copyright": {"licence": "cc", "author": "ai"}},
  "caesar": {"code": {"Python": ["def shift(c, k):", "    …"], "JavaScript": "function shift(c, k) { … }"}},
  "keepMain": {"byProgrammingLanguage": {"Snap": "Leave the green flag script as it is.",
               "other": {"markdown": "Leave `main` as it is."}}}
}
```

- An object has exactly one key naming its kind, but for an image; programming-language
  names are case-insensitive, code is a string or an array of lines.
- `map-universal.json` holds entries that do not depend on the human language, such
  as code without comments. A language's own entry overrides them, also for a
  single programming language (a German Python variant with German comments).
- Text that depends on the programming language (`main` or the green flag, blocks or
  functions, `i % 2` or `i mod 2`) lists a variant per programming language under
  `byProgrammingLanguage`; each variant is an ordinary text or image value, and `other`
  covers the languages it does not name. A language without its own variant and without
  `other` falls back like code: English for the same programming language first, then
  Python. Variants are translated text, so they live in each human language's map; the
  universal map rejects them. Wording: Snap says green flag script and blocks
  (`i mod 2 = 0`, its own `if … else …` words), Python says functions and `main`, Java
  methods and `main`; texts that read the same everywhere stay one value.
  Keep the dependent text small: the task (what to write: “Complete the method `total`”)
  is an entry of its own, apart from the description of how it behaves, which
  needs variants only where it names code.
- A template's runs of underscores are filled in order by the caller's values.
- An image is an absolute URL (`https:`, `data:`, …) or a path in the workbook
  resources, with its copyright (`licence`: `cc`, `cc-by-sa-2.0`, `cc-by-sa-3.0`,
  `cc-by-nc-sa-4.0`, `public-domain`, `unsplash`, `third-party` or `unknown`; `author`: a name, `ai` or `unknown`; optionally `source`: the web address
  it was taken from) and optionally its caption (any text), which is shown below it and
  is its alternative text. The caption describes the image in a few words, without a
  closing full stop, as author and licence follow it in brackets, linked to the source, `unknown` ones left out (`CopyrightInfo.credit`): “A tower
  (AI-generated, CC BY-NC-SA 4.0)”. So neither the caption nor the text around it repeats them.
  Pictures the team made are `cc-by-nc-sa-4.0` with their maker as the author; logos and
  trademarks shown in them stay their owners'. `third-party` is someone else's work
  without a free licence, so it always names whose it is.
  Open: the phishing and tracking workbooks still name the source of their screenshots
  in the caption, since it comes with the date of access, for which a copyright has no field. Every image in a workbook is such an entry, shown through a
  `ContentDisplay` like any content. An image with a caption is written in each
  language's map, since the caption is translated; one without can be universal.
  Open question: captions referring to a text entry, so that a captioned image is
  written once; this needs references between entries (the editor's download and
  renames would follow them), so it waits until repeating path and copyright per
  language becomes a burden.
- Plain text is shown literally; use `markdown` for emphasis, inline code, code
  blocks or tables (GitHub style: a header row, then a `| --- |` row, after a blank
  line), and `code` for programs (a Java-only program lists only `Java`).
- One way for pictures and tables: a picture is an image entry and a table a Markdown
  table, never an `<img>` or `<table>` in an `html` entry. A text with a picture in
  between is split into entries around an image entry; tables Markdown cannot express
  (row headers, no header row) are reshaped, e.g. as a two-column table or several
  tables side by side in a `ColumnPanel`.

## Interaction editor labels

All labels of interaction editors and their parts (Eva, block, Java and Python
editors, step panels, QR, sorting, matching, mail, …) are entries
`<Editor>-<Key>` of the one `interactionEditor` group, e.g.
`interactionEditor/MailEditor-Send`. Code names them only through
[InteractionEditorLabel](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/InteractionEditorLabel.scala)
(`InteractionEditorLabel.MailEditor("Send")`); labels several editors share use
`Editor-…`. Each key is a literal where the label is defined (a label object's
`val`, an enum case's parameter, a labels holder's field), never computed from
case names, and travels as a `LanguageMapContentId`, not a key string. Workbook
content stays in the workbook's group.

The texts on blocks themselves (the headers `if _`, `repeat _ times`, `set _ to _`, …) are templates in their own
`blockKeywords` group, one entry per
[BlockKeywords.Keyword](../../modules/core/shared/src/main/scala/it/evadid/vm/blocks/BlockKeywords.scala);
each run of `_` marks where a value goes in that language's word order. `AuthoredLanguageMapsSpec` checks that every
human language has every keyword with English's number of places.

Group directories and workbook keys are camelCase (`monksWorkbook/cardStoryOrderItem0`); lookup ignores case,
so this is for readability. Keys say what they hold (`sec2Ex1Instr3`, `towerTallyColumn0`) and, where a
factory builds them, follow one rule there: Monks derives a task's keys from a descriptive stem while its
element ID stays, and texts of the original compression edition are `source<DottedPath>`
(`CompressionExperimentView.sourceKey`).

The workbook chrome (navigation, jump rail, user menu, the shared feedback panel
and status icons) has its labels in `basic`, grouped the same way by component:
`basic/JumpRail-ToNextOpen`, named through
[WorkbookLabel](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/WorkbookLabel.scala).
[ui-label-keys.test.mjs](../../tools/dev/ui-label-keys.test.mjs) checks for both maps,
by these `<Enum>.<Part>("<Key>")` constructions, that every named label exists in
German, English and Danish and that every entry is named.

## Model

[LanguageMapContent](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/LanguageMapContent.scala)
is text (`Plain`, `Template`, `Markdown`, `Html`), an image or code for one programming
language; its JSON is the authored vocabulary above. Files are read into
[ParsedTriples](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/serialization/abstractions/ParsedTriples.scala)
of `LanguageMapEntry(contentId, human LanguageScope, programming LanguageScope, content)`
(`LanguageMapEntry.authored` reads one authored value; code is for its own language, text
for its variant's language or all of them); later sources replace entries with the same
content ID, human-language scope and programming-language scope.
`LanguageMapContent.writeAuthored` writes one key's entries of a human language back as one
value, so the workbook editor's download keeps variants it does not edit.

[LanguageMap\[K\]](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/LanguageMap.scala)
is a list of scoped entries. A [LanguageScope](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/LanguageScope.scala)
names one language of a dimension or `AllLanguages`; a specific entry beats a
language-independent one. In-code maps use the same structure (`universalMap`,
`mapBasedLanguageMap`).

The viewer's [LanguageSelection](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/LanguageSelection.scala)
holds one human and one programming language. [LanguageKey](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/LanguageKey.scala)
orders the keys tried for it: human maps try the selected language, then English;
authored maps are keyed by `HumanAndProgrammingLanguage` and try every human
candidate for the selected programming language before Python. A new dimension adds
a selection field, a key type and its `LanguageKey`.

## Selection and display

- `WorkbookMetadata.languages` is a [LanguageConfig](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/LanguageConfig.scala):
  offered human and programming languages and optional defaults (programming
  fields are omitted for other subjects). Opening a workbook selects, per
  dimension, its default, else the current language if offered, else English or
  Python if offered, else its first language. The selection is page state only.
- `HomepageControl.programmingLanguage` is the shared programming-language `Var`.
  Every [CodeView](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/code/eva/CodeView.scala)
  shows tabs that set it, and the Eva editor converts the answer to it and sets it
  from its own tabs, so one choice applies everywhere. Both use the shared
  `HtmlTabbedElement` with a `ProgrammingLanguageTab` (icon and untranslated name).
- The flags offer only languages with some translation; a partly translated one is
  greyed out and names its share. [TranslationCoverage](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/language/TranslationCoverage.scala)
  defines this once: a language's entries among English's (the fallback) in the
  groups the page shows (`HomepageInfo.shownLanguageMaps`: `basic`,
  `interactionEditor`, `login` and the groups of the open workbook's title and contents
  (`Workbook.languageMapIds`), or the catalogue's without a workbook; not those only some
  pages name in code, such as `workbookEditor` and `sitePage`); complete
  from 95 %.
- Read content with `HomepageSignalInfo.contentSignal(id)` or its text with
  `textSignal(id)` (`textSignal(id, values)` fills a template). All of them, and core
  through `ExecutionContextInformation.languageTexts`, read the one lookup
  `LanguageTexts` (`HomepageSignalInfo.texts`); see [language-map texts](language-map-texts.md).
  Templates (`_`) are the only syntax for values: never `{name}` or `.replace`.
- [WorkbookContentView](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/displayRenderer/WorkbookContentView.scala)
  is the **only** pipeline that renders content blocks (`ContentDisplay`, choice
  options, …): text in its format, images as an `HtmlImageElement` (picture and caption), code in a
  `CodeView` whose tabs list the languages the entry has code for. Renderers call
  it with a content ID or `WorkbookContent` and never convert content themselves;
  a new content kind is added there. Short labels inside controls (legends, table
  cells) use `InlineMarkdown`.
- Language tabs (`CodeView`, the Eva editor) appear only when there is a choice:
  a single language shows no tab list (`HtmlTabbedElement.tabListIfChoice`).
- `CodeView` shows Snap! as the block preview and other languages as read-only,
  light CodeMirror; `CodeView.selectedProgram` converts an exercise's answer
  asynchronously to the chosen language if the exercise offers it, else to its
  first language.
- Large programs are never previewed whole. [ProgramEntryPoint](../../modules/core/shared/src/main/scala/it/evadid/vm/editing/text/ProgramEntryPoint.scala)
  decides per language where a program starts: Java's `main` method, else its
  main class; Python's `main` function, else the module code; Snap!'s
  green-flag scripts. Previews show that part, and the Java and Python editors
  open there; no other code chooses it.

The test workbook's “Code in several programming languages” section shows a
Caesar cipher in each language.
