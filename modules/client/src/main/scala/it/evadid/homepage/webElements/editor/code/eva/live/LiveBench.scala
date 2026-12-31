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
import it.evadid.vm.live.{LiveCall, LiveProgram, LiveProgress, LiveState}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.uml.UmlClass
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import org.scalajs.dom

import java.time.Instant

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

  private val progress: Signal[LiveProgress] = session.progress
  private val state: Signal[LiveState] = progress.map(_.state).distinct
  private val busy: Signal[Boolean] = progress.map(_.busy).distinct
  private val script: Signal[ProgrammingStateTextBased] = progress.map(_.program.script).distinct
  private val record: Signal[Option[ProgramRunRecord]] = progress.map(_.record).distinct

  private val menu = LiveMenu()
  private val dialog = LiveCallDialog(labels, Observer(session.click))

  /** Why a run stopped, below what `caption` says of it: the line it stopped at and the error, of a traceback its last
    * line.
    */
  private def stopped(caption: Signal[String], found: LiveProgress.Stopped): Element =
    div(cls := "live-mode__refused", role := "alert", span(child.text <-- caption), found.line.map(code(_)),
      code(child.text <-- messages.map(in => in(found.reason).linesIterator.filterNot(_.isBlank).toVector.lastOption.getOrElse(""))))

  private def callEntry(call: LiveCall, now: LiveProgress, name: String = ""): HtmlAppElement =
    menu.entry(Val(call.label))(dialog.open(call, now.state, name))

  private def classMenu(umlClass: UmlClass, now: LiveProgress): Seq[HtmlAppElement] = {
    val creation = now.program.creation(umlClass).toSeq.map(call =>
      menu.entry(labels.create.map(caption => s"$caption ${call.label}"))(dialog.open(call, now.state, now.state.suggestedName(umlClass))))
    val entries = creation ++ now.program.staticCalls(umlClass).map(callEntry(_, now))
    if entries.isEmpty then Seq(HtmlDropdownMenu.menuLabel(labels.nothingToCall)) else entries
  }

  private def objectMenu(found: LiveState.LiveObject, now: LiveProgress): Seq[HtmlAppElement] =
    now.program.callsOn(found).flatMap((owner, calls) =>
      Option.when(owner != found.instance.className)(HtmlDropdownMenu.menuLabel(labels.inherited.map(_.filledIn(Seq(owner))))).toSeq ++
        calls.map(callEntry(_, now))) ++
      Seq(HtmlDropdownMenu.menuLabel(Val(found.name)), menu.entry(labels.inspect)(session.inspect(found.name)), menu.entry(labels.remove)(session.click(now.program.removal(found))))

  /** An object as BlueJ shows it: a red rounded card with its underlined name and class. */
  private def card(name: String, found: Signal[LiveState.LiveObject]): Element = {
    val sameAs = found.combineWith(state).map((own, all) =>
      all.objects.find(_.instance.identity == own.instance.identity).map(_.name).filterNot(_ == name))

    def menuFor(events: EventStream[dom.MouseEvent]): EventStream[(dom.MouseEvent, LiveState.LiveObject, LiveProgress)] =
      events.withCurrentValueOf(found.combineWith(progress)).filter(_._3.ready)

    val open = Observer[(dom.MouseEvent, LiveState.LiveObject, LiveProgress)]((event, own, now) => menu.open(event, objectMenu(own, now)))
    button(typ := "button", cls := "live-object", aria.hasPopup := true,
      span(cls := "live-object__name", child.text <-- found.map(own => s"$name: ${own.instance.className}")),
      child.maybe <-- sameAs.map(_.map(other => span(cls := "live-object__same", s"= $other"))),
      onClick.compose(menuFor) --> open,
      onContextMenu.preventDefault.compose(menuFor) --> open,
      onDblClick --> { _ =>
        menu.close()
        session.inspect(name)
      })
  }

  /** A field's value: an object of the program as an arrow to the card holding it, else its attributes; a value as Python
    * writes it.
    */
  private def value(variable: StepVariable, all: LiveState): Modifier[HtmlElement] = (variable.instance, all.holderOf(variable)) match {
    case (_, Some(holder)) => button(typ := "button", cls := "live-inspector__reference", s"→ ${holder.name}", onClick --> (_ => session.inspect(holder.name)))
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
            onClick --> (_ => session.close(name)))),
        if found.attributes.isEmpty then p(child.text <-- labels.noAttributes) else attributes(found.attributes, all))
    }))

  private def section(css: String, heading: Signal[String], content: Modifier[HtmlElement]*): Element =
    sectionTag(cls := s"live-mode__section $css", aria.label <-- heading, h3(cls := "live-mode__heading", child.text <-- heading), content)

  private def action(label: Signal[String], act: => Unit): Element = {
    val nothing = script.map(_ == LiveProgram.emptyScript)
    button(typ := "button", cls := "structure-editor__button", child.text <-- label,
      disabled <-- busy.combineWith(nothing).map(_ || _), onClick --> (_ => act))
  }

  /** Clicks on a class, which open its menu. */
  private val classClicks = new EventBus[(UmlClass, dom.MouseEvent)]
  private val diagram = UmlStructureSelector(progress.map(_.program).distinct.map(_.diagram).distinct, Val(None), Observer.empty, labels = umlLabels,
    menu = Some(classClicks.writer))

  private val output: Signal[FeedbackState[ProgramRunRecord]] = record.map(_.fold(FeedbackState.NotRequested)(run =>
    FeedbackState.Ended(FeedbackOutcome.Completed(run), Instant.EPOCH)))

  private val drawing: Signal[Vector[TurtleCommand[Double]]] = record.map(_.fold(Vector.empty)(_.turtleCommands.toVector)).distinct

  override def getDomElement(): Element =
    div(cls := "structure-editor live-mode", appearance.shell, aria.busy <-- busy, answer --> (session.show(_)),
      classClicks.events.withCurrentValueOf(progress).filter(_._3.ready) --> ((umlClass, event, now) => menu.open(event, classMenu(umlClass, now))),
      div(cls := "live-mode__world",
        section("live-mode__classes", labels.classes, p(cls := "structure-editor__section-hint", child.text <-- labels.hint), diagram.getDomElement()),
        section("live-mode__bench", labels.objects,
          div(cls := "live-mode__objects",
            children <-- state.map(_.objects).split(_.name)((name, _, found) => card(name, found)),
            child.maybe <-- state.map(_.objects.isEmpty).distinct.map(Option.when(_)(p(cls := "live-mode__empty", child.text <-- labels.noObjects)))),
          child.maybe <-- state.map(_.values).distinct.map(values => Option.when(values.nonEmpty)(
            div(cls := "live-mode__values", aria.label <-- labels.values, role := "group",
              values.map(variable => span(cls := "live-mode__value", s"${variable.name} = ", code(variable.value))))))),
        div(cls := "live-mode__inspectors", children <-- progress.map(_.inspected).distinct.split(identity)((name, _, _) => inspector(name)))),
      div(cls := "live-mode__program",
        section("live-mode__script", labels.script,
          child <-- script.map(_ == LiveProgram.emptyScript).distinct.map(empty =>
            if empty then p(cls := "live-mode__empty", child.text <-- labels.emptyScript)
            else CodeMirrorEditor(CodeMirrorEditor.Content.Shown(script.map(_.moduleTexts.mkString.stripTrailing), Val(false)), Python).getDomElement()),
          div(cls := "live-mode__actions",
            action(labels.undo, session.undo()),
            action(labels.restart, session.restart()),
            span(cls := "live-mode__status", role := "status", child.text <-- busy.combineWith(labels.running).map((now, text) => if now then text else ""))),
          child.maybe <-- progress.map(now => now.refused.map(labels.refused -> _).orElse(now.broken.filter(_.line.nonEmpty).map(labels.outdated -> _)))
            .distinct.map(_.map(stopped(_, _)))),
        section("live-mode__output", labels.output,
          child.maybe <-- progress.map(_.broken.filter(_.line.isEmpty)).distinct.map(_.map(stopped(labels.unavailable, _))),
          ProgrammingExecutionPanel.console(output, labels.output, messages)),
        child.maybe <-- drawing.map(_.nonEmpty).distinct.map(Option.when(_)(section("live-mode__drawing", labels.drawing,
          TurtleJsxGraphRenderer.render(drawing.map(all => TurtleStepPanel.scene(all, all.size)), "Turtle",
            labels.text(TurtleJsxGraphRenderer.ResetViewLabel)))))),
      menu.element, dialog.element)
}
