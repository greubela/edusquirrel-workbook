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

A mail's sender name, subject and body are `MailText`s: an authored mail's language-map entry (`Entry`, the
phishing mails' in `phishingMails`), or what a learner wrote (`Written`, saved as a plain string). Sender address, date and link targets stay as written, since learners check exactly those. The client reads
the texts in the page's language (`MailViewer.texts`); a reply quotes them as they read now.

`MailPreview(elementId, mail, account, imageDirectory)` shows one mail alone, read-only: `HtmlMailPreviewRenderer`
puts the simulator's reading pane and status line (`MailViewer`, shared with `MailboxEditor`) in a `ContentFrame`,
which enlarges it. Pointing at a link shows its target as in the mailbox; nothing is saved.

`MailboxInteraction.solution` is the sorting exercise's answer in order: each folder mails are expected in, in the
mailbox's order, with its mails. `MailSortingSolution(elementId, mailbox)` shows it for teachers, by the id of a mailbox
of the same workbook, with the folders' names and the mails' subjects in the page's language; the solution and the
grading read the same `expectedFolder`s. Where the workbook holds no mailbox by that id it shows nothing;
`WorkbookDefinitionsSpec` checks that each built-in workbook's solutions find theirs.

`MailboxFormat` saves `MailboxState`: what the learner did, as facts (mails lying elsewhere than at the start, read and
sent mails, checked links, followed links with whether they were checked before, opened attachments). It holds neither
the task's mails nor actions with times; those are the history's. So moving a mail back or marking it unread gives the
earlier answer again, and the task looks untouched, while a followed link stays. `Mailbox(mails, state)`
(`MailboxInteraction.mailbox`) joins the task's mails with the answer: it derives folders and the sorting result and
makes every change; one that does not apply changes nothing. `validateState` rejects answers that do not fit the mails.
`MailFolder` values persist as explicit names. Folders are exclusive; deleting moves to Trash, and Marked means a genuine
message requiring action.

## Grading

A mailbox with expected folders has two graders that run on the learner's check
in the shared feedback panel: `MailSortingGrader` (required; final placements, so
repeated actions cannot inflate the result) and `MailLinkCheckGrader` (optional;
no link ever followed without checking it first; it reads the history, so that reset
or a step back does not undo a click). Each reports its `MailboxGradingInfo`,
which `InteractionFeedbackView` turns into feedback text; `wrongParts` marks the
misplaced messages until the answer changes. Sent messages have no expected
answer, and a practice mailbox without expected folders is not graded.

## Editor

`HtmlMailboxRenderer` opens `MailboxEditor` fullscreen through `TaskEditorShell`, beside the task's Test and Tipp
tabs; the editor itself knows nothing of grading.
In its line the task shows the mailbox small (`MailboxLists.preview`): a click on a folder switches to
it, a click on the messages opens the editor in the folder shown. Preview and editor share the folder list and the message
list (`MailboxLists`) and the folder chosen last, which the renderer holds as view state; until one is chosen they start
in `Mailbox.openingFolder`, the first that holds messages, so a sorted mailbox does not show an empty inbox.
`MailboxEditorController` turns UI actions into changes of the bound answer Var.
A link hover is recorded only once the pointer or keyboard focus has rested on it
for `MailLink.checkMillis` without a click, so pointing on the way to a click is no
check; `uncheckedLinks` lists links followed while their destination was not checked in
that mail. Selection and unsent drafts are transient; closing discards
unsent work. Sending only records a plain-text message in the local Sent folder.
There is no mail transport.

## Teaching content boundary

The mail records come from the original's `E-Mail-Simulation/skripts/mails.py`; they are edited in
`PhishingMailboxData`, not in the original. The mails' texts are entries of `phishingMails` in German, English and Danish; translations keep each mail's warning
signs (slips, pressure, impersonal greetings). Local images remain teaching
assets in German.

Mail HTML is rebuilt from an allowlist. Active content and remote resources are
excluded. Links expose their exact destination but only show simulation notices;
attachments are inert labels and never download or execute. Local raster images
must resolve within the validated teaching-asset directory. Restored messages go
through the same rendering boundary.

Compose validation keeps invalid drafts out of saved state. Reply/forward retain
context while producing plain-text local messages.

## Verification

Shared JVM/JS tests cover the mailbox's changes, graders and serialization; client
tests cover drafts, selection, action gating, hover recording and the
fullscreen check through the shared feedback panel. Browser checks cover actual mail
content, inert links/attachments, hostile restored HTML and persistence.

```sh
sbt buildClientDev buildWorkerDev
npm run test:workbooks -- mail-simulator
```

The wider Phishing edition: [phishing workbook](../lookandfeel/workbooks/phishing.md); remaining source-content gaps: [migration inventory](../project/digital-workbook-migration.md).
