# Plan: Methoden-Whitelist für Programmieraufgaben

Vorläufiger Stand vom 14.12.2026. Arbeitsfassung: [Claude Doc](https://claude.ai/artifact/HEyXXm6orCZfnTVikyvYQb).

Empfehlung: Erlaubte Änderungen werden ein sprachneutrales Feld `allowedChanges: AllowedChanges` in `ProgrammingEditorConfig`, mit den Fällen `WhitelistedMethods`, `BlacklistedMethods` und `NonModuleMethods`. Daraus leitet `ProgrammingExercise` automatisch einen Grader ab (Vergleich wie in PR #860), und jeder Editor sperrt die gesperrten Funktionen der Startvorgabe. Der Grader bleibt die verbindliche Prüfung, die Editorsperre ist das „härtere Blockieren“ aus dem Testlauf. Phase 1 (Kern, Grader, Java/Python-Text) reicht für den Testlauf; Snap folgt danach.

## Konfiguration

Die Regeln einer Aufgabe stehen schon in `ProgrammingEditorConfig` (Sprachen, Bibliotheken, Strukturen, `readOnly`). Ein `InteractionConfig` gibt es für Programmieraufgaben nicht; die Whitelist gehört deshalb dorthin, als weiteres sprachneutrales Feld mit Default „alles editierbar“:

```scala
/** Which functions of the starting program students may change; new helper functions are always allowed. */
enum AllowedChanges derives ReadWriter {
  /** Everything may change (today's behaviour, the default). */
  @key("Everything") case Everything
  /** Only these functions of the starting program may change; all others are locked. */
  @key("WhitelistedMethods") case WhitelistedMethods(methods: Set[FunctionRef])
  /** All functions may change except these, e.g. `main`. */
  @key("BlacklistedMethods") case BlacklistedMethods(methods: Set[FunctionRef])
  /** All functions and methods may change; the module code (Python's top level, Snap's green-flag scripts,
    * a `.jsh`'s loose statements) is locked. */
  @key("NonModuleMethods") case NonModuleMethods
}
/** A function named as in every language: `main`, or `Main.draw` for a method. */
final case class FunctionRef(name: String, owner: Option[String] = None) derives ReadWriter

final case class ProgrammingEditorConfig(
  ...,
  allowedChanges: AllowedChanges = AllowedChanges.Everything)
```

Beispiel aus dem Testlauf, `main` gesperrt und nur `zeichneHaus` frei:

```scala
ProgrammingEditorConfig.java.copy(allowedChanges =
  AllowedChanges.WhitelistedMethods(Set(FunctionRef("zeichneHaus"))))
// or, only main locked:
ProgrammingEditorConfig.java.copy(allowedChanges = AllowedChanges.BlacklistedMethods(Set(FunctionRef("main"))))
```

- **Referenz ist `initProgram`.** Gesperrt sind Funktionen der Startvorgabe, je nach Fall: alle außer der Whitelist, nur die der Blacklist, oder der Modulcode. Neue Hilfsfunktionen sind immer frei. Ein zweites Referenzprogramm wie in #860 entfällt.
- **Sprachneutral per Name.** Zuordnung wie in #860 über `universalName` bzw. `pythonNameOf`, damit dieselbe Regel nach einem Sprachwechsel greift. Java-Überladungen unterscheidet optional die Parameterzahl.
- **Prüfung beim Bau.** `require`: Jede `FunctionRef` existiert in `initProgram` (oder ist als neue Funktion gemeint), sonst schlägt das Workbook schon beim Erzeugen fehl.
- **Was gesperrt heißt:** Signatur und Rumpf. Klassenköpfe, Attribute, Imports und Pythons Modulcode bleiben in Phase 1 frei (siehe offene Fragen).

## Grading und Verhältnis zu PR #860

Der Grader ist die verbindliche Durchsetzung, weil er auch Antworten prüft, die an der Editorsperre vorbeikommen (nicht lesbarer Text, importierte oder alte Antworten, Sprachwechsel). Er wird wie `ProgrammingPermissionsGrader` automatisch in `ProgrammingExercise.gradingElements` ergänzt, wenn `allowedChanges` nicht `Everything` ist.

- **`ProtectedFunctionsGrader`** prüft je gesperrter Funktion: vorhanden, gleiche Parameter, gleicher Rumpf als `BeExpression`. Zusätzliche Hilfsfunktionen sind immer erlaubt.
- **Ein Vergleich, ein Ort.** Die Vergleichslogik aus #860 (`definitionsNamed`, `callsBySignature`) zieht in ein eigenes `FunctionComparison` im Paket `programmingExerciseTurtle`. Sonst gäbe es zwei Implementierungen derselben Regel, was AGENTS.md verbietet.
- **Feedback pro Funktion.** Das Ergebnis nennt die geänderte Funktion („`main` wurde verändert“), mit Texten in der Language-Map.
- **Hinweise.** Wie die Palettenrechte zählt der Grader nicht als Lösungsnachweis für die Hinweis-KI.

**Empfehlung zu #860:** Erst mergen, dann im ersten PR dieses Plans `FunctionUnchanged` als öffentliche Anforderung wieder entfernen und nur den Vergleich behalten. Das ist gefahrlos, weil laut PR noch kein Workbook sie nutzt und damit keine gespeicherte Grader-Referenz existiert. Alternativ bleibt `FunctionUnchanged` für Sonderfälle mit eigener Referenz bestehen und nutzt denselben Vergleich.

## Durchsetzung in den Editoren

Die Editoren verhindern Änderungen an gesperrten Funktionen, statt sie zurückzuschreiben. Das passt zur Regel in `docs/programming-exercises.md`, dass ein Editor nie Code löscht oder umschreibt: eine Eingabe wird abgelehnt, bestehender Text bleibt unberührt. Alle Editoren lesen die Sperre aus derselben Kernfunktion `AllowedChanges.lockedIn(state)`, die die gesperrten Definitionen eines Programms liefert.

| Editor | Umsetzung | Ansatzpunkt im Code | Risiko |
| --- | --- | --- | --- |
| Java/Python-Text (CodeMirror 6) | Neue Option `lockedRanges` im Facade; im gebündelten Modul ein `EditorState.changeFilter`, der Änderungen in gesperrten Spannen verwirft, plus graue Hinterlegung und Schloss in der Randleiste. Spannen kommen aus `ProgrammingStateConverter.definitionPaths` (Pfad plus `SourceSpan`) und werden von CodeMirror bei jeder Eingabe mitverschoben, auch solange der Text gerade nicht lesbar ist. | `facades/CodeMirror.scala` (`EditorConfig`), Bundle `programs/20261211CodeMirror`, `CodeMirrorEditor` | mittel: Bundle neu bauen; „Formatieren“ und Komplett-Einfügen müssen gesperrte Teile auslassen |
| Komponenteneditor (UML-Ansicht) | Bearbeiten- und Entfernen-Aktionen für gesperrte Methoden ausblenden, Methodeneditor schreibgeschützt öffnen; bei NonModuleMethods auch den Modulcode-Eintrag des Diagramms | `CodeComponentLanguage.functionActions`, `CodeComponentEditor.open` | gering |
| Eva-Blöcke | `BeProgramEditing` lehnt Operationen ab, deren `BeNodePath` in einer gesperrten Definition liegt; dort keine Ablagestellen anbieten | `BeProgramStructure.definitions`, `BlockDragController` | gering |
| Snap | Im vorhandenen `SnapInteractionGuard` pro Welt: Blöcke aus dem Grüne-Flagge-Skript (`main`) nicht greifbar, keine Ablage hinein, keine Eingabefelder; bei gesperrten eigenen Blöcken „bearbeiten…“ und „Definition löschen“ ausblenden | `SnapInteractionGuard`, `SnapPrototypePatch`, `SnapCustomBlockMenus` | hoch: Morphic-Prototypen der fest eingebundenen TurtleStitch-Version; vorher ein Spike |

Einzelheiten, die für alle Editoren gelten:

- **Zurücksetzen.** Ein Knopf „Funktion zurücksetzen“ schreibt die Fassung aus `initProgram` zurück. Das ist eine Aktion der Lernenden, keine automatische Korrektur, und rettet Antworten, die vor der Sperre geändert wurden.
- **Sprachwechsel.** Die Sperre wird nach jeder Konvertierung neu aus dem Zustand berechnet. Erzeugt ein Writer für Snap mehrere Grüne-Flagge-Skripte, gelten alle als `main`.
- **Ohne Sperre im Editor bleibt es korrekt.** Wo ein Editor die Sperre (noch) nicht kann, greift weiter der Grader.

## Migration

Bestehende Aufgaben ändern sich nicht, bis ein Workbook die Whitelist ausdrücklich setzt; der Default `Everything` verhält sich wie heute.

- **Workbook-Definitionen.** Das neue Feld hat einen Default und wird beim Lesen ergänzt. `PersistedRecordSnapshotSpec` und die Serialisierungs-Round-Trips bekommen neue Referenzdateien; Lesecode für alte Formate entfällt gemäß Persisted-Data-Policy.
- **Antwortverläufe.** Antworten bleiben unverändert, das History-Format `TurtleRecreateShapeInteractionFormat` bleibt gleich. Neu ist nur eine zusätzliche Grader-Referenz.
- **Bereits geänderte Antworten.** Wer `main` schon verändert hat, bekommt nach Aktivierung einen roten Grader und sieht die gesperrte Funktion in ihrer geänderten Fassung. Der Knopf „Funktion zurücksetzen“ ist dafür der Ausweg.
- **Einführung pro Aufgabe.** Zuerst die Aufgaben aus dem Testlauf mit Java-`Main`-Vorgabe. Das Mönche-Workbook ist das deployte GdP-Workbook; dort nur nach deiner Zustimmung.

## Aufwand und Phasen

Grob 7 bis 9 Arbeitstage, in drei PRs. Phase 1 allein deckt den Testlauf-Wunsch für Java und Python ab.

| PR | Inhalt | Aufwand |
| --- | --- | --- |
| 1 Kern | `EditableFunctions`, `FunctionRef`, `lockedIn`, `ProtectedFunctionsGrader`, Vergleich aus #860 herausgelöst, Feedback-Texte, Doku, Snapshot-Specs | 1–1,5 Tage |
| 2 Text-Editoren | CodeMirror-Sperre (Bundle, Facade, Markierung, Formatieren), Komponenteneditor, Eva-Blöcke, „Funktion zurücksetzen“, Browser-Check, erste Aufgaben umgestellt | 3 Tage |
| 3 Snap | Spike mit der eingebundenen TurtleStitch-Version, dann Guard-Patches, Markierung des gesperrten Skripts, Browser-Check | 2–3 Tage, Spike 0,5 Tag vorab |

## Offene Fragen an Andre

- [ ] Whitelist oder Blacklist? Entschieden: beides, als Fälle von `AllowedChanges`, dazu `NonModuleMethods` (Andre, 12.12.). Bestätigt: nur der Modulcode ist gesperrt, also Pythons oberste Ebene, Snaps Grüne-Flagge-Skripte, lose Anweisungen einer .jsh und der Modulcode-Eintrag im UML-Diagramm des Komponenteneditors (Andre, 14.12.).
- [ ] Dürfen Lernende neue Hilfsfunktionen anlegen? Entschieden: ja, neue Hilfsfunktionen sind erlaubt (Andre, 12.12.).
- [ ] Ist bei freien Funktionen auch die Signatur frei, oder nur der Rumpf?
- [ ] Gehören Klassenattribute, Imports und Pythons Modulcode zur Sperre?
- [ ] Snap: echte Sperre wie im Text (Phase 3), oder reichen dort Grader und Markierung?
- [ ] \#860 erst mergen und `FunctionUnchanged` danach entfernen, oder als Sonderfall behalten?
- [ ] Soll der neue Grader für die Lösung zählen oder nur Hinweis sein wie die Palettenrechte?
- [ ] Welche Aufgaben bekommen die Sperre zuerst, und auch das GdP-Mönche-Workbook?
