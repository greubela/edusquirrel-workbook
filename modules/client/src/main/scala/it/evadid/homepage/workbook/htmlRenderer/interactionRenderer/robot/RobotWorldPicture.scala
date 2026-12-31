package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot

import com.raquo.laminar.api.L.{svg as s, *}
import it.evadid.vm.execution.robot.{RobotWorld, RobotWorldScene}

/** A robot world as an SVG picture: the shapes of its [[RobotWorldScene]] in order, coloured by part and face. */
object RobotWorldPicture {
  def apply(world: RobotWorld, name: Signal[String]): Element = {
    val scene = RobotWorldScene.of(world)
    div(cls := "robot-world", role := "img", aria.label <-- name, s.svg(s.viewBox := s"0 0 ${scene.width} ${scene.height}",
      scene.shapes.map(shape => s.polygon(s.cls := s"robot-world__${shape.part.persisted} robot-world__${shape.part.persisted}--${shape.face.persisted}",
        s.points := shape.points.map((x, y) => f"$x%.1f,$y%.1f").mkString(" ")))))
  }
}
