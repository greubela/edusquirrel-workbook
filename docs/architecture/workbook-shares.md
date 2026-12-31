# Workbook shares and the class overview

A learner shares the answers of one workbook with a confirmed teacher; the teacher's class overview reads the latest
answers of everyone who shared that workbook with them. Look and behavior: [class overview](../lookandfeel/class-overview.md).

## Data and commands

- **Share.** [`WorkbookShare`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/share/WorkbookShareCommands.scala)
  (workbook, learner, teacher, since) is one row of `workbookShare` in the backend database
  ([setup.sql](../../deployment/database/setup.sql)), keyed by learner, teacher and workbook; deleting an account deletes
  its shares. The workbook is the history `scenario_id` of the `edusquirrel` application.
- **Commands** (`WorkbookShareCommands`, all `requiresLogin`, handled by
  [`WorkbookShares`](../../modules/server/src/main/scala/it/evadid/server/share/WorkbookShares.scala) on the signed-in
  account): `share-workbook-request` names the teacher by mail address or, failing that, user ID and answers
  `ShareOutcome` (shared, also when the share existed; unknown account; not a teacher; own account);
  `list-workbook-shares-request` and `revoke-workbook-share-request` act on the learner's own shares;
  `class-answers-request` answers the shares of a workbook with the teacher and their learners' latest answers.
- **Access.** The server is the only gate: only an account whose `teacherVerified` is set receives shares and reads a
  class, checked in the database on every request, not by the token's claims. A teacher whose confirmation is withdrawn
  still opens the overview until the next token, but reads nothing.
- **Reading a class.** One read per opening or refresh: the client names the keys of every interaction of the workbook
  (`SharedAnswers.keys`), the server asks its relational history layout for each shared learner's latest answer with
  its feedback (`HistoryQuery.Latest`, `SYNC_SETTLED`) through `HistoryDatabase`. The teacher therefore sees what an
  online account synchronized to the server: settled answers, not text still being typed; local profiles cannot share.
- **Judging answers.** [`SharedAnswers`](../../modules/core/shared/src/main/scala/it/evadid/workbook/review/SharedAnswers.scala)
  reads each history as a submitted one (`SubmittedInteraction`) and gives a task's progress by the rule of the section
  menu (`InteractionProgress.of` over `GradedPart.in`), so the overview's points match the learner's own.

## Client

`WorkbookShareControl` (`fullInfo.workbookShares`) sends the commands. The user menu
([`DropdownMenuControl`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/DropdownMenuControl.scala))
offers sharing to signed-in online accounts (`WorkbookShareDialog`) and, in its navigation, the class overview to
confirmed teachers (`ClassOverview` on its own page `tool/class-overview/?workbook=<catalogue id>`, `ClassOverviewAddress`,
`ClassOverviewStartup`, in the site pages' frame `SitePage`, so editors open from it in full screen as on the workbook page); the account page lists and revokes shares. Section points take their progress
as a parameter (`SectionMenu.taskPoints`), answers their preview from `AnswerPreview` (the renderers' own views on a copy, see
[renderer boundary](workbook-interaction-architecture.md#renderer-and-editor-boundary)), shared with the submission review.

## Open

- Learners who synchronize only to the blob layout are not read.
- Assignment boards, slideshows and find-line exercises have no view of a copy; their answers show as text.
