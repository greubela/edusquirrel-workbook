# User configuration

How settings reach the editors and pages, and where each kind of setting lives.

## Sources

A setting can come from three places:

- **The user's configuration**
  ([`UserConfig`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/user/UserConfig.scala)):
  the one central state of everything the user has set, saved with their profile. It holds the current settings
  (e.g. whether flowcharts are shown, `structureEditorConfig`; the simulators' playback, `evacuationConfig`) and the
  user's preferences (preferred languages and level). A preference applies where the open workbook offers it: when the
  workbook opens, when it changes and when a user signs in (`HomepageControl.withUser`, for pages that open their
  workbook before the login is restored, such as the editor pages and the class overview). It also holds the actions
  the user has `learned` ([`LearnedAction`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/user/LearnedAction.scala)),
  recorded the first time they do them (`HomepageState.learn`) and read by hints that teach them, which then stop
  (`HomepageSignalInfo.learned`); the settings page does not show them. It never stores what a task or a workbook
  decides. The teacher mode (`teacherMode`, on by default) shows the material for teachers
  ([workbook boxes](../lookandfeel/workbook-boxes.md), [task chat](../project/interaction-consolidation.md)); it acts,
  and the settings page shows it, only for a [confirmed teacher](authentication.md) (`AccountStatus.usesTeacherMode`).
  The study mode (`studyMode`, off by default, offered to every user) asks the same short questions after each numbered
  task ([the study mode's questions](workbook-interaction-architecture.md#the-study-modes-questions)).
- **What a task prescribes**: the exercise's own configuration, such as a find-line task's fixed view or which part of
  a simulator an exercise shows ([`SingleExercise.Opened`](../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)).
- **What an address prescribes**: query parameters of a page, such as a simulator page's `mode`
  ([`SimulatorMode`](../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SiteRoute.scala))
  or whether a single exercise's page links its workbook (`showsWorkbook`, `SingleExercise.Address`).

Task and address restrictions are constructor parameters of the editor (or values of its task). The editor uses them
and does not write them to the user's configuration, and they have no field there.

## One place to change, convenience views

The settings dialog of the user menu
([`SettingsPage`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SettingsPage.scala))
is the central place to change current and preferred settings, grouped by domain (languages, editors, running
programs, evacuation, saving, study, teaching).

For convenience a few settings can also be changed where they matter: the language and programming language in the
workbook's side bar, and an editor's settings in its settings tab
([`SettingsSideTab`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SettingsSideTab.scala),
the part of the settings page the editor names in `Editor.settings`). Such a view is another way to the same value,
never a copy: it reads and writes the same `Var`, a view of the user's configuration in `HomepageControl` (e.g.
`structureEditorConfig`, `evacuationConfig`). Keep these extra views to the most important settings.

## Preferences and what a workbook offers

For the language, the programming language and the level `UserConfig` holds the user's preference. Which of them is
current depends on the workbook: it decides what it offers when it opens (`Offering.opening`, `WorkbookLevel.opening`),
and the current choice lives with the open workbook (`HomepageInfo.languageSelection`, `HomepageInfo.level`), not in
`UserConfig`.
