# Messages: where they appear and how they are worded

The model behind these rules (diagnostics, consequences, severities, translations) is in
[messages](../architecture/messages.md).

## Where each appears

| Place | Shows | Never shows |
| --- | --- | --- |
| **Text** (underline + gutter sign) | Diagnostics of the shown state: Error red, Warning yellow (its sign orange), Info neutral; silent warnings only while the setting enables them, else invisible. After a short pause while typing ([latest results](../project/latest-results-while-typing.md#ux)). | Consequences of actions not taken |
| **Action** (tab, Run, green flag, commit/normalize button) | Its `Consequence`: disabled with the errors when blocked, warning icon with the changes, nothing when unchanged. Tooltip and accessible description carry the same list. | Diagnostics unrelated to the action |
| **Dialog** | Questions before an action that rewrites the answer (language dialog, pseudo answer, import): the same `Consequence` as the action shows. | Ongoing state of the code |
| **Notices row** (toolbar) | Only the outcome of an action the student just took: a failed switch or download, or a switch/normalize that changed code. Dismissible; gone when the answer changes. | Diagnostics, questions already shown as dialog |
| **Result views** (console, preview, debugger) | `LatestResult.Outdated(reason)` with the first error. | Their own copy of a message |

The signs are those of roads, the same everywhere: a warning is an orange triangle (`UiIcon.Warning`), an error a red
octagon with an exclamation mark (`UiIcon.Error`), also where an action is blocked.

In the text:

- A line has one gutter sign for its errors and warnings, that of the worst. Hovering it shows a box each: the
  warnings in yellow, below them the errors in red. Information has a sign of its own with a neutral box.
- A message that knows its code underlines it too. One known only to be somewhere in a statement marks nothing in the
  text: its sign stands on the statement's first line.
- Moving the cursor to a line says the messages of its sign to a screen reader, as the gutter is hidden from it.

Consequences per action:

- **Run**: runs optimistically, as far as the code goes. Blocked only when nothing can run. The written
  Python of a run puts a call that raises at each unsupported or unreadable part, so the run stops there and the
  console shows it like any runtime error ("Angehalten bei Code, der nicht ausgeführt werden kann: args"). Run shows the warning sign with the
  errors ("Hält an, wenn erreicht: Zeile 4: …") and the reading changes running relies on; these are the same
  reading-change warnings the text shows, as plain warnings without a "Sprachwechsel:" prefix.
- **Switch to L**: errors → blocked; else what reading *and writing L* change. Writing changes appear only here, not
  in the gutter. The notices row after the switch tells the switch's result the same way
  (`ProgrammingStateConverter.consequence(source, result)`), so it lists what the tab listed.
- **Download in L**: as switching to L; in the program's own language blocked by its syntax errors only, else
  what normalizing changes; valid code that has no shared form is saved as written.
- **Normalize**: the `Normalization` changes. Like every action that changes code, the button carries the warning sign
  with its change list.

Rule for actions: an action whose `Consequence` is `Changes` shows the warning sign and the list (tab, Run, green flag,
Normalize); `Blocked` disables it with the errors; `Unchanged` shows neither.

## Wording

One format (client) for every list item; `EvaConversionTexts.errors` is the one format of error lists (blocked tab,
language dialog, Run, import dialog):

```
{Definition}, Zeile {n}: {code} – {message}
Main.draw(int), Zeile 4: n++ – wird zu n = n + 1.
```

- A heading says the situation, the items say what and where: "Kann nicht ausgeführt werden:",
  "Der Wechsel nach Python ändert:", "Zum Ausführen wird dein Code so umgewandelt:".
- Messages are one sentence from the student's view: what happens and, for errors, why it is not supported.
  No class names, no "intrinsic", no English fallbacks in views.
- Errors say what to do where it is clear ("Bitte die Syntax prüfen."); unsupported ones state the reason from
  `UnsupportedReason`.

## Notices row after an action

(D4) A switch or normalization that changed code, and a failed switch or download, show one line in the notices row, expandable with a
native `<details>` (keyboard and screen reader for free), in the same list format as the tab tooltip before the switch:

```
⚠ Nach Python gewechselt – Änderungen: 3  ▸                                    ×
  • Main.draw(int), Zeile 4: n++ – wird zu n = n + 1.
  • Main, Zeile 2: private – geht verloren: Python kennt keine Sichtbarkeit.
⛔ Wechsel nach Python nicht möglich – Zeile 7: while-else wird nicht unterstützt.         ×
⛔ Herunterladen nicht möglich: Das Programm hat keine Java-Klasse zum Exportieren.        ×
```

- A failure is always expanded; a failed switch's place is also underlined in the code.
- Normalizing gets the same row ("Normalisiert – Änderungen: n", `EvaEditor-Normalized`); the commit button tells Eva
  through `EvaEditorContext.normalized`.
- Line numbers refer to the text *before* the action, which the row makes clear by quoting the code.
- Writing changes are visible after a switch only here, so the row stays until the student closes it or changes the
  answer.
