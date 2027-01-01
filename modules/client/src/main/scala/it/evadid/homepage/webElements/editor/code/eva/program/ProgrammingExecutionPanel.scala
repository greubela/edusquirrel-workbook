package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{LatestResultStatus, Stepper, UiIcon}
import it.evadid.core.datastructures.state.{Freshness, LatestResult, Loadable}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.layer.{StructurePath, StructureType}
import it.evadid.vm.execution.BeProgramInterpreter
import it.evadid.vm.execution.{ProgramLog, ProgramLogKind, ProgramRunRecord}
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackState}

/** Eva's console, shown in its program output side tab: a trace annotation of the current answer
  * ([[ProgramTraceSource]]) in one read-only console that is always shown: printed output, the error stream and
  * traced calls in the order they happened, each in its own colour, live while the program runs. One Run requests a
  * new trace by the engine the user's setting chooses ([[ProgramTraceSource.shownRun]]: statically, in Pyodide, or in Pyodide
  * else statically)
  * and shows it; while one is requested or running, Stop takes its place and stops it (a run stops by itself only at
  * its time limit, [[it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.timeout]]); the trace stays with
  * its answer. Where several engines run and `openSettings` is given, a failed run of a program that can
  * run names the setting with a link to it. Run follows `run`, whether what a run executes can run
  * ([[ProgramRunState]], shared with the green flags): disabled while it is analysed, disabled with the reason (also
  * the status) while it cannot run, and with a warning icon beside its own while running changes code (converting it to
  * Python); the reason or the changes are its tooltip and description. Every request answers in the status: an
  * unchanged program's completed run is shown again, not run again, and the status says so. The status names the
  * main method the shown run executed ([[ProgramRunRecord.main]]), `Main.main()`; with `reveal`, its class and method are
  * links that select them in the editor. A run of a Java or Python program without one says that no main method was
  * found, so only the code outside functions and classes ran ([[ProgramTraceSource.Run.startsAtMain]]). The action bar
  * holds Run (or Stop) and Debug, which opens the `debug`ger while it is available (otherwise its tooltip says it is
  * not). Only the result of the engine the setting chooses is shown; another engine's result stays with its answer and
  * shows again once the setting chooses it.
  */
final class ProgrammingExecutionPanel(
    run: Signal[ProgramRunState.Shown],
    labels: ProgrammingExecutionLabels,
    trace: ProgramTraceSource,
    reveal: Option[Observer[StructurePath]] = None,
    openSettings: Option[Observer[Unit]] = None,
    debug: Option[ProgrammingExecutionPanel.Debug] = None,
    mains: Option[ProgrammingExecutionPanel.Mains] = None
) extends HtmlAppElement {

  import ProgrammingExecutionPanel.{console, executedMethod, failureOf, lines}

  private def debugButton: Element = {
    val available = debug.fold(Val(false))(_.available)
    button(typ := "button", disabled <-- available.map(!_), UiIcon.Debug.element, span(child.text <-- labels.debug),
      title <-- available.flatMapSwitch(if _ then labels.debug else labels.debugUnavailable),
      onClick --> (_ => debug.foreach(_.open())))
  }

  override def getDomElement(): Element = {
    val shown = trace.shownRun
    // The main method Run runs, of several: the first until another is chosen.
    val chosenMain = Var(0)
    val all = mains.fold(Val(Vector.empty[StructurePath]))(_.all)
    val runMain: Signal[Option[StructurePath]] = all.combineWith(chosenMain.signal).map((paths, index) =>
      Option.when(index > 0)(paths.lift(index)).flatten).distinct

    /** Whether a run of `kind` was requested and has no result yet: its Stop then takes its Run's place. */
    def pendingOf(kind: ProgramTraceSource.Run): Signal[Boolean] = kind.annotation.map {
      case _: (FeedbackState.Requested[?] | FeedbackState.Running[?]) => true
      case _ => false
    }.distinct

    val pending: Signal[Boolean] = shown.flatMapSwitch(pendingOf).distinct

    /** Run and Stop of the chosen kind. The button taking the other's place keeps the keyboard focus. */
    def controls: Seq[Modifier[HtmlElement]] = {
      val runEntry = ProgramRunState.entry(run, labels.run, labelShown = true, "programming-execution__warning")
      // As a language tab: the warning icon beside Run's own; its tooltip and description list the changes, or say why
      // it cannot run.
      val runButton = button(typ := "button", hidden <-- pending, UiIcon.Run.element, runEntry.button,
        span(child.text <-- labels.run), onClick.compose(_.sample(runMain)) --> {
          case Some(main) => mains.foreach(_.run(main))
          case None => trace.run(AnnotationRequest.OfAnswer)
        })
      val stopButton = button(typ := "button", hidden <-- pending.map(!_), title <-- labels.stop,
        UiIcon.Stop.element, span(child.text <-- labels.stop), onClick.compose(_.sample(shown)) --> (_.stop()))
      Seq(runButton, stopButton, runEntry.description, pending.changes.delay(0) --> { now =>
        val (from, to) = if now then (runButton, stopButton) else (stopButton, runButton)
        if org.scalajs.dom.document.activeElement == from.ref then to.ref.focus()
      })
    }

    /** The result of `kind`: its status, then its console. */
    def result(kind: ProgramTraceSource.Run): Element = {
      val annotation = kind.annotation
      val requested = kind.requested

      /** Running, stopped, why the program cannot run, why no run came about (its cause, [[FeedbackFailure]]), or
        * finished (without output when the console stays empty); nothing for a program that ended with an error, which
        * its console shows. A completed trace recorded before the latest request answered it unchanged
        * ([[ProgramTraceSource.Run.requested]]): the status says so before it.
        */
      val state: Signal[String] = annotation.combineWith(requested, run.map(_.reason)).flatMapSwitch {
        case (_: (FeedbackState.Running[?] | FeedbackState.Requested[?]), _, _) => labels.running
        case (FeedbackState.Ended(FeedbackOutcome.Stopped(_), _), _, _) => labels.stopped
        case (_, _, Some(reason)) => Val(reason)
        case (FeedbackState.Ended(FeedbackOutcome.Failed(failure, _), _), _, _) => labels.failure(failure.cause)
        case (FeedbackState.Ended(FeedbackOutcome.Completed(trace), at), requestedAt, _) if trace.completed =>
          val finished = if trace.log.entries.isEmpty then labels.finishedWithoutOutput else labels.finished
          if requestedAt.exists(_.isAfter(at)) then labels.unchanged.combineWith(finished).map(_ + " " + _) else finished
        case _ => Val("")
      }

      div(cls := "programming-execution__result",
        p(cls := "programming-execution__status", role := "status",
          // Each request shows the status anew, so Run visibly answers even when it shows the recorded run again.
          child <-- requested.map(time => span(cls := "programming-execution__state",
            cls("programming-execution__state--requested") := time.nonEmpty, child.text <-- state)),
          child.maybe <-- annotation.map(ProgrammingExecutionPanel.traceOf(_).map(_.main)).distinct
            .combineWith(kind.startsAtMain, labels.executedMethod, labels.noMainMethod).map {
              case (Some(Some(main)), _, text, _) => Some(executedMethod(text, main, reveal))
              case (Some(None), true, _, none) => Some(span(cls := "programming-execution__main", none))
              case _ => None
            },
          // A failed run of a program that the other kind of run may run points to the setting choosing it.
          // (Not while the program cannot run at all: no kind of run helps then.)
          openSettings.filter(_ => trace.choosable).fold(emptyMod)(open => child.maybe <-- annotation.map(failureOf(_).nonEmpty).combineWith(run.map(_.runnable)).map(_ && _).distinct.map(Option.when(_)(span(cls := "programming-execution__settings",
            button(typ := "button", child.text <-- labels.chooseRunner, onClick.mapToUnit --> open)))))),
        LatestResultStatus.line(kind.latest, labels.latest),
        console(annotation, labels.console, labels.latest.messages, labels.stoppedAt, kind.latest))
    }

    // One result per kind of run, created once; the console shows the one the setting chooses.
    val results = trace.runs.map(kind => kind -> result(kind)).toMap

    sectionTag(cls := "programming-execution", aria.label <-- labels.console,
      mains.map(_ => child.maybe <-- all.map(_.size > 1).distinct.map(Option.when(_)(Stepper(all.map(_.size), chosenMain.signal, chosenMain.set,
        all.combineWith(chosenMain.signal).map((paths, index) => paths.lift(index).fold("")(_.label)),
        Stepper.Labels(labels.previousMain, labels.nextMain), cls := "programming-execution__mains")))),
      div(cls := "eva-editor__segments", role := "toolbar", aria.label <-- labels.console,
        controls,
        debugButton),
      child <-- shown.map(results))
  }
}

object ProgrammingExecutionPanel {
  /** The debugger Debug opens while it is `available` (the shown editor has one,
    * [[it.evadid.homepage.webElements.editor.code.eva.debug.ProgramDebugger]]).
    */
  final case class Debug(available: Signal[Boolean], open: () => Unit)

  /** The program's main methods (`all`, the first being where a run starts by default), stepped through above Run where
    * there are several; Run then runs the one shown, through `run` as its green flag does.
    */
  final case class Mains(all: Signal[Vector[StructurePath]], run: StructurePath => Unit)

  /** A read-only console of `annotation` ([[lines]]): output as printed, errors and traced calls in their own colours,
    * named `label`, a run stopped at a part that cannot run worded by `stoppedAt`, other reasons by `messages`; also the
    * debugger's output so far.
    * While the `latest` run is not the answer's own (pending or outdated), it shows that one, dimmed while outdated
    * ([[LatestResultStatus]]).
    */
  def console(annotation: Signal[FeedbackState[ProgramRunRecord]], label: Signal[String], messages: Signal[MessageText => String],
      stoppedAt: Signal[String] = Val(raisedAt), latest: Signal[Option[LatestResult[?, ProgramRunRecord]]] = Val(None)): Element =
    consoleOf(annotation.combineWith(latest, stoppedAt, messages).map {
      case (_, Some(LatestResult(Some(earlier), _, freshness)), stopped, message) if freshness != Freshness.Current =>
        linesOf(Some(earlier), earlier.failure, stopped, message)
      case (own, _, stopped, message) => lines(own, message, stopped)
    }, label).amend(LatestResultStatus.dimmed(latest))

  /** The console of a program's static run as `analysis` holds it: nothing was requested and nothing is recorded. Its
    * problem stands in it as an error's reason does.
    */
  def output(analysis: Signal[Loadable[ProgramAnalysis]], labels: ProgrammingExecutionLabels): Element =
    consoleOf(analysis.combineWith(labels.stoppedAt, labels.latest.messages).map {
      case (Loadable.Ready(result), stopped, message) => result.previewRun.fold(reason => linesOf(None, Some(reason), stopped, message),
        run => linesOf(Some(run), run.failure, stopped, message))
      case (failed: Loadable.Failed, stopped, message) => linesOf(None, Some(MessageText.Untranslated(failed.message)), stopped, message)
      case (Loadable.Pending, _, _) => Vector.empty
    }, labels.console)

  private def consoleOf(lines: Signal[Vector[Line]], label: Signal[String]): HtmlElement =
    pre(cls := "program-console", role := "log", aria.live := "polite", aria.label <-- label, tabIndex := 0,
      // Each entry keeps its element while the run appends more; the recorded result may still correct it.
      children <-- lines.split(_.index)((_, _, line) =>
        span(cls <-- line.map(entry => lineClass(entry.kind)), child.text <-- line.map(_.text))))

  /** `label Main.main()`: each class and function of `main` (Python's module code left out), a link to it with `reveal`;
    * functions end in `()`, their parameter types left out.
    */
  private[program] def executedMethod(label: String, main: StructurePath, reveal: Option[Observer[StructurePath]]): Element = {
    val parts = main.definitions.indices.filterNot(main.definitions(_).typeToDefine == StructureType.Module).map { index =>
      val definition = main.definitions(index)
      val name = definition.identifierGiven + (if definition.typeToDefine == StructureType.Function then "()" else "")
      val target = StructurePath(main.definitions.take(index + 1))
      reveal.fold[Modifier[HtmlElement]](name)(to =>
        button(typ := "button", name, onClick.mapTo(target) --> to))
    }
    span(cls := "programming-execution__main", label, " ",
      parts.zipWithIndex.flatMap((part, index) => if index == 0 then Seq(part) else Seq[Modifier[HtmlElement]](".", part)))
  }

  /** One line of the console: an entry keyed by its position in the whole log, or a note before or after the entries. */
  private[program] final case class Line(index: Int, kind: ProgramLogKind, text: String)

  private[program] def lineClass(kind: ProgramLogKind): String = kind match {
    case ProgramLogKind.Output => "program-console__output"
    case ProgramLogKind.Error => "program-console__error"
    // Steps reach no console: a stepped run keeps them apart from its log (ProgramRunRecord.of).
    case ProgramLogKind.Call | ProgramLogKind.Step => "program-console__call"
    case ProgramLogKind.Warning => "program-console__warning"
  }

  /** The run an annotation shows: running or recorded. */
  private def traceOf(annotation: FeedbackState[ProgramRunRecord]): Option[ProgramRunRecord] = annotation match {
    case FeedbackState.Running(partial, _) => partial
    case FeedbackState.Ended(outcome, _) => outcome.arrived
    case _ => None
  }

  /** Why a recorded run failed: the program's error (it failed, could not start, timed out or exceeded its limits), or
    * the failure of the run itself in English ([[FeedbackFailure.detail]], its cause is the status).
    */
  private def failureOf(annotation: FeedbackState[ProgramRunRecord]): Option[MessageText] = annotation match {
    case FeedbackState.Ended(FeedbackOutcome.Completed(trace), _) => trace.failure
    case FeedbackState.Ended(FeedbackOutcome.Failed(failure, _), _) => Some(MessageText.Untranslated(failure.detail))
    case _ => None
  }

  /** How a run's error reads when it reached a part that cannot run, `_` that part's first line: the written
    * Python's ([[it.evadid.vm.conversion.RunnableSource]]) or the static run's.
    */
  private[program] val raisedAt = "EvaNotSupported: _"
  private val stoppedPrefixes = Seq("EvaNotSupported: ", BeProgramInterpreter.stoppedAt)

  /** The part a run's error `message` stopped at, when it reached a part that cannot run (decision D7 of
    * docs/architecture/messages.md): the first line its last line names.
    */
  def stoppedPart(message: String): Option[String] = {
    val last = message.linesIterator.toSeq.lastOption.getOrElse("")
    stoppedPrefixes.find(last.startsWith).map(prefix => last.drop(prefix.length))
  }

  /** The console of an annotation: the log's entries, then the reason a
    * failed run gives. Output and errors appear as written; a traced call takes a line of its own, ending the line
    * printed before it. A line depends only on its entry and the one before. A run stopped at a part that cannot run gives
    * that part as `stoppedAt` words it, without the frames of the written Python (decision D7 of docs/architecture/messages.md);
    * `message` words any other reason.
    */
  private[program] def lines(annotation: FeedbackState[ProgramRunRecord], message: MessageText => String,
      stoppedAt: String = raisedAt): Vector[Line] =
    linesOf(traceOf(annotation), failureOf(annotation), stoppedAt, message)

  /** The console of the run `run` and the reason `failed` gives ([[lines]]). */
  private def linesOf(run: Option[ProgramRunRecord], failed: Option[MessageText], stoppedAt: String, message: MessageText => String): Vector[Line] = {
    val trace = run.fold(ProgramLog.empty)(_.log)
    val failure = failed.map(message).map(words => stoppedPart(words).fold(words)(part => stoppedAt.filledIn(Seq(part))))
    val entries = trace.entries

    def endsLine(index: Int) = index < 0 || entries(index).kind == ProgramLogKind.Call || entries(index).message.endsWith("\n")

    val shown = entries.indices.map { index =>
      val event = entries(index)
      val text = event.kind match {
        case ProgramLogKind.Call => (if endsLine(index - 1) then "" else "\n") + event.message + "\n"
        case _ => event.message
      }
      Line(index, event.kind, text)
    }
    val reason = failure.map(words => Line(entries.size, ProgramLogKind.Error,
      (if endsLine(entries.size - 1) then "" else "\n") + words))
    (shown ++ reason).toVector
  }
}
