# Icons

The icon files and what they stand for. The rule that every icon is a `UiIcon` and how tabs draw them is in
[controls and layout](controls-and-layout.md#tabs).

### Icons

Every icon is a `UiIcon` file in `resources/icons/`: the info panel's sync clouds (`sync-*`), grading hands
(`grading-*`) and hint bulbs (`scaffolding-*`), the feedback panels' status and action icons (`feedback-*`), the
uncommitted pencil `uncommitted`, the step navigator's arrows `step-first`, `step-previous`, `step-next`,
`step-last`, the close cross `close` and the chat's `help`. Status icons keep their size classes. SVG that draws content (plots,
diagrams, turtle drawings, block shapes) is no icon and stays inline. The language picker's flags (`flag-de`,
`flag-en`, `flag-es`, `flag-dk`, `flag-ru`, `flag-uk`, `flag-tr`, `flag-fr`) are logos with their fixed colours, named
per language in `LanguageSelectionLine.flag`; the chat's fallback avatar is `avatar`.
