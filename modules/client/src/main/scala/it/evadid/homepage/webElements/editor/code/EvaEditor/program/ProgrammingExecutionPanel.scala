package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.vm.conversion.layer.{StructurePath, StructureType}
import it.evadid.vm.simulation.python.{ProgramLogKind, ProgramTrace}
import it.evadid.workbook.abstractions.annotation.{AnnotationRequest, AnnotationState, AnnotationStatus}

/** Eva's console, shown in its program output side tab: a trace annotation of the current answer
  * ([[ProgramTraceSource]]) in one read-only console that is always shown: printed output, the error stream and
  * traced calls in the order they happened, each in its own colour, live while the program runs. Each kind of run
  * (statically, in Pyodide) has its own Run, which requests a new trace of that kind and shows it in the console (the
  * pressed Run is the one shown); while one is requested or running, Stop takes its Run's place and stops it (a run stops by itself only at its
  * time limit, [[it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.timeout]]); the trace stays with its
  * answer. Run follows `run`, whether what a run executes can run
  * ([[ProgramRunState]], shared with the green flags): disabled while it is analysed, disabled with the reason (also
  * the status) while it cannot run, and with a warning icon beside its own while running changes code (converting it to
  * Python); the reason or the changes are its tooltip and description. Every request answers in the status: an
  * unchanged program's completed run is shown again, not run again, and the status says so. The status names the
  * main method the shown run executed ([[ProgramTrace.main]]), `Main.main()`; with `reveal`, its class and method are
  * links that select them in the editor. A run of a Java or Python program without one says that no main method was
  * found, so only the code outside functions and classes ran ([[ProgramTraceSource.Run.startsAtMain]]). The action bar starts with further `actions` (such as the answer history's reset),
  * then holds two per row: the `transfers` (project download and import), then each kind's Run (or Stop) and Debug,
  * which opens the `debug`ger while it is available (otherwise its tooltip says it is not).
  */
final class ProgrammingExecutionPanel(
    run: Signal[ProgramRunState],
    labels: ProgrammingExecutionLabels,
    trace: ProgramTraceSource,
    transfers: Seq[Modifier[HtmlElement]] = Nil,
    actions: Seq[Element] = Nil,
    reveal: Option[Observer[StructurePath]] = None,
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

    /** A kind's Run and Stop, Run pressed while the console shows its trace. The button taking the other's place keeps
      * the keyboard focus.
      */
    def controls(kind: ProgramTraceSource.Run): Seq[Modifier[HtmlElement]] = {
      val pending = pendingOf(kind)
      val label = labels.run(kind.format)
      val runEntry = ProgramRunState.entry(run, label, labelShown = true, "programming-execution__warning")
      // As a language tab: the warning icon beside Run's own; its tooltip and description list the changes, or say why
      // it cannot run.
      val runButton = button(typ := "button", hidden <-- pending, UiIcon.Run.element, runEntry.button,
        aria.pressed <-- trace.shown.signal.map(_ == kind.format).map(_.toString),
        span(child.text <-- label), onClick --> (_ => trace.run(kind.format, AnnotationRequest.OfAnswer)))
      val stopButton = button(typ := "button", hidden <-- pending.map(!_), title <-- labels.stop.combineWith(label).map((stop, of) => s"$stop: $of"),
        UiIcon.Stop.element, span(child.text <-- labels.stop), onClick --> (_ => kind.stop()))
      Seq(runButton, stopButton, runEntry.description, pending.changes.delay(0) --> { now =>
        val (from, to) = if now then (runButton, stopButton) else (stopButton, runButton)
        if org.scalajs.dom.document.activeElement == from.ref then to.ref.focus()
      })
    }

    val annotation = shown.flatMapSwitch(_.annotation)
    val requested = shown.flatMapSwitch(_.requested)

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

    sectionTag(cls := "programming-execution", aria.label <-- labels.console,
      div(cls := "eva-editor__segments", role := "toolbar", aria.label <-- labels.console,
        actions, transfers, trace.runs.flatMap(controls),
        debugButton),
      p(cls := "programming-execution__status", role := "status",
        // Each request shows the status anew, so Run visibly answers even when it shows the recorded run again.
        child <-- requested.map(time => span(cls := "programming-execution__state",
          cls("programming-execution__state--requested") := time.nonEmpty, child.text <-- state)),
        child.maybe <-- annotation.map(_.flatMap(ProgrammingExecutionPanel.traceOf).map(_.main)).distinct
          .combineWith(shown.flatMapSwitch(_.startsAtMain), labels.executedMethod, labels.noMainMethod).map {
            case (Some(Some(main)), _, text, _) => Some(executedMethod(text, main, reveal))
            case (Some(None), true, _, none) => Some(span(cls := "programming-execution__main", none))
            case _ => None
          }),
      console(annotation, labels.console))
  }
}

object ProgrammingExecutionPanel {
  /** The debugger Debug opens while it is `available` (the shown editor has one, [[it.evadid.homepage.webElements.editor.code.EvaEditor.debug.ProgramDebugger]]). */
  final case class Debug(available: Signal[Boolean], open: () => Unit)

  /** A read-only console of `annotation` ([[lines]]): output as printed, errors and traced calls in their own colours,
    * named `label`; also the debugger's output so far.
    */
  def console(annotation: Signal[Option[AnnotationState[ProgramTrace]]], label: Signal[String]): Element =
    pre(cls := "program-console", role := "log", aria.live := "polite", aria.label <-- label, tabIndex := 0,
      // Each entry keeps its element while the run appends more; the recorded result may still correct it.
      children <-- annotation.map(lines).split(_.index)((_, _, line) =>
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

  /** The console of an annotation: a mark for omitted earlier entries, then the trace's entries, then the reason a
    * failed run gives. Output and errors appear as written; a traced call takes a line of its own, ending the line
    * printed before it. A line depends only on its entry and the one before.
    */
  private[program] def lines(annotation: Option[AnnotationState[ProgramTrace]]): Vector[Line] = {
    val trace = annotation.flatMap(traceOf).getOrElse(ProgramTrace.empty)
    val failure = annotation.collect { case AnnotationState.Generated(AnnotationStatus.Failed(message), _, _) => message }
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
