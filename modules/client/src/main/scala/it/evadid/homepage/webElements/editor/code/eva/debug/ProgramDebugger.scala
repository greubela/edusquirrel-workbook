package it.evadid.homepage.webElements.editor.code.eva.debug

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.core.datastructures.state.LoadableSignals
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.Loadable
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, StepPlayer, UiIcon}
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.eva.EvaToolbarControls
import it.evadid.homepage.webElements.editor.code.eva.program.{ProgrammingExecutionLabels, ProgrammingExecutionPanel, RequestedAnnotation}
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.StepNavigator
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer
import it.evadid.vm.execution.python.StepScopes
import it.evadid.vm.execution.{ExecutionOutcome, ProgramFile, ProgramLine, ProgramLog, ProgramRunRecord}
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene

import java.time.Instant

/** Steps through the answer as the workbook ran it line by line, its stepped run ([[ProgramRunRecord.Stepped]], the
  * [[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat]] annotation for the request of
  * `steps` in Pyodide, [[SteppedRuns]]): step k shows the state after k
  * lines ran, the code that ran (its [[it.evadid.vm.analysis.ProgramAnalysis.python]]) with the line that runs next
  * marked, of a program of several files as a tab per file, the tab of the file whose line runs next marked and chosen
  * at each step (a tab or a picked call shows another file until the next step), the program's calls with their variables as a tree table ([[StepScopes]]; picking a call marks its line), what it printed so far and, for a drawing program,
  * its drawing so far, decoded from the traced turtle calls; the last step is the end of the run (its final state, with
  * its variables, at the line it ended on), with the reason a
  * failed run gives. Opening it, and each answer it then shows, requests the annotation, which reuses one recorded for
  * an unchanged answer; it never runs the program itself. Its toolbar line is `toolbar` ([[EvaToolbarControls]]).
  */
final class ProgramDebugger(steps: SteppedRuns, forms: ProgramForms, labels: ProgramDebuggerLabels,
    execution: ProgrammingExecutionLabels, flowchart: Signal[Boolean], toolbar: => Element) extends HtmlAppElement with EvaToolbarControls {

  override lazy val toolbarControls: Element = toolbar

  /** The recorded run with how it ended, none while it is recorded. */
  private val recorded: Signal[Option[(FeedbackOutcome[ProgramRunRecord], ProgramRunRecord.Stepped)]] =
    steps.annotation.annotation.map {
      case FeedbackState.Ended(outcome, _) => outcome.arrived.collect { case value: ProgramRunRecord.Stepped => outcome -> value }
      case _ => None
    }.distinct
  private val run: Signal[ProgramRunRecord.Stepped] = recorded.map(_.fold(ProgramRunRecord.Stepped(steps.request))(_._2))
  /** The last position is the run's end: its final state ([[it.evadid.vm.execution.python.ProgramStep.ended]]), else,
    * for a run stopped before it ended, the position after its last step.
    */
  private val player = StepPlayer.keepingPosition(run.map(value => if value.steps.lastOption.exists(_.ended) then value.steps.size - 1 else value.steps.size).distinct)
  private val position: Signal[(ProgramRunRecord.Stepped, Int)] = run.combineWith(player.position)

  /** The files the recorded run ran, or why they cannot be shown. */
  private val source: Signal[Either[String, Vector[ProgramFile]]] = steps.annotation.program.flatMapSwitch(_.fold(Val(Right(Vector.empty): Either[String, Vector[ProgramFile]]))(program =>
    LoadableSignals.latestOf(Val(program))(forms.analysis(_)).map {
      case Loadable.Ready(analysis) => analysis.python
      case failed: Loadable.Failed => Left(failed.message)
      case Loadable.Pending => Right(Vector.empty)
    })).distinct

  private val files: Signal[Vector[ProgramFile]] = source.map(_.getOrElse(Vector.empty)).distinct

  /** Whether position `step` of `value` is the run's end. */
  private def ends(value: ProgramRunRecord.Stepped, step: Int): Boolean = value.steps.lift(step).forall(_.ended)

  /** What the line that runs next and the end of the run say. */
  private val status: Signal[String] = steps.annotation.annotation.combineWith(player.position).flatMapSwitch {
    case (FeedbackState.Ended(outcome, _), step) => (outcome, outcome.arrived) match {
      case (_, Some(value: ProgramRunRecord.Stepped)) if !ends(value, step) => labels.next.map(_.filledIn(Seq(value.steps(step).at.line.toString)))
      case (FeedbackOutcome.Stopped(_), _) => execution.stopped
      case _ => labels.end
    }
    case _ => labels.recording
  }

  /** The output so far, and at the end what a failed run gives as its reason. */
  private val output: Signal[FeedbackState[ProgramRunRecord]] = recorded.combineWith(player.position).map((found, step) => found.fold(FeedbackState.NotRequested) { (outcome, value) =>
    val end = ends(value, step)
    val shown = ProgramRunRecord.Console(value.request, if end then value.outcome else ExecutionOutcome.Completed,
      ProgramLog(value.logBefore(if end then value.steps.size else step)))
    FeedbackState.Ended(if end then outcome.map(_ => shown) else FeedbackOutcome.Completed(shown), Instant.EPOCH)
  })

  /** The drawing commands of the whole run and how many of them ran so far; none for a run that does not draw. */
  private val drawing: Signal[Option[(Vector[TurtleCommand[Double]], Int)]] = position.map { (value, step) =>
    val all = value.turtleCommandsBefore(value.steps.size)
    Option.when(all.nonEmpty)(all -> value.turtleCommandsBefore(step).size)
  }

  /** What the reader chose in the variables' tree table. */
  private val view = Var(StepScopes.View())

  /** The call whose line the reader marked in the code, by its depth among the step's frames. */
  private val picked = Var(Option.empty[Int])

  private val scopes: Signal[Vector[StepScopes.Row]] = position.combineWith(view.signal).map((value, step, chosen) =>
    StepScopes.rows(value, step, chosen))

  /** Where the picked call is in the step shown. */
  private val called: Signal[Option[ProgramLine]] = position.combineWith(picked.signal).map((value, step, depth) =>
    depth.flatMap(found => value.steps.lift(step).flatMap(_.frames.lift(found))).map(_.at)).distinct

  /** The line that runs next at the position shown; none at the run's end. */
  private val next: Signal[Option[ProgramLine]] = position.map((value, step) => value.steps.lift(step).filterNot(_.ended).map(_.at)).distinct

  /** The file a tab or a picked call shows instead of the one whose line runs next, until the next step. */
  private val chosen = Var(Option.empty[String])

  /** The file shown: the chosen one, else the one of the line that runs next or the run ended at, else the first. */
  private val shownFile: Signal[Option[String]] = files.combineWith(run, player.position, chosen.signal).map { (all, value, step, choice) =>
    val names = all.map(_.name)
    choice.orElse(value.steps.lift(step).orElse(value.steps.lastOption).map(_.at.file)).filter(names.contains).orElse(names.headOption)
  }.distinct

  /** `line` where it is in `file`. */
  private def in(file: String, line: Signal[Option[ProgramLine]]): Signal[Option[Int]] =
    line.map(_.filter(_.file == file).map(_.line)).distinct

  /** The code of `file`, its line that runs next and the picked call's line marked. */
  private def fileCode(file: String): CodeMirrorEditor =
    CodeMirrorEditor(CodeMirrorEditor.Content.Shown(files.map(_.find(_.name == file).fold("")(_.text)).distinct, flowchart), Python,
      dependencies = steps.annotation.program.map(_.fold(Set.empty)(_.availableDependencies)).distinct,
      executedLine = Some(in(file, next)), calledLine = in(file, called))

  /** A file of a program of several files as a tab, marked while its line runs next. */
  private final case class FileTab(name: String) extends HtmlTabElement[Unit] {
    override def tabKey: String = name

    override def caption(context: Unit): Signal[String] = Val(name)

    override def icon: UiIcon = UiIcon.of(Python)

    override def mark: Modifier[HtmlElement] = child.maybe <-- next.map(_.exists(_.file == name)).distinct.map(Option.when(_)(
      span(cls := "program-debugger__running", role := "img", aria.label <-- labels.running, title <-- labels.running)))

    override def content(context: Unit): HtmlAppElement = fileCode(name)
  }

  /** The code: of one file alone, of several a tab per file. */
  private val codeView: Signal[Element] = files.map(_.map(_.name)).distinct.map {
    case several if several.size > 1 => HtmlTabbedElement[Unit, FileTab](Val(several.map(FileTab(_))), (),
      shownFile.map(_.map(FileTab(_))), tab => chosen.set(Some(tab.name)), labels.code).getDomElement()
    case names => fileCode(names.headOption.getOrElse("")).getDomElement()
  }

  /** Where a call is: its line, with its file in a program of several files. */
  private def placed(at: ProgramLine): Signal[String] = files.map(_.size > 1).distinct.flatMapSwitch(several =>
    if several then labels.fileLine.map(_.filledIn(Seq(at.file, at.line.toString)))
    else labels.line.map(_.filledIn(Seq(at.line.toString))))

  /** A cell indented to `level`, the tree's guides drawn by its style. */
  private def cell(level: Int, content: Modifier[HtmlElement]*): HtmlElement =
    td(cls := "program-debugger__cell", styleAttr := s"--program-debugger-level: $level", content)

  private def toggle(open: Boolean, name: String, flip: => Unit): Element =
    button(typ := "button", cls := "program-debugger__toggle", aria.expanded := open, aria.label := name, onClick --> (_ => flip),
      if open then "▾" else "▸")

  private def row(found: StepScopes.Row): Element = found match {
    case StepScopes.Row.Call(depth, level, frame, open, running) =>
      val name: Signal[String] = StepScopes.title(frame).fold(labels.module)(Val(_))
      tr(cls := "program-debugger__call", cls("program-debugger__call--running") := running,
        cls("program-debugger__call--picked") <-- picked.signal.map(_.contains(depth)),
        cell(level, colSpan := 2, div(cls := "program-debugger__call-bar",
          button(typ := "button", cls := "program-debugger__toggle", aria.expanded := open, aria.label <-- name,
            onClick --> (_ => view.update(_.toggleCall(depth))), if open then "▾" else "▸"),
          button(typ := "button", cls := "program-debugger__call-name", title <-- labels.showLine,
            aria.pressed <-- picked.signal.map(_.contains(depth).toString),
            onClick --> { _ =>
              picked.update(found => Option.unless(found.contains(depth))(depth))
              chosen.set(Some(frame.at.file))
            }, child.text <-- name),
          Option.when(!open && frame.variables.nonEmpty)(span(cls := "program-debugger__summary", StepScopes.summary(frame))),
          span(cls := "program-debugger__line", child.text <-- placed(frame.at)))))
    case StepScopes.Row.Calls(level, calls, shown) =>
      val path = StepScopes.path(calls)
      tr(cell(level, colSpan := 2, button(typ := "button", cls := "program-debugger__calls", aria.expanded := shown,
        onClick --> (_ => view.update(_.toggleCalls)), "⋯ ",
        child.text <-- (if shown then labels.hideCalls
        else if calls.size == 1 then labels.hiddenCall.map(_.filledIn(Seq(path)))
        else labels.hiddenCalls.map(_.filledIn(Seq(calls.size.toString, path)))))))
    case StepScopes.Row.Variable(path, level, variable, changed, unfolded) =>
      tr(cls("program-debugger__variable--changed") := changed,
        cell(level, cls := "program-debugger__name",
          if variable.items.nonEmpty then toggle(unfolded, variable.name, view.update(_.toggleVariable(path)))
          else span(cls := "program-debugger__toggle-space"),
          variable.name,
          Option.when(variable.parameter)(span(cls := "program-debugger__parameter", child.text <-- labels.parameter)),
          Option.when(changed)(span(cls := "program-debugger__changed", role := "img", aria.label <-- labels.changed, title <-- labels.changed))),
        td(cls := "program-debugger__value", code(variable.value)))
    case StepScopes.Row.Empty(level) =>
      tr(cell(level, colSpan := 2, cls := "program-debugger__empty", child.text <-- labels.noVariables))
  }

  private def section(heading: Signal[String], content: Modifier[HtmlElement]*): Element =
    sectionTag(cls := "program-debugger__section", h3(cls := "program-debugger__heading", child.text <-- heading), content)

  override def getDomElement(): Element =
    div(cls := "program-debugger",
      // Recorded steps of the answer shown, also after the console's history restores another one.
      steps.annotation.program.distinct --> (_ => steps.annotation.run(AnnotationRequest.Run(steps.request))),
      // A chosen file is shown until the next step.
      player.position.changes --> (_ => chosen.set(None)),
      div(cls := "program-debugger__navigation",
        StepNavigator(player, labels.text).element,
        p(cls := "program-debugger__status", role := "status", aria.live := "polite", child.text <-- status)),
      div(cls := "program-debugger__body",
        sectionTag(cls := "program-debugger__code", aria.label <-- labels.code,
          child.maybe <-- source.map(_.left.toOption).distinct.map(_.map(reason =>
            p(cls := "program-debugger__problem", child.text <-- labels.unavailable.map(prefix => s"$prefix $reason")))),
          child <-- codeView),
        div(cls := "program-debugger__state",
          section(labels.variables,
            table(cls := "program-debugger__scopes", aria.label <-- labels.variables, tbody(children <-- scopes.map(_.map(row))))),
          section(labels.output, ProgrammingExecutionPanel.console(output, labels.output, execution.latest.messages)),
          child.maybe <-- drawing.map(_.isDefined).distinct.map(Option.when(_)(section(labels.drawing,
            TurtleJsxGraphRenderer.render(drawing.map(_.fold(TurtleScene.step(Nil, 0))((all, step) => TurtleScene.step(all, step))),
              "Turtle", labels.text(TurtleJsxGraphRenderer.ResetViewLabel))))))))
}
