# Feedback-Demo auf core umstellen

Status: design (Variante A gewählt; B, die Zusammenführung mit `LlmChatScaffolder`, folgt später nach
Experimenten)

Die Feedback-Demo (`client/.../ultrichdemo`, rund 7.900 Zeilen, Route „Feedback Demo“) bleibt. Sie soll keine eigenen
Bausteine mehr für Dinge haben, die core schon kann.

## Was heute doppelt ist

| Demo | core | Zeilen in der Demo |
|---|---|---|
| Eigener Worker (`PythonRuntimeService`), eigenes Test-Skript, Timeout und Isolation (`PythonFeedbackRuntime`), eigene Testtypen (`PythonRunRequest`, `PythonUnitTest`, `PythonRunStatus`, `PythonTestResult` zweimal), `BlockFeedbackTestRunner`, `BlockFeedbackTestPlan` | `ProgrammingUnitTestGrader` (je Test ein Grader, `REQUIRED_TEST` / `HIDDEN_TEST`), `ProgramTest` und `ProgrammingTestRunner` auf dem Execution-Worker, Grenzen über `ExecutionLimits` | rund 720 |
| `LlmClient` + `CommandLlmClient` | `LLMCommands.complete` mit `MessageHistoryCompletionRequest` | 32 |
| `RuleResult` mit `RuleSeverity` (Info/Warning/Error mit Gewicht), `DecisionLayer.Severity` (LOW/MEDIUM/HIGH) | `vm.diagnostics.Diagnostic` mit `Severity`; `PythonStaticRules` packt Diagnostics heute schon in `RuleResult` um | rund 60 |
| `FeedbackStatus` (NOT_STARTET/IN_PROGRESS/FINISHED), `FeedbackResult`, `BlockFeedbackResult` | `GradingResult`/`GradingStatus`, `ScaffoldingResult` (wird gerade im Thread „Rückmeldungen zu Antworten vereinheitlichen“ neu gefasst) | rund 100 |
| Prompt, Qualitätsprüfung und Diagnose (`PromptTemplates`, `QualityGate`, `DiagnosisEngine`, `DecisionLayer`) | `LlmChatScaffolder`: LLM-Hinweis oder Antwort im Chat der Aufgabe, mit den Testergebnissen im Verlauf | rund 2.300 |
| Aufgaben als Scala-Daten (`BlockFeedbackExerciseRegistry`, Texte als `Map[AppLanguage, String]`) | Programmieraufgaben mit Gradern und Texten in der Language-Map | 1.437 |

Nicht doppelt, aber auffällig: Fixtures und Pakete der Testkonfiguration nutzt keine Aufgabe. Der frühere Punkt „localStorage-Speicherung, `var` und `println`“ ist bis auf das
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
`LlmChatScaffolder`; die Seite zeigt sie mit den üblichen Editoren und Rückmeldungen. Prompt, Qualitätsprüfung,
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
`while True`, `time.sleep`, `random`, ungenutzter Import, fehlendes `return`).

- Je Fundstelle ein `Diagnostic` mit Ort. Die Demo beschreibt die Fundstellen einer Regel mit Zeilenangabe
  (`RuleFindings`) und markiert jede im Editor.
- Texte stehen als `Message-CodeSmell-…` in den `interactionEditor`-Sprachdateien.
- Was das Lesen findet (`ReadingDiagnostics`), geht unverändert durch.
- Regeln, die nur „bestanden“ melden, entfallen.
- Testergebnisse, Diagnose/Evidenz und `DecisionLayer.Severity` bleiben eigene Typen: Sie sagen nichts über eine Stelle
  im Code.

Entschieden: Ein Laufzeitfehler mit Zeile wird ein `Diagnostic` der neuen Art `DiagnosticKind.RuntimeError`
(`RuntimeErrors` liest den Traceback); die Demo markiert ihn über die core→CodeMirror-Umwandlung
(`CodeMirrorEditor.mark`). Kein Editor stellt Laufzeitfehler bisher im Code dar, die Konsole zeigt sie als Text.

## To-do: Prompt- und Hinweistexte in die Sprachdatei

`PromptTemplates`, `QualityGate`, `BlockFeedbackFeedbackBuilder`, `DiagnosisEngine` und `FunctionNameChecker` wählen
ihre Texte noch im Code zwischen Deutsch und Englisch (rund 45 Stellen). Sie ziehen in die Sprachdatei `feedbackDemo`,
über `FeedbackDemoExercises.textIn`, wie die Testanzeige; Dänisch und weitere Sprachen folgen damit von selbst.

## To-do: Laufzeitfehler in den Editoren markieren

Die Editoren könnten `RuntimeError` im Code markieren wie die Demo. Dafür ist ein UI-Design nötig, das abgenommen
werden muss.

## Ergebnisse über `FeedbackControl`

Entschieden, jede einzeln:

6. Speicher: Die Demo hält ihre Antworten in einem eigenen `InteractionController`, gesichert nur im Browser
   (`SyncConnection` auf `LocalIndexedDbSyncDefinition`); nichts geht an den Server, kein Login. Ein eigenes
   Sitzungsformat gibt es nicht.
7. Aufgaben: Jede Demo-Aufgabe ist ein `ProgrammingExercise` (`FeedbackDemoExercises`), ihre Texte stehen in der
   Sprachdatei `feedbackDemo`. Jeder Test ist ein `ProgrammingUnitTestGrader`, sichtbare als `REQUIRED_TEST`,
   verborgene als `HIDDEN_TEST`. Die verborgenen laufen erst, wenn die sichtbaren bestehen
   (`getOrCalculateGradingOf`).
8. Testbewertung: `AdditionalProgrammingTestInfo` führt für sichtbare Tests den Vergleich des fehlgeschlagenen Asserts
   und den Laufzeitfehler; verborgene Tests veröffentlichen beides nicht. Der Hinweisgeber liest die Ergebnisse aus
   `ScaffoldingEvidence`; jeder Test läuft einmal.
9. LLM-Schleife: `LlmHintLoop` (`interactions/gpt`) fragt, prüft die Antwort mit der Prüfung der Aufgabenart und
   bessert mit den Gründen nach. Der Demo-Tutor prüft mit `QualityGate`, `LlmChatScaffolder` nur, dass die
   Antwort nicht leer ist.
10. Hinweisgeber wählbar: `ProgrammingGraders.hints` wählt `HintScaffolding.Standard` (Voreinstellung) oder
    `DemoTutor` (`DemoTutorScaffolder`). Der Hinweis speichert als `AdditionalInfoLlmScaffolding` nur die gezeigte
    LLM-Antwort, nicht den Prompt, weil er Musterlösung und verborgene Tests enthalten kann.
11. Regeln: Die statischen Regeln laufen live auf dem Code und markieren jede Fundstelle im Editor, wie die
    Lese-Diagnosen; der Hinweis wiederholt sie nicht. Der Hinweis nach bestandenen Tests nennt weder Debug-Ausgaben noch
    ungenutzte Importe; beides melden die statischen Regeln live im Editor, und die Schwelle für zu viele `print` steht
    nur in `PythonStaticRules`. Unterstrich-Variablen, nie aufgerufene Funktionen und verschachtelte Schleifen bleiben
    im Hinweis, weil keine Regel sie meldet.
12. Anzeige: Die Demo behält ihr Aussehen und liest den Verlauf (`FeedbackState`, `Assessment`, `Hint`).
13. Testergebnisse: `DemoTutorScaffolder.outcome` leitet jeden bewerteten Test einmal aus seiner Bewertung ab, als
    `PythonTestResult` mit `TestEnding` (bestanden, fehlgeschlagener Vergleich mit `AssertionComparison`, Absturz mit
    Fehlertext, ohne Angabe). Gesamtstatus, Anteil und erster Fehler leitet `PythonRuntimeOutcome` daraus ab. Die
    Programmausgabe kennt die Demo nicht, weil die Bewertung sie nicht führt; Signale, Diagnose und Prompt haben daher
    keine Ausgabe und keine Art „Ausgabeformat“.
14. Texte: Die Testanzeige (`BlockFeedbackTestResultFormatter`), die Beschreibung der Tests und die Beschriftungen der
    Seite stehen in der Sprachdatei `feedbackDemo` (`FeedbackDemoExercises.text`); Beschriftungen, die es im Workbook
    schon gibt (KI-Abzeichen, Fehler, Sprache), kommen aus `WorkbookLabel`.

Entschieden: Auch die Anweisungen an das LLM und die Hinweis- und Diagnosetexte stehen in den Sprachdateien, wie alle
anderen Texte (siehe To-do unten).

### Anforderungen der TextInteraction an `LlmHintLoop`

Aus „Interaktionen gruppieren“ (Gruppe B): gesprächsweiser Verlauf (bisherige Nachrichten plus aktuelle Antwort;
Ergebnis ist der fortgeschriebene Verlauf), Beispielpaare aus Antwort und guter Rückmeldung, optionale Musterlösung,
die das LLM nicht verraten darf, Anweisung je Aufgabe, Antwortsprache aus den Sprachdateien, Antwort und Fragen des
Lernenden als nicht vertrauenswürdige Daten, Hinweis „Antwort geändert seit der letzten Nachricht“. Diese Inhalte
stehen im Chat der Aufgabe (`TaskChat`); `LlmChatScaffolder` fragt über die Schleife.

## To-do: Hinweisgeber vereinheitlichen

Standard-Hinweise und Demo-Tutor sind zwei Hinweisgeber für Programmieraufgaben. Sie müssen in einem eigenen Design
zu einem zusammengeführt werden; bis dahin wählt `ProgrammingGraders.hints`.

## To-do: Erwartet/Tatsächlich in Workbook-Aufgaben

Die Bewertung sichtbarer Tests führt die Werte; zunächst zeigt nur die Demo sie an. Für Workbook-Aufgaben ist vor allem
ein UI-Design nötig, das abgenommen werden muss.
