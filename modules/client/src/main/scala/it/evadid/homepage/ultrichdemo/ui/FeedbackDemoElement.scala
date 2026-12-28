package it.evadid.homepage.ultrichdemo.ui

import it.evadid.workbook.session.user.UserId
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.core.datastructures.state.State
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.IdleTask
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{InteractionEditorLabel, ScaffolderReference}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, Hint}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.feedbackdemo.{BlockFeedbackTestResultFormatter, DemoTutorScaffolder, FeedbackDemoExercises, RuntimeErrors}
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{PythonRuntimeOutcome, PythonTestResult}
import it.evadid.workbook.interactions.programming.feedbackdemo.rules.{PythonStaticRules, RuleFindings}
import it.evadid.workbook.model.{InteractionInfo, InteractionScope}
import it.evadid.workbook.sync.{Application, SyncConnection, SyncInformation, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition
import org.scalajs.dom

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.js.timers.{SetIntervalHandle, clearInterval, setInterval}
import scala.util.{Failure, Success}
import scala.util.control.NonFatal
import scala.util.matching.Regex

/** The feedback demo's page: its exercises ([[FeedbackDemoExercises]]) are programming exercises whose answers live in
  * an [[InteractionController]] of the page's own, kept in the browser's IndexedDB. "Run feedback" grades the visible
  * tests, the hidden ones once those pass, and asks the demo tutor for a hint ([[DemoTutorScaffolder]]); the cards show
  * what the history records for the current answer. The static rules' findings are marked in the editor as the code
  * changes, with a runtime error the tests recorded.
  */
object FeedbackDemoElement:

  private type DemoHint = Hint[AdditionalInfoLlmScaffolding]

  /** Where the demo's answers are kept: the browser, under a context of their own. */
  private val context = UsageContext(Application.UltrichDemo, None, UserId("[demo]"))

  /** The page's answers, bound to the demo's exercises and read back from the browser. */
  private def answers(fullInfo: FullInfo): InteractionController =
    val controller = new InteractionController(State(InteractionInfo.empty(context)), fullInfo.afterCurrentTask, IdleTask(_))
    val local = SyncInformation(SyncDestinationDefinition.defaultBrowserHistory)
      .forContext(context, fullInfo.homepageInfoNow().resolveSyncDefinition(_, fullInfo))
    controller.bind(InteractionScope(context, FeedbackDemoExercises.all,
      SyncConnection(Seq(local), fullInfo.workbookContextInformation, fullInfo.loggerSystemInfo.syncControlLogger)))
    controller.sync.fetchAll().failed.foreach(error => controller.logger.logExceptionWarn("Feedback demo answers unavailable", error))
    controller

  /** What the cards show of an answer: its code, its tests as the tutor reads them, its hint and its rule findings. */
  private final case class AnswerView(code: String, tests: PythonRuntimeOutcome, hint: FeedbackState[DemoHint],
      marks: Seq[CodeMirrorEditor.Diagnostic])

  /** The exercise's tutor, the scaffolder of every demo exercise ([[FeedbackDemoExercises]]). */
  private def tutor(exercise: ProgrammingExercise): ScaffolderReference = exercise.scaffoldingElements.head.reference

  private def view(controller: InteractionController, exercise: ProgrammingExercise, texts: LanguageTexts): AnswerView =
    val history = controller.currentHistory(exercise)
    val state = controller.answerSignal(exercise).now()
    val code = DemoTutorScaffolder.pythonSource(state)
    val tests = DemoTutorScaffolder.outcome(state, controller.feedback(exercise).evidenceFor(state)().gradings,
      DemoTutorScaffolder.unitTests(exercise.graders.availableGraders), texts)
    val rules = RuleFindings.perRule(PythonStaticRules.runAll(code)).flatMap(found =>
      found.flatMap(place => CodeMirrorEditor.mark(place, code, RuleFindings.describe(found, texts.message))))
    val runtime = tests.runtimeError.flatMap(RuntimeErrors.of(_, code)).flatMap(found => CodeMirrorEditor.mark(found, code, found.text))
    AnswerView(code, tests, history.hintForState(tutor(exercise), state), rules ++ runtime)

  /** The hint's text in `language`, else in the language it was written in. */
  private def hintText(hint: DemoHint, language: HumanLanguage): String =
    hint.text.contentIn(language).orElse(AppLanguage.humanLanguages.iterator.flatMap(hint.text.contentIn).nextOption())
      .map(_.asString).getOrElse("")

  private val pythonKeywords: Set[String] = Set(
    "False", "None", "True", "and", "as", "assert", "async", "await",
    "break", "class", "continue", "def", "del", "elif", "else", "except",
    "finally", "for", "from", "global", "if", "import", "in", "is",
    "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try",
    "while", "with", "yield", "self", "cls"
  )

  /** Extracts identifiers from Python source and classifies them.
    *  - Function name after `def`: "fd-token-def"  (yellowish, like cm-def)
    *  - Parameters, assigned vars, for-targets: "fd-token-var"  (light blue, like cm-variableName)
    *    Only non-keyword, multi-char names are included to avoid noise.
    */
  private def extractCodeSymbols(python: String): Map[String, String] =
    if python == null || python.trim.isEmpty then Map.empty
    else
      def named(names: Iterator[String]): Seq[String] = names.filterNot(pythonKeywords.contains).toSeq

      val defRe = """def\s+([A-Za-z_]\w+)""".r
      val paramRe = """def\s+[A-Za-z_]\w*\s*\(([^)]*)\)""".r
      val assignRe = """^\s*([A-Za-z_]\w+)\s*=[^=]""".r
      // For-loop variables: for x in ...
      val forRe = """for\s+([A-Za-z_]\w+)\s+in""".r
      val functions = named(defRe.findAllMatchIn(python).map(_.group(1)))
      val params = named(paramRe.findAllMatchIn(python).flatMap(_.group(1).split(","))
        .map(_.trim.replaceAll("=.*", "").replaceAll(":.*", "").trim)
        .filter(_.matches("[A-Za-z_]\\w+")))
      val assigned = named(python.split("\n").iterator.flatMap(line => assignRe.findFirstMatchIn(line).map(_.group(1))))
        .filter(_.length > 1)
      val loopVariables = named(forRe.findAllMatchIn(python).map(_.group(1)))
      (params ++ assigned ++ loopVariables).map(_ -> "fd-token-var").toMap ++ functions.map(_ -> "fd-token-def")

  /** Splits `text` into a sequence of spans. Tokens matching a code symbol get
    * a highlight class; the rest are plain unstyled spans. */
  private def highlightText(text: String, symbols: Map[String, String]): Seq[HtmlElement] =
    if symbols.isEmpty then Seq(span(text))
    else
      // Sort longest-first so a symbol matches before a shorter one it starts with
      val sorted = symbols.keys.toSeq.sortBy(-_.length)
      val pattern = sorted.map(k => "\\b" + Regex.quote(k) + "\\b").mkString("|")
      val regex = pattern.r
      val (pieces, end) = regex.findAllMatchIn(text).foldLeft((Vector.empty[HtmlElement], 0)) {
        case ((done, from), m) =>
          (done ++ Option.when(m.start > from)(span(text.substring(from, m.start))) :+
            span(cls := symbols.getOrElse(m.matched, "fd-token-var"), m.matched), m.end)
      }
      val result = pieces ++ Option.when(end < text.length)(span(text.substring(end)))
      if result.isEmpty then Seq(span(text)) else result

  def element(fullInfo: FullInfo): HtmlElement =
    val exercises = FeedbackDemoExercises.all
    val controller = answers(fullInfo)
    val languageSignal: Signal[HumanLanguage] = fullInfo.signals.languageSelection.map(_.human)
    val selectedExerciseVar = Var(exercises.head)
    val pythonCodeVar = Var(DemoTutorScaffolder.pythonSource(controller.answerSignal(exercises.head).now()))
    val showDebugVar = Var(false)
    val showEventLogVar = Var(true)
    val showTestsVar = Var(true)
    val showFeedbackVar = Var(true)
    val showEditorVar = Var(true)
    val isRunningVar = Var(false)
    val eventLogVar = Var(Vector.empty[String])

    /** The selected exercise's answer as the cards show it, following its history and the page's language. */
    val answerView: Signal[AnswerView] = selectedExerciseVar.signal.flatMapSwitch(exercise =>
      controller.historySignal(exercise).combineWith(fullInfo.signals.texts).map((_, texts) => view(controller, exercise, texts)))
    val editorDiagnostics = answerView.map(_.marks)
    val hintState: Signal[FeedbackState[DemoHint]] = answerView.map(_.hint)
    val shownHint: Signal[Option[DemoHint]] = hintState.map {
      case FeedbackState.Ended(FeedbackOutcome.Completed(hint), _) => Some(hint)
      case _ => None
    }
    val hintError: Signal[Option[String]] = hintState.map {
      case FeedbackState.Ended(FeedbackOutcome.Failed(failure, _), _) => Some(failure.detail)
      case _ => None
    }

    lazy val pythonEditor: CodeMirrorEditor = CodeMirrorEditor(
      CodeMirrorEditor.Content.Edited(TextDraft.into(pythonCodeVar), fullInfo.signals.textSignal(InteractionEditorLabel.EvaEditor("Loading")),
        fullInfo.signals.flowchartShown),
      Python,
      diagnostics = editorDiagnostics
    )

    def tx(lang: HumanLanguage, en: String, de: String): String =
      if lang == AppLanguage.German then de else en

    def tSig(en: String, de: String): Signal[String] =
      languageSignal.map(lang => tx(lang, en, de))

    def toggleL(labelSig: Signal[String], flag: Var[Boolean]): HtmlElement =
      label(
        cls := "fd-toggle",
        input(typ := "checkbox", checked <-- flag.signal, onInput.mapToChecked --> flag.set),
        span(child.text <-- labelSig)
      )

    val typedTextVar = Var("")
    val typingDoneVar = Var(true)
    val typingHandle = Var(Option.empty[SetIntervalHandle])

    def stopTyping(): Unit =
      typingHandle.now().foreach(clearInterval)
      typingHandle.set(None)
      typedTextVar.set("")
      typingDoneVar.set(true)

    def startTyping(fullText: String): Unit =
      stopTyping()
      typingDoneVar.set(false)
      typingHandle.set(Some(setInterval(32.0) {
        val typed = typedTextVar.now().length
        if typed < fullText.length then typedTextVar.set(fullText.take(typed + 1))
        else
          typingHandle.now().foreach(clearInterval)
          typingHandle.set(None)
          typingDoneVar.set(true)
      }))

    def nowLabel: String =
      try new js.Date().toLocaleTimeString()
      catch case NonFatal(_) => "time"

    def logEvent(message: String): Unit =
      val line = s"[$nowLabel] $message"
      eventLogVar.update(lines => (lines :+ line).takeRight(80))

    /** Records the editor's code as the exercise's answer, where it differs. */
    def commitCode(exercise: ProgrammingExercise, code: String): Unit =
      if DemoTutorScaffolder.pythonSource(controller.answerSignal(exercise).now()) != code then
        controller.setStateFromUserInteraction(exercise, ProgrammingState.fromRaw(code, Python), UpdateImportance.MAJOR)

    def renderInlineCode(text: String): Seq[Node] =
      val safe = Option(text).getOrElse("")
      val parts = safe.split("`", -1).toSeq
      parts.zipWithIndex.map { case (part, idx) =>
        if idx % 2 == 1 then span(cls := "fd-inline-code", part)
        else span(part)
      }

    def feedbackGlowClass(view: AnswerView, hint: Option[DemoHint], error: Option[String]): String =
      val base = "fd-card fd-feedback-card"
      if error.exists(_.trim.nonEmpty) then s"$base fd-feedback-card--active fd-feedback-card--bad"
      else if hint.isEmpty then base
      else
        val tests = view.tests.tests
        val tone =
          if tests.nonEmpty && tests.forall(_.passed) && view.tests.runtimeError.isEmpty then "fd-feedback-card--good"
          else if tests.exists(!_.passed) then "fd-feedback-card--bad"
          else "fd-feedback-card--warn"
        s"$base fd-feedback-card--active $tone"

    /** Grades the visible tests, the hidden ones once those pass, and asks the tutor for a hint on the answer. */
    def runFeedback(): Unit =
      val exercise = selectedExerciseVar.now()
      commitCode(exercise, pythonCodeVar.now())
      val control = controller.feedback(exercise)
      val tests = DemoTutorScaffolder.unitTests(exercise.graders.availableGraders)
      val (hidden, visible) = tests.partition(_.importance == GradingImportance.HIDDEN_TEST)
      isRunningVar.set(true)
      stopTyping()
      logEvent("Run feedback started")
      control.getOrCalculateGradingOf(visible, forceGrading = true).flatMap { graded =>
        val visiblePassed = visible.forall(test => graded.graderResultMap.get(test).flatMap(_.verdict).contains(Verdict.Correct))
        if visiblePassed && hidden.nonEmpty then control.getOrCalculateGradingOf(hidden, forceGrading = true).map(_ => ())
        else Future.successful(())
      }.flatMap(_ => control.getOrCalculateScaffolding(tutor(exercise), retryErrors = true)).onComplete { result =>
        isRunningVar.set(false)
        result match
          case Success(record) =>
            record.outcome match
              case FeedbackOutcome.Completed(hint) =>
                logEvent("Feedback generated")
                startTyping(hintText(hint, fullInfo.homepageInfoNow().languageSelection.human))
              case other => logEvent("Feedback failed: " + other)
          case Failure(error) => logEvent("Feedback failed: " + Option(error.getMessage).getOrElse(error.toString))
      }

    def renderFeedbackBlock(rawText: String, showCursor: Boolean = false, codeSymbols: Map[String, String] = Map.empty): HtmlElement =
      val normalized = Option(rawText).getOrElse("").replace("\r\n", "\n").trim
      val cursorNode: HtmlElement = span(cls := "fd-cursor")
      if normalized.isEmpty then
        if showCursor then p(cursorNode) else div(cls := "fd-empty", "No feedback")
      else
        val lines = normalized.split("\n", -1).toSeq.map(_.trim).filter(_.nonEmpty)

        def isStepLine(line: String): Boolean =
          line.matches("^\\d+\\.\\s+.+") || line.startsWith("-")

        def stripStep(line: String): String =
          line.replaceFirst("^\\d+\\.\\s+", "").stripPrefix("-").trim

        val hasSteps = lines.exists(isStepLine)
        if hasSteps then
          val introLines = lines.takeWhile(l => !isStepLine(l))
          val intro = introLines.mkString(" ").trim
          val steps = lines.filter(isStepLine).map(stripStep)
          val lastIdx = steps.length - 1
          div(
            if intro.nonEmpty then p(highlightText(intro, codeSymbols) *) else emptyNode,
            ol(steps.zipWithIndex.map { case (step, i) =>
              val segs = highlightText(step, codeSymbols)
              if showCursor && i == lastIdx then li((segs :+ cursorNode) *)
              else li(segs *)
            })
          )
        else
          val segs = highlightText(normalized, codeSymbols)
          if showCursor then p((segs :+ cursorNode) *)
          else p(segs *)

    def renderTestItems(tests: Seq[PythonTestResult], kind: String, lang: HumanLanguage): HtmlElement =
      if tests.isEmpty then div(cls := "fd-empty", tx(lang, "No tests", "Keine Tests"))
      else
        ul(
          cls := "fd-list",
          tests.map { t =>
            val clsName = if kind == "pass" then "fd-list-item fd-list-item--pass" else "fd-list-item fd-list-item--fail"
            li(
              cls := clsName,
              div(strong(t.name)),
              t.message.filter(_.trim.nonEmpty).map(msg => div(msg)).getOrElse(emptyNode),
              BlockFeedbackTestResultFormatter.expectedActual(t, lang)
                .map(info => div(s"${info.expectedLabel}: ${info.expected}", br(), s"${info.actualLabel}: ${info.actual}"))
                .getOrElse(emptyNode)
            )
          }
        )

    def debugMessage(exercise: ProgrammingExercise, view: AnswerView): String =
      val codes = DemoTutorScaffolder.unitTests(exercise.graders.availableGraders).map(test =>
        test.testId -> (if test.importance == GradingImportance.HIDDEN_TEST then "<hidden>" else test.pythonTestCode)).toMap
      val tests =
        if view.tests.tests.isEmpty then "tests: <none>"
        else ("tests:" +: view.tests.tests.map { t =>
          s"[${if t.passed then "PASS" else "FAIL"}] ${t.name} code=${codes.getOrElse(t.name, "")} expected=${t.expected} actual=${t.actual}"
        }).mkString("\n")
      val hint = view.hint match
        case FeedbackState.Ended(FeedbackOutcome.Completed(found), at) => s"hint: ${found.author} at $at"
        case other => s"hint: $other"
      Seq(hint, view.tests.runtimeError.map(e => s"runtimeError=${e.take(200).replace("\n", " ↵ ")}").getOrElse("runtimeError=none"),
        tests).mkString("\n")

    div(
      cls := "fd-page",
      idAttr := "feedback-demo",
      div(
        cls := "fd-hero",
        h2(cls := "fd-hero-title", "Feedback Demo"),
        p(cls := "fd-hero-subtitle", child.text <-- tSig(
          "Select an exercise, edit the code, and run feedback to review results.",
          "W\u00e4hle eine Aufgabe, bearbeite den Code und f\u00fchre das Feedback aus."
        ))
      ),
      div(
        cls := "fd-grid",
        div(
          cls := "fd-col fd-col--left",
          div(
            cls := "fd-card",
            div(
              cls := "fd-card-header",
              h3(cls := "fd-card-title", child.text <-- tSig("Session", "Sitzung")),
              span(cls <-- isRunningVar.signal.map(running => if running then "fd-status fd-status--running" else "fd-status fd-status--done"),
                child.text <-- isRunningVar.signal
                .combineWith(languageSignal)
                .map((r, lang) => if r then tx(lang, "Evaluating\u2026", "Bewertung l\u00e4uft\u2026") else tx(lang, "ready", "bereit")))
            ),
            div(
              cls := "fd-field",
              label(child.text <-- tSig("Exercise", "Aufgabe")),
              select(
                value <-- selectedExerciseVar.signal.map(_.elementId.text),
                onChange.mapToValue.map(id => exercises.find(_.elementId.text == id).getOrElse(exercises.head)) --> selectedExerciseVar.set,
                exercises.map { ex =>
                  option(value := ex.elementId.text, child.text <-- fullInfo.signals.textSignal(FeedbackDemoExercises.title(ex)))
                }
              )
            ),
            div(
              cls := "fd-field",
              label(child.text <-- tSig("Language", "Sprache")),
              select(
                value <-- languageSignal.map(_.toString),
                onChange.mapToValue.map {
                  case s if s == AppLanguage.German.toString => AppLanguage.German
                  case _ => AppLanguage.English
                } --> (language => fullInfo.displayControl.changeHumanLanguage(language)),
                option(value := AppLanguage.English.toString, "English"),
                option(value := AppLanguage.German.toString, "Deutsch")
              )
            ),
            div(
              cls := "fd-field",
              label(child.text <-- tSig("Statement", "Aufgabenstellung")),
              div(
                cls := "fd-list-item fd-statement",
                children <-- selectedExerciseVar.signal
                  .flatMapSwitch(ex => ex.instructionText.fold(Val(""))(fullInfo.signals.textSignal(_)))
                  .map(renderInlineCode)
              )
            ),
            div(
              button(
                cls := "fd-button",
                disabled <-- isRunningVar.signal,
                onClick --> (_ => runFeedback()),
                children <-- isRunningVar.signal.combineWith(languageSignal).map { (r, lang) =>
                  if r then
                    Seq(
                      span(cls := "fd-flask"),
                      span(cls := "fd-button-text", tx(lang, "Running", "L\u00e4uft..."))
                    )
                  else
                    Seq(span(cls := "fd-button-text", tx(lang, "Run feedback", "Feedback ausf\u00fchren")))
                }
              )
            ),
            div(
              cls := "fd-field",
              label(child.text <-- tSig("Panels", "Bereiche")),
              toggleL(tSig("Show feedback", "Feedback anzeigen"), showFeedbackVar),
              toggleL(tSig("Show tests", "Tests anzeigen"), showTestsVar),
              toggleL(tSig("Show event log", "Ereignisprotokoll"), showEventLogVar),
              toggleL(tSig("Show debug", "Debug anzeigen"), showDebugVar)
            )
          ),
          child.maybe <-- showEventLogVar.signal.map { show =>
            if show then
              Some(
                div(
                  cls := "fd-card",
                  div(
                    cls := "fd-card-header",
                    h3(cls := "fd-card-title", child.text <-- tSig("Event log", "Ereignisprotokoll"))
                  ),
                  child <-- eventLogVar.signal.combineWith(languageSignal).map { (lines, lang) =>
                    if lines.isEmpty then div(cls := "fd-empty", tx(lang, "No events yet", "Noch keine Ereignisse"))
                    else div(cls := "fd-event-log", lines.map(line => span(line)))
                  }
                )
              )
            else None
          }
        ),
        div(
          cls := "fd-col fd-col--right",
          child.maybe <-- showEditorVar.signal.map { show =>
            if show then
              Some(
                div(
                  cls := "fd-card",
                  div(
                    cls := "fd-card-header",
                    h3(cls := "fd-card-title", child.text <-- tSig("Python editor", "Python Editor"))
                  ),
                  div(
                    cls := "fd-editor",
                    pythonEditor.getDomElement()
                  )
                )
              )
            else None
          },
          child.maybe <-- showFeedbackVar.signal.map { show =>
            if show then
              Some(
                div(
                  className <-- answerView.combineWith(shownHint, hintError).map(feedbackGlowClass),
                  div(
                    cls := "fd-card-header",
                    h3(
                      cls := "fd-card-title",
                      child.text <-- tSig("Feedback", "Feedback"),
                      child.maybe <-- shownHint.combineWith(languageSignal).map { (hint, lang) =>
                        Option.when(hint.exists(_.writtenByLlm))(span(cls := "ai-badge", tx(lang, "AI", "KI")))
                      }
                    )
                  ),
                  child.maybe <-- hintError.map(_.map(err => div(cls := "fd-list-item fd-list-item--fail", s"Error: $err"))),
                  child <-- shownHint.combineWith(typingDoneVar.signal, languageSignal, answerView).map {
                    case (Some(hint), done, lang, view) =>
                      val symbols = extractCodeSymbols(view.code)
                      if !done then
                        div(cls := "fd-feedback", child <-- typedTextVar.signal.map(t => renderFeedbackBlock(t, showCursor = true, symbols)))
                      else
                        div(cls := "fd-feedback", hintText(hint, lang).split("\n\n").toSeq.map(_.trim).filter(_.nonEmpty)
                          .map(item => renderFeedbackBlock(item, codeSymbols = symbols)))
                    case (None, _, lang, _) =>
                      div(cls := "fd-empty", tx(lang, "Run feedback to see results", "Feedback ausf\u00fchren um Ergebnisse zu sehen"))
                  }
                )
              )
            else None
          },
          child.maybe <-- showTestsVar.signal.map { show =>
            if show then
              Some(
                div(
                  cls := "fd-card",
                  div(
                    cls := "fd-card-header",
                    h3(cls := "fd-card-title", child.text <-- tSig("Tests", "Tests"))
                  ),
                  child.maybe <-- answerView.combineWith(languageSignal).map {
                    case (view, lang) if view.tests.tests.nonEmpty =>
                      Some(
                        div(
                          div(cls := "fd-field", label(child.text <-- tSig("Passed", "Bestanden")),
                            renderTestItems(view.tests.tests.filter(_.passed), "pass", lang)),
                          div(cls := "fd-field", label(child.text <-- tSig("Failed", "Fehlgeschlagen")),
                            renderTestItems(view.tests.tests.filterNot(_.passed), "fail", lang))
                        )
                      )
                    case _ => Some(div(cls := "fd-empty", child.text <-- tSig("Run feedback to see test results", "Feedback ausf\u00fchren um Testergebnisse zu sehen")))
                  }
                )
              )
            else None
          },
          child.maybe <-- showDebugVar.signal.map { show =>
            if show then
              Some(
                div(
                  cls := "fd-card",
                  div(
                    cls := "fd-card-header",
                    h3(cls := "fd-card-title", child.text <-- tSig("Debug", "Debug"))
                  ),
                  child <-- selectedExerciseVar.signal.combineWith(answerView).map((exercise, view) => pre(debugMessage(exercise, view)))
                )
              )
            else None
          }
        )
      ),
      languageSignal --> { lang =>
        Option(dom.document.getElementById("fdBackBtn")).foreach { el =>
          el.textContent = "\u2190 " + tx(lang, "Back", "Zur\u00fcck")
        }
      },
      pythonCodeVar.signal.changes --> (code => commitCode(selectedExerciseVar.now(), code)),
      // The editor follows the selected answer where it changes elsewhere, as when the browser's copy arrives.
      answerView.map(_.code).distinct --> (code => if code != pythonCodeVar.now() then pythonCodeVar.set(code)),
      selectedExerciseVar.signal.distinct.changes --> { _ =>
        stopTyping()
        logEvent("Exercise changed")
      },
      onUnmountCallback { _ =>
        isRunningVar.set(false)
        stopTyping()
        controller.sync.sendPending()
      })
