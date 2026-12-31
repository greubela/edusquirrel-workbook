# Workbook definitions and session exports

Definitions and saved answers have separate serialization contracts: a definition
needs its element graph; a history needs its `InteractionFormat`, not that graph.
This allows servers to exchange histories for workbooks they do not know ([interaction formats](interaction-formats-and-histories.md)).

| Class | Responsibility |
| --- | --- |
| [`SerializedWorkbook`](../../modules/core/shared/src/main/scala/it/evadid/workbook/serialization/SerializedWorkbook.scala) | Root ID and each element definition once, with children and section prerequisites; rejects conflicting IDs |
| [`WorkbookElementFactory`](../../modules/core/shared/src/main/scala/it/evadid/workbook/serialization/WorkbookElementFactory.scala) | Encodes element definitions and resolves graph references when reconstructing them |
| [`SessionData`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/SessionData.scala) | Save time, user identity, public user configuration, workbook definition and `Map[SyncContext, InteractionHistoryJson]` |
| `WorkbookUserDataAnalyzer` / `UserSessionControl` | Export/download and login/import orchestration |

Element classes never derive their own codec: `Workbook`, `WorkbookSection` and `ColumnPanel` delegate to the
`WorkbookElement` graph codec, so nested elements and prerequisites travel with the root, and the concrete reader checks
the root kind.

```scala
import it.evadid.workbook.elements.structure.Workbook
import upickle.default.*

def workbookToString(workbook: Workbook): String = write[Workbook](workbook)
def workbookFromString(json: String): Workbook = read[Workbook](json)
```

A definition is read as far as it can be, like a history is read event by event: an element that cannot be read
(unknown type, malformed field, a reference to a missing entry, into a cycle or to an element of a type its place does
not take) becomes an [`UnreadableElement`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/display/UnreadableElement.scala)
with its `SerializedException`. Where a place takes only a specific type (the workbook's sections, section
prerequisites, a stage's exercise), the referencing element becomes unreadable in turn; an unreadable root fails the
whole read. Factories report failures as `Either`, so the parser decides this in one place
(`WorkbookElementFactory.parseAllAsMap`). An unreadable element keeps its saved entry and the entries it references
(found by the written form of a reference, whatever its type) and `SerializedWorkbook.fromElement` writes them back
unchanged, so that a saved definition looks as it did before it was opened and one migration covers both. It shows its
saved JSON and holds no interactions; the workbook editor names such elements when it opens a draft. A session file
whose saved definition holds unreadable elements continues in the current definition of its workbook where there is
one (`SessionData.readFile`), like a file of the version deployed for the GdP course.

A generic root uses `write[WorkbookElement]`/`read[WorkbookElement]`. This is the **definition** only; answers and
feedback travel in `SessionData`, which holds each interaction's history and no credentials:

```scala
import it.evadid.homepage.control.model.HomepageInfo
import upickle.default.*

def exportSession(info: HomepageInfo): Option[String] =
  info.toSessionData.map(data => write(data))
```

`toSessionData` returns `None` without a workbook or user. Importing (`UserSessionControl.tryContinueWithSessionFile`)
signs in as the session's user if needed, opens the session's workbook (the open one if the ID matches, else the stored
definition) and restores only histories whose context names that workbook, so element IDs reused across workbooks never
mix. `restoreHistory` discards and logs a record with another format, an unreadable payload or a state the exercise
rejects; invalid file JSON fails the import. Only the current schema is read, with one exception: a file whose stored
definition does not read (an element type the registry does not know, or the GdP version's definition) continues in the current definition
of its workbook, with its histories, user and configuration (`SessionData.readFile` through `GdpDeployedData.session`);
a workbook without a current definition then fails.

`WorkbookSerializerSpec` covers round trips (JSON, MessagePack, nesting, prerequisites, wrong roots, definition/history
separation), `WorkbookDefinitionsSpec` every authored workbook, `PersistedHistorySnapshotSpec` a saved history of every
format, and `SessionFileJourneySpec` continues a downloaded session file in a fresh page with nobody signed in:

```sh
sbt 'coreJVM/testOnly *WorkbookSerializerSpec'
sbt 'coreJVM/testOnly *WorkbookDefinitionsSpec *PersistedHistorySnapshotSpec' 'client/testOnly *SessionFileJourneySpec'
```

## Client ownership

Call the owners directly: `FullInfo.userSessionControl` (authentication, user transitions, which reset feedback and
bindings when the person changes), `UserSessionStorage` (browser persistence), `workbookNavigationControl` (workbook and
section) and `displayControl` (display and language).

## Session submission

A `WorkbookSubmissionElement` renders [HtmlSubmissionForm](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/HtmlSubmissionForm.scala):
name and address fields in the login style, prefilled only for online accounts. Its button
sends `HomepageInfo.toSubmissionBy(submitter)` for a new, never-registered user built from
those fields: every current history under its bound context and a local-only configuration.
It does not sign in, switch users or change bindings, and sends no backend token, so
submissions stay out of the account and history tables.

`SubmissionCommands.submitSessionCommand` (`submit-session-event`) carries
`SubmitSessionEvent(sessionData)` and needs no account. The backend logs it in
`submissionLog` ([database guide](database-setup-and-connections.md#logging-and-proxy-addresses)), then
[SessionSubmission](../../modules/server/src/main/scala/it/evadid/server/events/submission/SessionSubmission.scala),
which accepts each mail address once per minute ([backend contracts](backend-server.md#contracts)):

1. derives a [SimpleSubmission](../../modules/server/src/main/scala/it/evadid/server/events/submission/SimpleSubmission.scala)
   from the session's [SubmittedInteraction](../../modules/core/shared/src/main/scala/it/evadid/workbook/reports/SubmittedInteraction.scala)s:
   the claimed user and request address, plus the latest answer and combined authored-grader
   status of each answered interaction of the session's own workbook, in workbook order, as the page and the review
   report them (`SubmittedInteraction.report`, an `InteractionReport`), and the numbers of the workbook's interactions and of those
   with graders; unreadable histories are logged and left out. Both mails state how many tasks were
   answered, are missing, and were graded correct out of the graded ones;
2. mails the full credential-free session (`.eva`, importable via session continuation once
   unzipped) and the summary to the archive address (`SUBMISSION_ARCHIVE_MAIL`); failure fails the command;
3. mails the summary to the session's address, only if it is one plain address. The response
   reports the number of summarized interactions and whether this confirmation was sent.

Each attachment is its own ZIP named like every download (`InfoUtil.downloadName`: time of receipt, then submitter;
`2026-11-28_10-05-09_WorkbookSubmitted_Erika_Musterfrau.eva.zip`; histories shrink about tenfold). Logging a session larger
than the database's `max_allowed_packet` only warns; the mails are still sent.

Coverage: `HtmlSubmissionFormSpec`, `SessionSubmissionSpec`, `BackendCommandHttpSpec` and `UserAccountMysqlSpec`.

## Grading submissions

The grading page `homepage/tool/review/`
([SubmissionReviewPage](../../modules/client/src/main/scala/it/evadid/homepage/webElements/review/SubmissionReviewPage.scala))
reads submitted `.eva` files, ZIP archives of them and the archive mails' `.eva.zip` attachments in the browser, each with
`SessionData.readFile` (deployed GdP files included) and continued in the current definition of its workbook. A workbook
is graded only if its factory names a [ReviewScheme](../../modules/core/shared/src/main/scala/it/evadid/workbook/review/ReviewScheme.scala)
(Monks: [MonksReviewScheme](../../modules/core/shared/src/main/scala/it/evadid/workbook/content/MonksReviewScheme.scala)):

- [SubmissionReview](../../modules/core/shared/src/main/scala/it/evadid/workbook/review/SubmissionReview.scala) gives per
  interaction the latest answer, whether it is finished (`GradingSummary.finished`, as the workbook page reports it), the
  failed checks before it passed (`CheckReport`) and the answer as text (programs as source, other answers as JSON). A
  submission was written before the update when an answer is still held as the deployed version wrote it
  (`GdpDeployedProgram.isDeployed`).
- Criteria decide from these facts where they can; answers whose grader references changed with the update are graded
  again with current graders, queued while further files are read (`ReviewScheme.regrade`); a check that ends in an
  error leaves its criterion open (`ReviewFacts.passedAgain`). An unreadable history's latest answer is shown as saved
  (`AnswerText.saved`); a history counts as unreadable here also where reading left out an answer
  (`SubmittedInteraction.history`), so that no earlier answer is reviewed in its place, and the criteria showing it stay open (`ReviewedSubmission.automatic`). A scheme may regrade
  with checks of its own that learners never meet (`ReviewRegrade.checks`; `ReviewChecks`: a method draws nothing,
  draws only through recursion, or the program's start makes given calls). The others stay open for the reviewer, who steps through submissions and
  criteria or jumps to the next open one (also after each mark, if chosen) and marks them met or not ("Automatisch"
  removes the mark). Programs show the workbook overview's preview beside their text
  (`HtmlProgrammingExerciseRenderer.answerPreview`).
- [ReviewSheet](../../modules/core/shared/src/main/scala/it/evadid/workbook/review/ReviewSheet.scala) builds the table, which
  [Spreadsheet](../../modules/core/shared/src/main/scala/it/evadid/core/util/io/Spreadsheet.scala) writes as ODS (with a
  sum formula) or CSV.
- A review in progress is saved as a ZIP ([ReviewArchive](../../modules/core/shared/src/main/scala/it/evadid/workbook/review/ReviewArchive.scala)):
  the loaded files as loaded, and `review.json` with marks, notes and each answer graded again as a history of its
  gradings (`InteractionReview.regradedHistory`). Loading it reads the files again and restores those gradings instead of
  running them.

Coverage: `SubmissionReviewSpec`, `ZipArchiveSpec`, `GdpDeployedSessionSpec` and `PersistedRecordSnapshotSpec` (`review.json`).
