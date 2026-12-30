# Compression workbook

The catalogue offers the workbook at `homepage/workbook/compression/`. Lesson content and its corrections of the source:
[compression lesson content](../../lookandfeel/workbooks/compression.md).

## Structure and state

The workbook builds its seven chapters with the shared workbook application, language maps and
interaction history: written questions, capacity calculators, text/image experiments and file simulations. Materials and
the illustrations are in `resources/workbookresources/compression/`; a task that uses materials starts
with a `materials` node that shows their download links. Models, algorithms and the interaction live in
[`interactions/compression`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/compression), browser
controls (and browser image APIs) in
[`editor/compression`](../../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/compression); the factory
supplies text and scenarios, editors never read workbook content.

Experiments work in the workbook line. The run-length and image-block experiments also open
the same view in the fullscreen editor (one state, two views); the storage simulators show a card with their storage
map and open the fullscreen editor. An experiment's challenges (run-length text 2.2, "Was nimmt das Auge wahr?" 4.3) are
`CompressionChallengeGrader`s, one per `CompressionChallenge`: an `AnswersInHistoryGrader` whose single condition is
met once some recorded state reached it, so the experiment's state holds only its settings and the verdict appears in
the shared feedback (rail and side panel), not in the editor. Written answers can carry the author's hint cards
(`hintCards`, shown through the shared `HintCardScaffolder`). A storage simulator records what its last measure did
(`FileChange`: bytes saved, metadata removed) on the state it produces, so the summary names it until the next measure. Accepted values survive navigation and reload,
invalid numeric drafts stay local, playback stops on unmount and the slideshow position derives from the history. The
workbook ID is `CompressionWorkbook`.

## Maintenance and validation

The native content (`CompressionSourceContent`, `CompressionSourceData`) and its language maps are maintained by hand;
their keys are dotted paths (`CompressionText.sourceKey`), which challenges use as well. Within a task, texts that
follow each other form one HTML entry (paragraphs, quotes, lists); untitled openers and bridges join the task they lead
into, and technical terms are `<abbr title="…">`. The six JPEG illustrations are static images.
`OriginalCompressionFixtures` holds recorded reference storage operations; the shared JVM/JS tests
check that the native simulation reproduces them, so a change to the simulation rules must keep them or replace them
deliberately.

```sh
sbt 'coreJVM/testOnly *CompressionExperimentSpec'
sbt 'coreJVM/testOnly *WorkbookDefinitionsSpec'
npm run test:static
```
