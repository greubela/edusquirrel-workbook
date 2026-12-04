package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.simulation.python.{ProgramLogKind, ProgramTrace}
import it.evadid.workbook.abstractions.annotation.{AnnotationRequest, AnnotationState, AnnotationStatus}
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** Eva's console, shown in its program output side tab: the trace annotation of the current answer
  * ([[ProgramTraceSource]]) in one read-only console that is always shown: printed output, the error stream and
  * traced calls in the order they happened, each in its own colour, live while the program runs. Run requests a new
  * trace and Stop stops it; the trace stays with its answer. Whether the answer can run, and why not, comes from the
  * [[ProgramAnalyzer]]; it depends only on the programming state, not on the editor's language. Run shows `runWarning`
  * (the relevant changes committing the editor's drafts before running makes) as a warning icon beside its own, as its
  * tooltip and as its description; the status names the main method the shown run started at
  * ([[ProgramTrace.main]]). Further `actions` (such as the project download) join Run and Stop in its action bar.
  */
final class ProgrammingExecutionPanel(
    source: Signal[ProgrammingState],
    labels: ProgrammingExecutionLabels,
    trace: ProgramTraceSource,
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    actions: Seq[Element] = Nil,
    runWarning: Signal[Option[String]] = Val(None)
) extends HtmlAppElement {
  import ProgrammingExecutionPanel.{lineClass, lines}

  private val runWarningId = s"run-warning-${java.util.UUID.randomUUID()}"

  override def getDomElement(): Element = {
    val status = analyzer.statusOf(source)
    /** Why the program cannot run, or `None` while it can or is still analysed. */
    val unavailable: Signal[Option[String]] = status.map {
      case Status.Failed(reason) => Some(reason)
      case Status.Ready(analysis) => analysis.python.left.toOption
      case Status.Pending => None
    }
    val runnable = status.map {
      case Status.Ready(analysis) => analysis.python.isRight
      case _ => false
    }
    val running = trace.annotation.map(_.exists(_.isInstanceOf[AnnotationState.Running[?]]))

    /** Running, stopped, or why the program cannot run. */
    val state = trace.annotation.combineWith(unavailable, labels.running, labels.stopped, labels.unavailable).map {
      case (Some(_: AnnotationState.Running[?]), _, runningText, _, _) => runningText
      case (Some(AnnotationState.Generated(AnnotationStatus.Stopped, _, _)), _, _, stoppedText, _) => stoppedText
      case (_, Some(reason), _, _, unavailableText) => s"$unavailableText ($reason)"
      case _ => ""
    }

    sectionTag(cls := "programming-execution", aria.label <-- labels.console,
      div(cls := "eva-editor__segments", role := "toolbar", aria.label <-- labels.console,
        // As a language tab: the warning icon beside Run's own, its tooltip and description list the changes.
        button(typ := "button", UiIcon.Run.element,
          child.maybe <-- runWarning.map(_.nonEmpty).distinct.map(Option.when(_)(UiIcon.Warning.element.amend(cls := "programming-execution__warning"))),
          span(child.text <-- labels.run),
          title <-- runWarning.combineWith(labels.run).map((warning, run) => warning.getOrElse(run)),
          aria.describedBy := runWarningId,
          disabled <-- runnable.combineWith(running).map((can, busy) => busy || !can),
          onClick --> (_ => trace.run(AnnotationRequest.OfAnswer))),
        span(idAttr := runWarningId, cls := "sr-only", child.text <-- runWarning.map(_.getOrElse(""))),
        button(typ := "button", UiIcon.Stop.element, span(child.text <-- labels.stop),
          disabled <-- running.map(!_),
          onClick --> (_ => trace.stop())),
        actions),
      p(role := "status", child.text <-- state,
        child.maybe <-- trace.annotation.map(_.flatMap(ProgrammingExecutionPanel.traceOf).flatMap(_.main)).distinct
          .combineWith(labels.startedAt).map((main, text) =>
            main.map(path => span(cls := "programming-execution__main", text.replace("{main}", path.label))))),
      // Read-only log: output as printed, errors and traced calls in their own colours.
      pre(cls := "program-console", role := "log", aria.live := "polite", aria.label <-- labels.console, tabIndex := 0,
        // Each entry keeps its element while the run appends more; the recorded result may still correct it.
        children <-- trace.annotation.map(lines).split(_.index)((_, _, line) =>
          span(cls <-- line.map(entry => lineClass(entry.kind)), child.text <-- line.map(_.text)))))
  }
}

object ProgrammingExecutionPanel {
  /** One line of the console: an entry keyed by its position in the whole log, or a note before or after the entries. */
  private[program] final case class Line(index: Int, kind: ProgramLogKind, text: String)

  private[program] def lineClass(kind: ProgramLogKind): String = kind match {
    case ProgramLogKind.Output => "program-console__output"
    case ProgramLogKind.Error => "program-console__error"
    case ProgramLogKind.Call => "program-console__call"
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
