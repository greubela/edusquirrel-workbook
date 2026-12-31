package it.evadid.homepage.webElements.editor.code.eva.live

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlDropdownMenu, UiIcon}
import it.evadid.homepage.webElements.editor.code.component.UmlStructureSelector
import it.evadid.homepage.webElements.editor.code.eva.program.ProgrammingExecutionPanel
import it.evadid.homepage.webElements.editor.code.eva.{EditorAppearance, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.TurtleStepPanel
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer
import it.evadid.vm.execution.python.StepVariable
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.vm.live.{LiveCall, LiveProgram, LiveState}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.uml.UmlClass
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import org.scalajs.dom

import java.time.Instant
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.{Failure, Success, Try}

/** The live mode, after BlueJ ([design](../../../../../../../../../../../../../docs/lookandfeel/live-mode.md)): the
  * `answer`'s class diagram, below it the object bench with a card per object, their menus creating objects and calling
  * methods, inspectors of objects, and beside them the clicked lines and what the program printed and drew. Every
  * action is a line of the session's script ([[LiveProgram]]); the state shown is that of running it, and a line that
  * raises an error is reported and not kept.
  */
final class LiveBench(answer: Signal[ProgrammingStateTextBased], session: LiveSession, labels: LiveLabels,
    umlLabels: UmlStructureSelector.OriginLabels, messages: Signal[MessageText => String], appearance: EditorAppearance,
    toolbar: => Element) extends HtmlAppElement with EvaToolbarControls {

  override lazy val toolbarControls: Element = toolbar

  private val program: Signal[LiveProgram] = answer.combineWith(session.script.signal).map(LiveProgram(_, _)).distinct

  /** The last program that ran and its run, shown until the next one ran. */
  private val ended = Var(Option.empty[(LiveProgram, Try[ProgramRunRecord])])
  private val record: Signal[Option[ProgramRunRecord]] = ended.signal.map(_.flatMap(_._2.toOption)).distinct
  private val state: Signal[LiveState] = record.map(_.fold(LiveState.empty)(LiveState.of)).distinct

  /** Lines the reader's clicks ask for, and whether one is being tried. */
  private val clicked = new EventBus[String]
  private val trying = Var(false)
  /** The last line that was not kept, with the reason. */
  private val refused = Var(Option.empty[(String, MessageText)])
  private val busy: Signal[Boolean] = program.combineWith(ended.signal, trying.signal)
    .map((current, shown, tried) => tried || !shown.exists(_._1 == current)).distinct

  /** The objects whose attributes are shown, by name, in the order they were opened. */
  private val inspected = Var(Vector.empty[String])

  private val menu = LiveMenu()
  private val dialog = LiveCallDialog(labels, clicked.writer)

  private def ran(program: LiveProgram): EventStream[(LiveProgram, Try[ProgramRunRecord])] =
    EventStream.fromFuture(session.ran(program).transform(result => Success(program -> result)): Future[(LiveProgram, Try[ProgramRunRecord])])

  private def reason(failure: Throwable): MessageText = MessageText.Untranslated(Option(failure.getMessage).getOrElse(failure.toString))

  /** The last line of `reason`, which of a traceback is the error. */
  private def lastLine(reason: MessageText): Element =
    code(child.text <-- messages.map(in => in(reason).linesIterator.filterNot(_.isBlank).toVector.lastOption.getOrElse("")))

  /** Keeps the tried `line` where it completed; otherwise the script stays as it was. */
  private def tried(line: String, program: LiveProgram, result: Try[ProgramRunRecord]): Unit = {
    trying.set(false)
    result match {
      case Success(run) if run.completed =>
        ended.set(Some(program -> result))
        session.script.set(program.script)
      case Success(run) => refused.set(run.failure.map(line -> _))
      case Failure(failure) => refused.set(Some(line -> reason(failure)))
    }
  }

  private val running: Modifier[HtmlElement] = Seq(
    program.flatMapSwitch(ran) --> (result => ended.set(Some(result))),
    clicked.events.withCurrentValueOf(program).map((line, current) => line -> current.adding(line)).flatMapSwitch { (line, next) =>
      refused.set(None)
      trying.set(true)
      ran(next).map((program, result) => (line, program, result))
    } --> (tried(_, _, _)))

  private def inspect(name: String): Unit = inspected.update(open => if open.contains(name) then open else open :+ name)

  private def callEntry(call: LiveCall, now: (LiveProgram, LiveState), name: String = ""): HtmlAppElement =
    menu.entry(Val(call.label))(dialog.open(call, now._1, now._2, name))

  private def classMenu(umlClass: UmlClass, now: (LiveProgram, LiveState)): Seq[HtmlAppElement] = {
    val creation = now._1.creation(umlClass).toSeq.map(call =>
      menu.entry(labels.create.map(caption => s"$caption ${call.label}"))(dialog.open(call, now._1, now._2, now._1.suggestedName(umlClass, now._2))))
    val entries = creation ++ now._1.staticCalls(umlClass).map(callEntry(_, now))
    if entries.isEmpty then Seq(HtmlDropdownMenu.menuLabel(labels.nothingToCall)) else entries
  }

  private def objectMenu(found: LiveState.LiveObject, now: (LiveProgram, LiveState)): Seq[HtmlAppElement] =
    now._1.callsOn(found).flatMap((owner, calls) =>
      Option.when(owner != found.instance.className)(HtmlDropdownMenu.menuLabel(labels.inherited.map(_.filledIn(Seq(owner))))).toSeq ++
        calls.map(callEntry(_, now))) ++
      Seq(HtmlDropdownMenu.menuLabel(Val(found.name)), menu.entry(labels.inspect)(inspect(found.name)), menu.entry(labels.remove)(clicked.emit(now._1.removal(found))))

  /** Why the program shown did not run to its end: then no line after it would run either. */
  private val broken: Signal[Option[MessageText]] = ended.signal.map(_.flatMap {
    case (_, Success(run)) => run.failure
    case (_, Failure(failure)) => Some(reason(failure))
  }).distinct

  /** What the menus act on: the program and state shown, while no line is running and one could run. */
  private val shown: Signal[(LiveProgram, LiveState, Boolean)] = program.combineWith(state, busy.combineWith(broken).map(_ || _.isDefined))

  /** An object as BlueJ shows it: a red rounded card with its underlined name and class. */
  private def card(name: String, found: Signal[LiveState.LiveObject]): Element = {
    val sameAs = found.combineWith(state).map((own, all) =>
      all.objects.find(_.instance.identity == own.instance.identity).map(_.name).filterNot(_ == name))

    def menuFor(events: EventStream[dom.MouseEvent]): EventStream[(dom.MouseEvent, LiveState.LiveObject, LiveProgram, LiveState)] =
      events.withCurrentValueOf(found.combineWith(shown)).collect { case (event, own, program, all, false) => (event, own, program, all) }

    val open = Observer[(dom.MouseEvent, LiveState.LiveObject, LiveProgram, LiveState)]((event, own, program, all) =>
      menu.open(event, objectMenu(own, program -> all)))
    button(typ := "button", cls := "live-object", aria.hasPopup := true,
      span(cls := "live-object__name", child.text <-- found.map(own => s"$name: ${own.instance.className}")),
      child.maybe <-- sameAs.map(_.map(other => span(cls := "live-object__same", s"= $other"))),
      onClick.compose(menuFor) --> open,
      onContextMenu.preventDefault.compose(menuFor) --> open,
      onDblClick --> { _ =>
        menu.close()
        inspect(name)
      })
  }

  /** A field's value: an object of the program as an arrow to the card holding it, else its attributes; a value as Python
    * writes it.
    */
  private def value(variable: StepVariable, all: LiveState): Modifier[HtmlElement] = (variable.instance, all.holderOf(variable)) match {
    case (_, Some(holder)) => button(typ := "button", cls := "live-inspector__reference", s"→ ${holder.name}", onClick --> (_ => inspect(holder.name)))
    case (Some(instance), None) => Seq[Modifier[HtmlElement]](span(cls := "live-inspector__class", s"→ ${instance.className}"),
      Option.when(variable.items.nonEmpty)(attributes(variable.items, all)))
    case (None, None) => code(variable.value)
  }

  private def attributes(variables: Vector[StepVariable], all: LiveState): Element =
    dl(cls := "live-inspector__attributes", variables.flatMap(variable => Seq(dt(variable.name), dd(value(variable, all)))))

  /** The inspector of the object `name`, following it from click to click. */
  private def inspector(name: String): Element =
    div(cls := "live-mode__inspector", child.maybe <-- state.map(all => all.objectNamed(name).map { found =>
      sectionTag(cls := "live-inspector", aria.label := s"$name: ${found.instance.className}",
        div(cls := "live-inspector__header", span(cls := "live-object__name", s"$name: ${found.instance.className}"),
          button(typ := "button", cls := "live-inspector__close", title <-- labels.close, aria.label <-- labels.close, UiIcon.Close.element,
            onClick --> (_ => inspected.update(_.filterNot(_ == name))))),
        if found.attributes.isEmpty then p(child.text <-- labels.noAttributes) else attributes(found.attributes, all))
    }))

  private def section(css: String, heading: Signal[String], content: Modifier[HtmlElement]*): Element =
    sectionTag(cls := s"live-mode__section $css", aria.label <-- heading, h3(cls := "live-mode__heading", child.text <-- heading), content)

  private def action(label: Signal[String], act: => Unit): Element = {
    val nothing = session.script.signal.map(script => script == LiveProgram.emptyScript)
    button(typ := "button", cls := "structure-editor__button", child.text <-- label,
      disabled <-- busy.combineWith(nothing).map(_ || _), onClick --> { _ =>
        refused.set(None)
        act
      })
  }

  /** Clicks on a class, which open its menu. */
  private val classClicks = new EventBus[(UmlClass, dom.MouseEvent)]
  private val diagram = UmlStructureSelector(program.map(_.diagram).distinct, Val(None), Observer.empty, labels = umlLabels,
    menu = Some(classClicks.writer))

  private val output: Signal[FeedbackState[ProgramRunRecord]] = record.map(_.fold(FeedbackState.NotRequested)(run =>
    FeedbackState.Ended(FeedbackOutcome.Completed(run), Instant.EPOCH)))

  private val drawing: Signal[Vector[TurtleCommand[Double]]] = record.map(_.fold(Vector.empty)(_.turtleCommands.toVector)).distinct

  override def getDomElement(): Element =
    div(cls := "structure-editor live-mode", appearance.shell, aria.busy <-- busy, running,
      classClicks.events.withCurrentValueOf(shown).collect { case (umlClass, event, program, all, false) => (umlClass, event, program, all) } -->
        ((umlClass, event, program, all) => menu.open(event, classMenu(umlClass, program -> all))),
      div(cls := "live-mode__world",
        section("live-mode__classes", labels.classes, p(cls := "structure-editor__section-hint", child.text <-- labels.hint), diagram.getDomElement()),
        section("live-mode__bench", labels.objects,
          div(cls := "live-mode__objects",
            children <-- state.map(_.objects).split(_.name)((name, _, found) => card(name, found)),
            child.maybe <-- state.map(_.objects.isEmpty).distinct.map(Option.when(_)(p(cls := "live-mode__empty", child.text <-- labels.noObjects)))),
          child.maybe <-- state.map(_.values).distinct.map(values => Option.when(values.nonEmpty)(
            div(cls := "live-mode__values", aria.label <-- labels.values, role := "group",
              values.map(variable => span(cls := "live-mode__value", s"${variable.name} = ", code(variable.value))))))),
        div(cls := "live-mode__inspectors", children <-- inspected.signal.split(identity)((name, _, _) => inspector(name)))),
      div(cls := "live-mode__program",
        section("live-mode__script", labels.script,
          child <-- session.script.signal.map(_ == LiveProgram.emptyScript).distinct.map(empty =>
            if empty then p(cls := "live-mode__empty", child.text <-- labels.emptyScript)
            else CodeMirrorEditor(CodeMirrorEditor.Content.Shown(session.script.signal.map(_.moduleTexts.mkString.stripTrailing), Val(false)), Python).getDomElement()),
          div(cls := "live-mode__actions",
            action(labels.undo, session.undo()),
            action(labels.restart, session.reset()),
            span(cls := "live-mode__status", role := "status", child.text <-- busy.combineWith(labels.running).map((now, text) => if now then text else ""))),
          child.maybe <-- refused.signal.map(_.map((line, reason) => div(cls := "live-mode__refused", role := "alert",
            span(child.text <-- labels.refused), code(line),
            lastLine(reason))))),
        section("live-mode__output", labels.output,
          child.maybe <-- broken.map(_.map(reason => p(cls := "live-mode__refused", role := "alert", child.text <-- labels.unavailable, " ", lastLine(reason)))),
          ProgrammingExecutionPanel.console(output, labels.output, messages)),
        child.maybe <-- drawing.map(_.nonEmpty).distinct.map(Option.when(_)(section("live-mode__drawing", labels.drawing,
          TurtleJsxGraphRenderer.render(drawing.map(all => TurtleStepPanel.scene(all, all.size)), "Turtle",
            labels.text(TurtleJsxGraphRenderer.ResetViewLabel)))))),
      menu.element, dialog.element)
}
