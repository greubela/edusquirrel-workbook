# Language-map texts: one way, one syntax

Every text from a language map is resolved one way and filled with values in one syntax. Builds on
[messages](messages.md) (`MessageText`).

## One lookup, read as a signal

- Core has one pure lookup, `LanguageTexts`: the loaded maps and a `LanguageSelection` → `id => LanguageMapContent`,
  with the one fallback (the loading text while a map loads, `[id]` when it has no entry). `LanguageTexts.content(workbookContent)`
  defines combined, named and map-based content once; the client's `contentSignal(content)` uses it.
- Client: `HomepageSignalInfo.texts: StrictSignal[LanguageTexts]`; `contentSignal`, `textSignal`, `messageSignal` and
  `messages` derive from it. Client views read the signal (`HtmlGptTextfieldInteractionRenderer` takes its current
  value).
- Core code that needs text outside a view (LLM prompts, a test's public description, programming hints) reads
  `ExecutionContextInformation.languageTexts: Option[ObservableValue[LanguageTexts]]`, which the client feeds from that
  signal (`FullInfo`). There is no second, `Future`-based resolver, and nothing throws for a missing map.

## One syntax: `_`

- Every text with values is a `{"template": "…"}` entry; each run of underscores is filled by the next value, as
  `blockKeywords` do. Maps hold no `{name}` placeholders. The one filler is `LanguageMapContent.filledIn` (on a `Text`,
  and as a string extension for a template already read as text); a missing value shows as `[?]`.
- `MessageText.Entry(id, args: Vector[MessageArg])` takes arguments by position, not by name; `MessageText.in` fills
  through `Template.filledIn`, so core and client share one filler. Client code fills with `textSignal(id, values)` or
  `LabelSelection.formatted(…)` and `Seq[String]` values, never with `.replace("{x}", …)`.
- Values come in one order for all languages: word a translation so it keeps English's order.
- A literal underscore in a template is passed as a value.
- One exception: `ProgramDataTestGrader.publicDescriptionArguments` stays a name → value map, because deployed answers
  store it; its values fill the template sorted by name (`descriptionValues`).
- `AuthoredLanguageMapsSpec` checks, for every template, that each language has English's number of places, and that no
  non-template entry is filled.

## Label holders per group

Renderers and editors build no ids from hard-coded group prefixes (`"digitalWorkbooks/" + key`). They use label
holders like `WorkbookLabel` / `InteractionEditorLabel`, one per group they read
(`WorkbookContentLabel.DigitalWorkbooks("evacuationTitle")`, also `BlockchainWorkbook`, `CompressionWorkbook`), so
`ui-label-keys.test.mjs` checks their keys too.
