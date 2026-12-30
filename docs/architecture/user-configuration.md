# User configuration

How settings reach the editors and pages, and where each kind of setting lives.

## Sources

A setting can come from three places:

- **The user's configuration**
  ([`UserConfig`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/user/UserConfig.scala)):
  the one central state of everything the user has set, saved with their profile. It holds the current settings
  (e.g. whether flowcharts are shown, `structureEditorConfig`; the simulators' playback, `evacuationConfig`) and the
  user's preferences (preferred languages and level). It never stores what a task prescribes.
- **What a task prescribes**: the exercise's own configuration, such as a find-line task's fixed view or which part of
  a simulator an exercise shows ([`SingleExercise.Opened`](../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)).
- **What an address prescribes**: query parameters of a page, such as a simulator page's `mode`
  ([`SimulatorMode`](../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SiteRoute.scala)).

Task and address restrictions are constructor parameters of the editor (or values of its task). The editor uses them
and does not write them to the user's configuration, and they have no field there.

## One place to change, convenience views

The settings dialog of the user menu
([`SettingsPage`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SettingsPage.scala))
is the central place to change current and preferred settings, grouped by domain (languages, editors, running
programs, evacuation, saving, teaching).

For convenience a few settings can also be changed where they matter: the language and programming language in the
workbook's side bar, and an editor's settings in its settings tab
([`SettingsSideTab`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SettingsSideTab.scala),
the part of the settings page the editor names in `Editor.settings`). Such a view is another way to the same value,
never a copy: it reads and writes the same `Var`, a view of the user's configuration in `HomepageControl` (e.g.
`structureEditorConfig`, `evacuationConfig`). Keep these extra views to the most important settings.

An editor that lets a control change a setting there too (the flow simulator's strategy in its Simulate tab) writes
the same `Var`.

## Open design question

The current language and programming language (`HomepageInfo.languageSelection`) and the open workbook's level
(`HomepageInfo.level`) live beside the user's configuration, not in it: `UserConfig` holds only the preferences, and
the workbook decides which of them it offers when it opens (`Offering.opening`, `WorkbookLevel.opening`).
Whether the current selection belongs in `UserConfig` too is open.
