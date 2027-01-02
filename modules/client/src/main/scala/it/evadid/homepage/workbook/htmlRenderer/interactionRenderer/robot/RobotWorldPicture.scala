package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot

import com.raquo.laminar.api.L.{svg as s, *}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.execution.robot.{RobotWorld, RobotWorldScene, SceneMatch}
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** A robot world as an SVG picture: the shapes of its [[RobotWorldScene]] in order, coloured by part and face and, in a
  * compared scene, by how they stand against the target.
  */
object RobotWorldPicture {
  def apply(world: RobotWorld, name: Signal[String]): Element = scene(RobotWorldScene.of(world), name)

  def scene(scene: RobotWorldScene, name: Signal[String]): Element =
    div(cls := "robot-world", role := "img", aria.label <-- name, s.svg(s.viewBox := s"0 0 ${scene.width} ${scene.height}",
      scene.shapes.map(shape => s.polygon(
        s.cls := (Seq(s"robot-world__${shape.part.persisted}", s"robot-world__${shape.part.persisted}--${shape.face.persisted}") ++
          shape.matching.map(matching => s"robot-world--${matching.persisted}")).mkString(" "),
        s.points := shape.points.map((x, y) => f"$x%.1f,$y%.1f").mkString(" ")))))

  private def label(matching: SceneMatch): LanguageMapContentId = matching match {
    case SceneMatch.Correct => InteractionEditorLabel.RobotWorld("LegendCorrect")
    case SceneMatch.Missing => InteractionEditorLabel.RobotWorld("LegendMissing")
    case SceneMatch.Unexpected => InteractionEditorLabel.RobotWorld("LegendUnexpected")
  }

  /** What the colours of a compared scene mean, each beside a swatch drawn as the picture draws it: those `matches` shows. */
  def legend(matches: Signal[Seq[SceneMatch]], text: LanguageMapContentId => Signal[String]): Element =
    div(cls := "robot-world-legend", children <-- matches.distinct.map(_.map(matching =>
      span(cls := "robot-world-legend__item",
        s.svg(s.cls := "robot-world-legend__swatch", s.viewBox := "0 0 24 12", aria.hidden := true,
          s.polygon(s.cls := s"robot-world__${if matching == SceneMatch.Correct then "floor" else "brick--top"} robot-world--${matching.persisted}",
            s.points := "2,6 12,1 22,6 12,11")),
        span(child.text <-- text(label(matching)))))))
}
