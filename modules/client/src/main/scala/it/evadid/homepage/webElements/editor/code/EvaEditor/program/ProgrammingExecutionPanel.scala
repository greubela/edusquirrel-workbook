package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.user.ProgramRunner
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.vm.conversion.layer.{StructurePath, StructureType}
import it.evadid.vm.simulation.BeProgramInterpreter
import it.evadid.vm.simulation.python.{ProgramLogKind, ProgramTrace}
import it.evadid.workbook.abstractions.annotation.{AnnotationRequest, AnnotationState, AnnotationStatus}

/** Eva's console, shown in its program output side tab: a trace annotation of the current answer
  * ([[ProgramTraceSource]]) in one read-only console that is always shown: printed output, the error stream and
  * traced calls in the order they happened, each in its own colour, live while the program runs. One Run requests a
  * new trace of the kind of run the user's setting chooses ([[ProgramTraceSource.shownRun]]: statically or in Pyodide)
  * and shows it; while one is requested or running, Stop takes its place and stops it (a run stops by itself only at
  * its time limit, [[it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.timeout]]); the trace stays with
  * its answer. Where the exercise offers several kinds and `openSettings` is given, a failed run of a program that can
  * run names the setting with a link to it. Run follows `run`, whether what a run executes can run
  * ([[ProgramRunState]], shared with the green flags): disabled while it is analysed, disabled with the reason (also
  * the status) while it cannot run, and with a warning icon beside its own while running changes code (converting it to
  * Python); the reason or the changes are its tooltip and description. Every request answers in the status: an
  * unchanged program's completed run is shown again, not run again, and the status says so. The status names the
  * main method the shown run executed ([[ProgramTrace.main]]), `Main.main()`; with `reveal`, its class and method are
  * links that select them in the editor. A run of a Java or Python program without one says that no main method was
  * found, so only the code outside functions and classes ran ([[ProgramTraceSource.Run.startsAtMain]]). The action bar
  * holds Run (or Stop) and Debug, which opens the `debug`ger while it is available (otherwise its tooltip says it is
  * not). Where several kinds of run have a result for the answer
  * (statically and in Pyodide), each result is a tab ([[HtmlTabbedElement]]) the user can view
  * ([[ProgramTraceSource.view]]); Run shows the kind it runs again.
  */
final class ProgrammingExecutionPanel(
    run: Signal[ProgramRunState.Shown],
    labels: ProgrammingExecutionLabels,
    trace: ProgramTraceSource,
    reveal: Option[Observer[StructurePath]] = None,
    openSettings: Option[Observer[Unit]] = None,
    debug: Option[ProgrammingExecutionPanel.Debug] = None
) extends HtmlAppElement {

  import ProgrammingExecutionPanel.{console, executedMethod, lines}

  private def debugButton: Element = {
    val available = debug.fold(Val(false))(_.available)
    button(typ := "button", disabled <-- available.map(!_), UiIcon.Debug.element, span(child.text <-- labels.debug),
      title <-- available.flatMapSwitch(if _ then labels.debug else labels.debugUnavailable),
      onClick --> (_ => debug.foreach(_.open())))
  }

  override def getDomElement(): Element = {
    val shown = trace.shownRun

    /** Whether a run of `kind` was requested and has no result yet: its Stop then takes its Run's place. */
    def pendingOf(kind: ProgramTraceSource.Run): Signal[Boolean] = kind.annotation.map(_.exists {
      case _: AnnotationState.Generated[?] => false
      case _ => true
    }).distinct

    val pending: Signal[Boolean] = shown.flatMapSwitch(pendingOf).distinct

    /** Run and Stop of the chosen kind. The button taking the other's place keeps the keyboard focus. */
    def controls: Seq[Modifier[HtmlElement]] = {
      val runEntry = ProgramRunState.entry(run, labels.run, labelShown = true, "programming-execution__warning")
      // As a language tab: the warning icon beside Run's own; its tooltip and description list the changes, or say why
      // it cannot run.
      val runButton = button(typ := "button", hidden <-- pending, UiIcon.Run.element, runEntry.button,
        span(child.text <-- labels.run), onClick --> (_ => trace.run(AnnotationRequest.OfAnswer)))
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

      /** Running, stopped, why the program cannot run, or finished (without output when the console stays empty). A
        * completed trace recorded before the latest request answered it unchanged ([[ProgramTraceSource.Run.requested]]):
        * the status says so before it.
        */
      val state: Signal[String] = annotation.combineWith(requested, run.map(_.reason)).flatMapSwitch {
        case (Some(_: (AnnotationState.Running[?] | AnnotationState.Requested[?])), _, _) => labels.running
        case (Some(AnnotationState.Generated(AnnotationStatus.Stopped, _, _)), _, _) => labels.stopped
        case (_, _, Some(reason)) => Val(reason)
        case (shownTrace@Some(AnnotationState.Generated(AnnotationStatus.Completed, _, at)), requestedAt, _) =>
          val finished = if lines(shownTrace).isEmpty then labels.finishedWithoutOutput else labels.finished
          if requestedAt.exists(_.isAfter(at)) then labels.unchanged.combineWith(finished).map(_ + " " + _) else finished
        case _ => Val("")
      }

      div(cls := "programming-execution__result",
        p(cls := "programming-execution__status", role := "status",
          // Each request shows the status anew, so Run visibly answers even when it shows the recorded run again.
          child <-- requested.map(time => span(cls := "programming-execution__state",
            cls("programming-execution__state--requested") := time.nonEmpty, child.text <-- state)),
          child.maybe <-- annotation.map(_.flatMap(ProgrammingExecutionPanel.traceOf).map(_.main)).distinct
            .combineWith(kind.startsAtMain, labels.executedMethod, labels.noMainMethod).map {
              case (Some(Some(main)), _, text, _) => Some(executedMethod(text, main, reveal))
              case (Some(None), true, _, none) => Some(span(cls := "programming-execution__main", none))
              case _ => None
            },
          // A failed run of a program that the other kind of run may run points to the setting choosing it.
          // (Not while the program cannot run at all: no kind of run helps then.)
          openSettings.filter(_ => trace.choosable).fold(emptyMod)(open => child.maybe <-- annotation.map(_.exists {
            case AnnotationState.Generated(AnnotationStatus.Failed(_), _, _) => true
            case _ => false
          }).combineWith(run.map(_.runnable)).map(_ && _).distinct.map(Option.when(_)(span(cls := "programming-execution__settings",
            button(typ := "button", child.text <-- labels.chooseRunner, onClick.mapToUnit --> open)))))),
        console(annotation, labels.console, labels.stoppedAt))
    }

    // One tab per kind of run, created once: the kinds with a result and the one viewed are offered.
    val tabs = trace.runs.map(kind => ProgrammingExecutionPanel.ResultTab(kind, labels.runnerOf(kind.runner), result))
    val viewed = trace.viewedRun.map(kind => tabs.find(_.kind == kind))
    val offered = trace.withResults.combineWith(trace.viewedRun).map((found, kind) => tabs.filter(tab => found.contains(tab.kind) || tab.kind == kind))
    val results = HtmlTabbedElement[Unit, ProgrammingExecutionPanel.ResultTab](offered, (), viewed, tab => trace.view(tab.kind), labels.runner)

    sectionTag(cls := "programming-execution", aria.label <-- labels.console,
      div(cls := "eva-editor__segments", role := "toolbar", aria.label <-- labels.console,
        controls,
        debugButton),
      // Several kinds' results each have a tab; a single one shows without.
      results.element(root = Seq(cls := "programming-execution__results"), onlyWithChoice = true))
  }
}

object ProgrammingExecutionPanel {
  /** The debugger Debug opens while it is `available` (the shown editor has one,
    * [[it.evadid.homepage.webElements.editor.code.EvaEditor.debug.ProgramDebugger]]).
    */
  final case class Debug(available: Signal[Boolean], open: () => Unit)

  /** A read-only console of `annotation` ([[lines]]): output as printed, errors and traced calls in their own colours,
    * named `label`, a run stopped at a part that cannot run worded by `stoppedAt`; also the debugger's output so far.
    */
  def console(annotation: Signal[Option[AnnotationState[ProgramTrace]]], label: Signal[String],
      stoppedAt: Signal[String] = Val(raisedAt)): Element =
    pre(cls := "program-console", role := "log", aria.live := "polite", aria.label <-- label, tabIndex := 0,
      // Each entry keeps its element while the run appends more; the recorded result may still correct it.
      children <-- annotation.combineWith(stoppedAt).map(lines).split(_.index)((_, _, line) =>
        span(cls <-- line.map(entry => lineClass(entry.kind)), child.text <-- line.map(_.text))))

  /** The tab of the result of one kind of run, captioned with the setting's name of the kind. */
  private final case class ResultTab(kind: ProgramTraceSource.Run, caption: Signal[String], body: ProgramTraceSource.Run => Element)
    extends HtmlTabElement[Unit] {
    override def tabKey: String = kind.format.name

    override def caption(context: Unit): Signal[String] = caption

    override def icon: UiIcon = kind.runner match {
      case ProgramRunner.Static => UiIcon.Console
      case ProgramRunner.Pyodide => UiIcon.Python
    }

    override def content(context: Unit): HtmlAppElement = new HtmlAppElement {
      override def getDomElement(): Element = body(kind)
    }
  }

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
    // Steps reach no console: only stepped runs log them, and their steps are read from the log (ProgramSteps.of).
    case ProgramLogKind.Call | ProgramLogKind.Step => "program-console__call"
    case ProgramLogKind.Warning => "program-console__warning"
  }

  /** The trace an annotation shows: running or recorded. */
  private def traceOf(annotation: AnnotationState[ProgramTrace]): Option[ProgramTrace] = annotation match {
    case AnnotationState.Running(partial, _) => Some(partial)
    case AnnotationState.Generated(_, value, _) => Some(value)
    case AnnotationState.Requested(_) => None
  }

  /** How a run's error reads when it reached a part that cannot run, `_` that part's first line: the written
    * Python's ([[it.evadid.vm.conversion.RunnableSource]]) or the static run's.
    */
  private val raisedAt = "EvaNotSupported: _"
  private val stoppedPrefixes = Seq("EvaNotSupported: ", BeProgramInterpreter.stoppedAt)

  /** The part a run's error `message` stopped at, when it reached a part that cannot run (decision D7 of
    * docs/messages.md): the first line its last line names.
    */
  def stoppedPart(message: String): Option[String] = {
    val last = message.linesIterator.toSeq.lastOption.getOrElse("")
    stoppedPrefixes.find(last.startsWith).map(prefix => last.drop(prefix.length))
  }

  /** The console of an annotation: a mark for omitted earlier entries, then the trace's entries, then the reason a
    * failed run gives. Output and errors appear as written; a traced call takes a line of its own, ending the line
    * printed before it. A line depends only on its entry and the one before. A run stopped at a part that cannot run gives
    * that part as `stoppedAt` words it, without the frames of the written Python (decision D7 of docs/messages.md).
    */
  private[program] def lines(annotation: Option[AnnotationState[ProgramTrace]], stoppedAt: String = raisedAt): Vector[Line] = {
    val trace = annotation.flatMap(traceOf).getOrElse(ProgramTrace.empty)
    val failure = annotation.collect { case AnnotationState.Generated(AnnotationStatus.Failed(message), _, _) =>
      stoppedPart(message).fold(message)(part => stoppedAt.filledIn(Seq(part)))
    }
    val entries = trace.entries

    def endsLine(index: Int) = index < 0 || entries(index).kind == ProgramLogKind.Call || entries(index).message.endsWith("\n")

    val omitted = Option.when(trace.omitted > 0)(Line(-1, ProgramLogKind.Call, "…\n"))
    val shown = entries.indices.map { index =>
      val event = entries(index)
      val text = event.kind match {
        case ProgramLogKind.Call => (if endsLine(index - 1) then "" else "\n") + event.message + "\n"
        case _ => event.message
      }
      Line(trace.omitted + index, event.kind, text)
    }
    val reason = failure.map(message => Line(trace.omitted + entries.size, ProgramLogKind.Error,
      (if endsLine(entries.size - 1) then "" else "\n") + message))
    (omitted ++ shown ++ reason).toVector
  }
}
