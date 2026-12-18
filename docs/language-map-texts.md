# Language-map texts: one way, one syntax (design)

Status: **implemented** (PR 1015). Builds on [messages](messages.md) (`MessageText`, PR 1008). Decisions are
marked **(T?)** and listed at the end.

## Today

| Way | Where | Problem |
| --- | --- | --- |
| `HomepageSignalInfo.contentSignal` / `textSignal` / `texts` | client, ~200 calls | the intended way; placeholder `[id]` while a map loads |
| `LanguageMapIdResolver` (`Future`) | core graders, LLM prompts, `WorkbookContent.getInLanguage`; client `FullInfo.scala:118`, `HtmlGptTextfieldInteractionRenderer` | a second lookup on the same store; **throws** when the map is not loaded |
| `WorkbookContent.getInLanguage` vs. `contentSignal(content)` | core / client | the rule for combined and named content twice |

| Syntax | Where |
| --- | --- |
| `_` (`LanguageMapContent.Template.filledIn`, `textSignal(id, values)`) | `{"template": …}` entries, `blockKeywords` |
| `{name}` by hand: 74 × `.replace("{x}", …)`, `LabelSelection.fill`, `FeedbackPresentation.fill` | 35 client files |
| `{name}` in `MessageText.in` | ~225 `Message-*` entries (PR 1008) |

In addition, 16 renderers and editors have a private `textFor(key)` (or `localized`, `labelText`) that builds an id from
a hard-coded group prefix (`"digitalWorkbooks/" + key`).

## Design

### One lookup, read as a signal

- Core gets one pure lookup, `LanguageTexts`: the loaded maps and a `LanguageSelection` → `id => LanguageMapContent`,
  with the one fallback (the loading text while a map loads, `[id]` when it has no entry). `LanguageTexts.content(workbookContent)`
  defines combined, named and map-based content once; the client's `contentSignal(content)` uses it.
- Client: `HomepageSignalInfo.texts: StrictSignal[LanguageTexts]`; `contentSignal`, `textSignal`, `messageSignal` and
  `messages` derive from it.
- Core code that needs text outside a view (LLM prompts, a test's public description, programming hints) gets
  `ExecutionContextInformation.languageTexts: Option[ObservableValue[LanguageTexts]]`, which the client feeds from that
  signal (`FullInfo`). `LanguageMapIdResolver` and `getInLanguage` are gone; nothing throws for a missing map **(T1)**.
- Client views read the signal (`HtmlGptTextfieldInteractionRenderer` takes its current value).

### One syntax: `_`

- Every text with values is a `{"template": "…"}` entry; each run of underscores is filled by the next value, as
  `blockKeywords` do. `{name}` is gone from the maps. The one filler is `LanguageMapContent.filledIn` (on a `Text`, and
  as a string extension for a template already read as text); a missing value shows as `[?]`.
- `MessageText.Entry(id, args: Vector[MessageArg])`: arguments by position, not by name **(T2)**. `MessageText.in`
  fills through `Template.filledIn`, so core and client share one filler.
- The 74 `.replace` calls, `LabelSelection.fill` and `FeedbackPresentation.fill` become `textSignal(id, values)` /
  `LabelSelection.formatted(…)` with `Seq[String]` values.
- Word order: values come in one order for all languages. Of 158 entries with placeholders, only two reorder them
  (German `Message-ModulesMergedInto`, `Message-ModulesWrittenAs`); they are reworded **(T3)**.
- A literal underscore in a template is passed as a value (none exists today).
- One exception: `ProgramDataTestGrader.publicDescriptionArguments` stays a name → value map, because deployed answers
  store it; its values fill the template sorted by name (`descriptionValues`).
- `AuthoredLanguageMapsSpec` checks, for every template, that each language has English's number of places (today only
  `blockKeywords`), and that no non-template entry is filled.

### Group prefixes

The private `textFor(key)` helpers become label holders like `WorkbookLabel` / `InteractionEditorLabel`, one per group
they read (`WorkbookContentLabel.DigitalWorkbooks("evacuationTitle")`, also `BlockchainWorkbook`, `CompressionWorkbook`), so `ui-label-keys.test.mjs` checks their keys too **(T4)**.

## Plan

1. After PR 1008: `MessageText` with positional arguments, its entries as `_` templates (with the messages thread).
2. The 74 `.replace` calls and both `fill`s; maps converted; spec extended.
3. `LanguageTexts` in core, client signal on it, `LanguageMapIdResolver` and `getInLanguage` removed.
4. Label holders instead of `textFor` (if T4).

## Decisions

- **T1** Core reads texts through `ExecutionContextInformation.languageTexts`, fed by the client's signal; the throwing
  `Future` resolver goes. *Agreed.*
- **T2** `MessageText` arguments by position (`_`), not by name. *Agreed.*
- **T3** Same value order in every language; the two German messages are reworded. *Agreed.*
- **T4** Label holders per group instead of private `textFor` helpers. *Agreed.*
