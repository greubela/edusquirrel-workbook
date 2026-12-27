# Feedback-Demo auf core umstellen

Status: design (Variante A gewählt; B, die Zusammenführung mit `ProgrammingHintScaffolder`, folgt später nach
Experimenten)

Die Feedback-Demo (`client/.../ultrichdemo`, rund 7.900 Zeilen, Route „Feedback Demo“) bleibt. Sie soll keine eigenen
Bausteine mehr für Dinge haben, die core schon kann.

## Was heute doppelt ist

| Demo | core | Zeilen in der Demo |
|---|---|---|
| Eigener Worker (`PythonRuntimeService`), eigenes Test-Skript, Timeout und Isolation (`PythonFeedbackRuntime`), eigene Testtypen (`PythonRunRequest`, `PythonUnitTest`, `PythonRunStatus`, `PythonTestResult` zweimal), `BlockFeedbackTestRunner`, `BlockFeedbackTestPlan` | `ProgrammingUnitTestGrader` (je Test ein Grader, `REQUIRED_TEST` / `HIDDEN_TEST`), `ProgramTest` und `ProgrammingTestRunner` auf dem Execution-Worker, Grenzen über `ExecutionLimits` | rund 720 |
| `LlmClient` + `CommandLlmClient` | `LLMCommands.feedbackLlmCommandFactory`, heute nur über das private `TextInputLlmSupport.send` | 32 |
| `RuleResult` mit `RuleSeverity` (Info/Warning/Error mit Gewicht), `DecisionLayer.Severity` (LOW/MEDIUM/HIGH) | `vm.diagnostics.Diagnostic` mit `Severity`; `PythonStaticRules` packt Diagnostics heute schon in `RuleResult` um | rund 60 |
| `FeedbackStatus` (NOT_STARTET/IN_PROGRESS/FINISHED), `FeedbackResult`, `BlockFeedbackResult` | `GradingResult`/`GradingStatus`, `ScaffoldingResult` (wird gerade im Thread „Rückmeldungen zu Antworten vereinheitlichen“ neu gefasst) | rund 100 |
| Prompt, Qualitätsprüfung und Diagnose (`PromptTemplates`, `QualityGate`, `DiagnosisEngine`, `DecisionLayer`) | `ProgrammingHintScaffolder`: LLM-Hinweis zu einer Programmieraufgabe aus den Testergebnissen, mit eigener Prüfung der Antwort | rund 2.300 |
| Aufgaben als Scala-Daten (`BlockFeedbackExerciseRegistry`, Texte als `Map[AppLanguage, String]`) | Programmieraufgaben mit Gradern und Texten in der Language-Map | 1.437 |

Nicht doppelt, aber auffällig: `MlRouter` lädt ein Modell und `MlTrainingLogger` schickt Trainingsdaten, beide per
Voreinstellung an `http://127.0.0.1:8000`. Auf der echten Seite schlägt das still fehl. Fixtures und Pakete der
Testkonfiguration nutzt keine Aufgabe. Der frühere Punkt „localStorage-Speicherung, `var` und `println`“ ist bis auf das
Farbschema schon erledigt.

## Entscheidung 1: Wie weit umstellen?

Entschieden: A; B folgt später nach Experimenten.

**A. Bausteine tauschen, Pipeline behalten (Empfehlung).** Die Demo behält ihren eigenen Ablauf (Regeln, Entscheidung,
Prompt, Qualitätsprüfung), bezieht aber alles Darunterliegende aus core:

- Tests: jeder Demo-Test läuft als `ProgramTest` (der Baustein unter `ProgrammingUnitTestGrader`) auf dem
  Execution-Worker der Seite; den Grader samt `FeedbackControl` bindet Schritt 3 an. Eigener Worker, Skript, Timeout,
  Isolation und alle Testtypen entfallen. Ein Programm, das endlos läuft, stoppt an
  `ExecutionLimits` statt an einem Timeout.
- LLM: ein öffentlicher Aufruf in `LLMCommands` (aus `TextInputLlmSupport.send`), den Workbook und Demo teilen.
- Regeln: liefern `Diagnostic` statt `RuleResult` (Entscheidung 5); `RuleSeverity` entfällt zugunsten von `Severity`.
- Ergebnis: Die Demo startet Tests und Hinweis über `FeedbackControl` (`getOrCalculateGrading`,
  `getOrCalculateScaffolding`) und zeigt den Stand über `InteractionReport`, `GradingSummary` und `ScaffoldingReport`.
  Diese Berichte bleiben stehen, wenn der Status-Thread `GradingStatus`/`ScaffoldingStatus` neu fasst (mit ihm
  abgestimmt). `FeedbackStatus`, `FeedbackResult` und `BlockFeedbackResult` entfallen; die eigene Hinweis-Pipeline wird
  dafür ein `WorkbookInteractionScaffolder`.
- Was kein DOM braucht (Regeln, Entscheidung, Prompt, Qualitätsprüfung, Aufgaben), zieht nach core
  (`workbook/interactions/programming/feedbackdemo`); der Client rendert nur noch.

Etwa 1.000 Zeilen fallen weg, rund 4.000 ziehen um. Die eigene Hinweis-Pipeline bleibt als das, was die Demo zeigt.

**B. Demo als normale Programmieraufgaben.** Die Aufgaben werden Programmieraufgaben mit `ProgrammingUnitTestGrader` und
`ProgrammingHintScaffolder`; die Seite zeigt sie mit den üblichen Editoren und Rückmeldungen. Prompt, Qualitätsprüfung,
Diagnose, Entscheidung und ML entfallen (rund 5.000 Zeilen). Größte Vereinfachung, aber die Demo zeigt dann nichts
anderes mehr als eine Workbook-Aufgabe.

## Entscheidung 2: Erwartet/Tatsächlich bei fehlgeschlagenen Tests

Entschieden: core-Runner erweitern (Details als eigene Einzelentscheidungen offen).

Das Demo-Skript wertet `assert a == b` selbst aus und zeigt „Erwartet 3, Tatsächlich 4“. Der core-Runner meldet nur
„Assertion fehlgeschlagen“ bzw. den Programmfehler mit Log.

- **Weglassen (Empfehlung):** Die Demo zeigt bei sichtbaren Tests die Assert-Zeile und bei Programmfehlern den Fehler
  aus dem Lauf. Kein neues Feature in core.
- In core ergänzen: Der Runner meldet bei einem einfachen Vergleich beide Werte. Hilft auch Workbook-Aufgaben, ist aber
  ein neues Feature mit eigenem Design.

## Entscheidung 3: ML-Routing und Trainings-Logging

Entschieden: entfernen.

- **Entfernen (Empfehlung):** `MlRouter`, `SoftmaxModel`, `MlTrainingLogger`, `FeatureExtractor`, `RouterMode`
  (rund 500 Zeilen). Die Entscheidung bleibt heuristisch, wie heute auf der echten Seite.
- Behalten, aber per Voreinstellung aus, mit Modell als statischer Datei statt localhost.

## Kleinere Folgen

- Entschieden: Testgewichte (`weight`), Timeout, Fixtures und Pakete entfallen; die Punktzahl ist der Anteil bestandener Tests. Keine Aufgabe nutzt Gewichte für
  mehr als die Anzeige.
- Ein Test (`two_sum_indices`) wird zu einer reinen Assert-Zeile umgeschrieben, weil der core-Runner nur Asserts annimmt.
- Fixtures und Pakete entfallen ungenutzt.
- Demo-Specs zu Worker, Timeout und Isolation entfallen; die Regeln dazu testet core schon.

## Entscheidung 4: Paket

Entschieden: Alles, was kein DOM braucht, liegt in einem Paket `workbook/interactions/programming/feedbackdemo` in core,
die Regeln eingeschlossen. Der Client behält Start, Element, Einreichungs-Tracker und die Markierung von
Laufzeitfehlern im Editor.

## Entscheidung 5: Regeln auf `Diagnostic`

Entschieden: Die Regeln melden `Diagnostic` mit der neuen Art `DiagnosticKind.CodeSmell(rule)`; `CodeSmell` zählt die
Regeln auf (leeres Programm, lange Zeile, Leerzeichen am Zeilenende, zu viele Leerzeilen, viele `print`, `input()`,
`while True`, `time.sleep`, `random`, ungenutzter Import, fehlendes `return`, tiefe Verschachtelung, ungenutzte Variable,
unerreichbarer Code).

- Je Fundstelle ein `Diagnostic` mit Ort (Python-Regeln) bzw. Name als `subject` (VM-Regeln, das Modell kennt keine
  Orte). Die Demo fasst die Fundstellen einer Regel zu einem Hinweis mit Zeilenangabe zusammen (`RuleFindings`).
- Texte stehen als `Message-CodeSmell-…` in den `interactionEditor`-Sprachdateien. Die Demo übergibt der Pipeline die
  Übersetzung (`MessageText => String`) in ihrer eigenen Sprache.
- Was das Lesen findet (`ReadingDiagnostics`), geht unverändert durch.
- Regeln, die nur „bestanden“ melden, entfallen.
- Testergebnisse, Diagnose/Evidenz und `DecisionLayer.Severity` bleiben eigene Typen: Sie sagen nichts über eine Stelle
  im Code.

Entschieden: Ein Laufzeitfehler mit Zeile wird ein `Diagnostic` der neuen Art `DiagnosticKind.RuntimeError`
(`RuntimeErrors` liest den Traceback); die Demo markiert ihn über die core→CodeMirror-Umwandlung
(`CodeMirrorEditor.mark`). Kein Editor stellt Laufzeitfehler bisher im Code dar, die Konsole zeigt sie als Text.

## To-do: Laufzeitfehler in den Editoren markieren

Die Editoren könnten `RuntimeError` im Code markieren wie die Demo. Dafür ist ein UI-Design nötig, das abgenommen
werden muss.

## Umsetzung

Ein PR mit mehreren Commits, jeder für sich grün: LLM-Aufruf teilen und Tests über `ProgramTest`; Vergleichswerte im
core-Runner; ML entfernen; Pipeline nach core; Regeln auf `Diagnostic`. Das Ergebnis über `FeedbackControl` und die
Berichte (Hinweis-Pipeline als Scaffolder) folgt als eigener PR, sobald der Status-Thread seine Typen festgelegt hat.

## To-do: Erwartet/Tatsächlich in Workbook-Aufgaben

Der core-Runner liefert die Werte; zunächst zeigt nur die Demo sie an. Für Workbook-Aufgaben (nur sichtbare Tests) sind
ein technisches Design und vor allem ein UI-Design nötig, das abgenommen werden muss.
