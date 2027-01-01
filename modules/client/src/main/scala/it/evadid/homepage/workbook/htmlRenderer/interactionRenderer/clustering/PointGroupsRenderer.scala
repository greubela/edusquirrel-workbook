package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.NumberSpinner
import it.evadid.homepage.webElements.editor.clustering.PointPlot
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.ContentFrame
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{PointGroupsInteractionFormat, State}
import it.evadid.workbook.interactions.clustering.{ClusterAlgorithm, ClusterData, PointGroupsInteraction}
import org.scalajs.dom

/** The points with a number field for how many groups there are and a colour per group: a click on a point, or a stroke
  * over several, gives them the chosen colour, the eraser takes it away ([docs/lookandfeel/point-groups.md]).
  */
case object PointGroupsRenderer extends AnswerView.Factory[PointGroupsInteractionFormat.type, PointGroupsInteraction] {
  override def answerView(fullInfo: FullInfo, e: PointGroupsInteraction, answer: AnswerBinding[State[PointGroupsInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    val count = state.signal.map(_.count).distinct
    // The group whose colour is in hand, none for the eraser; a group dropped since gives way to the last one.
    val wanted = Var(Option(0))
    val chosen = wanted.signal.combineWith(count).map((group, count) => group.map(_.min(count - 1))).distinct

    def text(label: LanguageMapContentId, values: String*): Signal[String] = fullInfo.signals.textSignal(label, values)

    def groupName(group: Int): Signal[String] = text(InteractionEditorLabel.PointGroups("Group"), (group + 1).toString)

    val groupNames = Signal.combineSeq((0 until ClusterAlgorithm.maxK).map(groupName))

    /** Puts a point in the chosen group; a stroke that stays on it changes nothing more. */
    def put(index: Int, group: Option[Int]): Unit = {
      val changed = state.now().put(index, group)
      if changed != state.now() then state.set(changed)
    }

    def color(group: Option[Int], name: Signal[String]): HtmlElement = button(typ := "button", cls := "point-groups__color",
      aria.pressed <-- chosen.map(current => (current == group).toString),
      group.map(index => span(cls := s"cluster-lab__swatch ${PointPlot.colorClass(index)}")), span(child.text <-- name),
      onClick --> (_ => wanted.set(group)))

    /** What makes the point at `index` a button that takes the chosen colour. */
    def point(index: Int): Modifier[SvgElement] = {
      val group = state.signal.map(_.assigned.lift(index).flatten).distinct
      List[Modifier[SvgElement]](svg.svgAttr("tabindex", StringAsIsCodec, None) := "0", svg.role := "button",
        svg.svgAttr("aria-label", StringAsIsCodec, None) <-- text(InteractionEditorLabel.PointGroups("Point"), (index + 1).toString).combineWith(group, groupNames, text(InteractionEditorLabel.PointGroups("NoGroup")))
          .map((name, group, names, without) => s"$name: ${group.flatMap(names.lift).getOrElse(without)}"),
        onClick.compose(_.sample(chosen)) --> (group => put(index, group)),
        onKeyDown.filter(event => event.key == "Enter" || event.key == " ").preventDefault.compose(_.sample(chosen)) --> (group => put(index, group)))
    }

    val figure: SvgElement = PointPlot(state.signal.map(e.drawing), point).amend(
      onPointerMove.filter(event => (event.buttons & 1) == 1).compose(_.withCurrentValueOf(chosen)) --> { (event, group) =>
        val pointer = PointPlot.pointer(event, e.shown)
        ClusterData.nearest(e.points, pointer.at, 16 * pointer.perPixel).foreach(put(_, group))
      })

    AnswerView.Inline(div(cls := "workbook-interaction point-groups", ContentFrame(fullInfo, Val(""), List(
      div(cls := "point-groups__controls",
        label(cls := "point-groups__count", span(child.text <-- text(InteractionEditorLabel.PointGroups("Count"))),
          NumberSpinner.whole(count, 1, ClusterAlgorithm.maxK, number => state.update(_.withCount(number)))),
        div(cls := "point-groups__colors", role := "group", aria.label <-- text(InteractionEditorLabel.PointGroups("Colors")),
          children <-- count.map(number => (0 until number).map(index => color(Some(index), groupName(index))) :+ color(None, text(InteractionEditorLabel.PointGroups("Erase")))))),
      div(cls := "step-panel__frame", figure),
      p(cls := "point-groups__hint", child.text <-- text(InteractionEditorLabel.PointGroups("Hint")))))))
  }
}
