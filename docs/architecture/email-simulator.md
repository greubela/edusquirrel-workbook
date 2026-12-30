# Email simulator

The mailbox is available at `homepage/workbook/phishing/`. The test workbook at
`homepage/workbook/design/` showcases the same messages with composing enabled.
It follows the shared [interaction architecture](workbook-interaction-architecture.md).

## Models and state

One element, `MailboxInteraction(elementId, mails, account, allowCompose, imageDirectory)`,
serves both sorting and local writing practice (`PhishingMailboxData.mailbox` and
`practiceMailbox` configure the phishing edition). Core code lives under
`modules/core/shared/src/main/scala/it/evadid/workbook/interactions/mailbox/`;
the editor under the client `webElements/editor/mailbox/` package and the renderer
`HtmlMailboxRenderer` under `workbook/htmlRenderer/interactionRenderer/mailbox/`.
Styles belong in `homepage/css/workbook/email-simulator.css`. Labels are
`MailEditor` entries of the [interaction-editor map](language-maps.md#interaction-editor-labels),
named through typed `label`s on `MailFolder`, `MailDraftError` and `MailNotice`;
the phishing edition's texts live in `phishingWorkbook`, those of the test workbook's mailbox in `digitalWorkbooks`.

`MailboxFormat` saves `MailboxState`: the initial `mails` plus the chain of
`MailboxEvent`s (open, mark unread, move, link hover, link click, attachment open,
send). Folders, read status, sent messages and results are derived by replaying
the chain; `withEvent` records only events that apply at their position, and
`validateState` rejects saved chains that do not replay. `MailFolder` values
persist as explicit names. Folders are exclusive; deleting moves to Trash, and
Marked means a genuine message requiring action.

## Grading

A mailbox with expected folders has two graders that run on the learner's check
in the shared feedback panel: `MailSortingGrader` (required; final placements, so
repeated actions cannot inflate the result) and `MailLinkCheckGrader` (optional;
no link followed without checking it first). Both report `MailboxGradingInfo`,
which `InteractionFeedbackView` turns into feedback text; `wrongParts` marks the
misplaced messages until the answer changes. Sent messages have no expected
answer, and a practice mailbox without expected folders is not graded.

## Editor

`HtmlMailboxRenderer` opens `MailboxEditor` fullscreen through `TaskEditorShell`, beside the task's Test and Tipp
tabs; the editor itself knows nothing of grading.
`MailboxEditorController` turns UI actions into events on the bound answer Var.
A link hover is recorded only once the pointer or keyboard focus has rested on it
for `HoveredOverLinkInMailEvent.checkMillis` without a click, so pointing on the way to a click is no
check; `uncheckedLinkClicks` lists clicks whose destination was not checked in
that mail before. Selection and unsent drafts are transient; closing discards
unsent work. Sending only records a plain-text message in the local Sent folder.
There is no mail transport.

## Teaching content boundary

`tools/dev/import-phishing-mails.py` imports the original Python message records
without executing the source module. Rerun it when intentionally updating the
examples. Original messages and local images remain teaching assets in German;
interface labels follow the selected workbook language.

Mail HTML is rebuilt from an allowlist. Active content and remote resources are
excluded. Links expose their exact destination but only show simulation notices;
attachments are inert labels and never download or execute. Local raster images
must resolve within the validated teaching-asset directory. Restored messages go
through the same rendering boundary.

Compose validation keeps invalid drafts out of saved state. Reply/forward retain
context while producing plain-text local messages.

## Verification

Shared JVM/JS tests cover event replay, graders and serialization; client
tests cover drafts, selection, action gating, hover recording and the
fullscreen check through the shared feedback panel. Browser checks cover actual mail
content, inert links/attachments, hostile restored HTML and persistence.

```sh
sbt buildClientDev buildWorkerDev
npm run test:workbooks -- mail-simulator
```

The wider Phishing edition: [phishing workbook](../lookandfeel/workbooks/phishing.md); remaining source-content gaps: [migration inventory](../project/digital-workbook-migration.md).
