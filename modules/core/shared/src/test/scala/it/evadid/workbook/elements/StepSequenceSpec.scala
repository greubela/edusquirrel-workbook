package it.evadid.workbook.elements

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.{MessageArg, MessageText}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.robot.{Heading, RobotPosition, RobotWorld}
import it.evadid.vm.execution.turtle.TurtleCommand.*
import it.evadid.vm.modules.RobotCommand
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.LineResult
import munit.FunSuite

class StepSequenceSpec extends FunSuite {
  private val commands = Seq(Forward(100.0), Right(90.0), PenUp, Forward(50.0), PenDown, Forward(20.0))

  test("turtle steps draw earlier strokes, highlight the current one and keep later strokes faint") {
    val start = TurtleScene.step(commands, 0)
    assert(start.lines.forall(_.result == LineResult.Upcoming))
    assertEquals(start.marker, Some(Point(0.0, 0.0)))
    val first = TurtleScene.step(commands, 1)
    assertEquals(first.lines.map(_.result), Seq(LineResult.Current, LineResult.Upcoming, LineResult.Upcoming))
    assertEquals(first.marker, Some(Point(100.0, 0.0)))
    val turn = TurtleScene.step(commands, 2)
    assertEquals(turn.lines.map(_.result), Seq(LineResult.Neutral, LineResult.Upcoming, LineResult.Upcoming), "a turn draws nothing new")
    val jump = TurtleScene.step(commands, 4)
    assertEquals(jump.lines.map(line => (line.result, line.jump)),
      Seq((LineResult.Neutral, false), (LineResult.Current, true), (LineResult.Upcoming, false)))
    val end = TurtleScene.step(commands, commands.size)
    assertEquals(end.lines.count(_.result == LineResult.Upcoming), 0)
    assertEquals(end.lines.last.result, LineResult.Current)
    assertEquals(start.lines.map(line => (line.start, line.end)), end.lines.map(line => (line.start, line.end)), "bounds stay stable")
  }

  test("turtle steps show which way the turtle looks, also after a turn that draws nothing") {
    assertEquals(TurtleScene.step(commands, 0).heading, Some(0.0))
    assertEquals(TurtleScene.step(commands, 1).heading, Some(0.0))
    val turn = TurtleScene.step(commands, 2)
    assertEquals(turn.heading, Some(270.0))
    assertEquals(turn.marker, Some(Point(100.0, 0.0)))
    val cleared = TurtleScene.step(Seq(Forward(30.0), Left(45.0), Clear), 3)
    assertEquals(cleared.marker, Some(Point(30.0, 0.0)), "clear keeps the turtle where it stands")
    assertEquals(cleared.heading, Some(45.0))
  }

  private def views(steps: StepSequence): Seq[ContentView] =
    (0 to steps.last).map(steps.contentAt).collect { case DerivedContent(_, view) => view }

  private def arguments(caption: MessageText): Seq[MessageArg] = caption match {
    case MessageText.Entry(_, args) => args
    case MessageText.Untranslated(text) => Seq(MessageArg.Code(text))
  }

  test("each step of a drawing marks its command, which the caption names with its arguments") {
    val steps = StepSequence.Drawing(Vector(Forward(100.0), Right(22.5)), None)
    assertEquals(views(steps).collect { case ContentView.Drawing(_, Some(DrawingMark.Step(step, None))) => step }, Seq(0, 1, 2))
    assertEquals(views(steps).flatMap(_.problems), Nil)
    assertEquals((0 to 2).map(steps.captionAt).map(arguments), Seq(Nil, Seq(MessageArg.Number(1), MessageArg.Code("forward(100)")),
      Seq(MessageArg.Number(2), MessageArg.Code("right(22.5)"))))
  }

  private val recorded = List(ListCommand.Length(3), ListCommand.Get(0, 3), ListCommand.Get(1, 1), ListCommand.Swap(0, 1),
    ListCommand.Set(2, 9), ListCommand.Get(2, 9))

  test("the steps of a list are its changes, or with reads every operation, each with the list it leaves") {
    val changes = StepSequence.NumberList(Vector(3, 1, 2), recorded, includesReads = false)
    assertEquals(views(changes), Seq(ContentView.NumberBars(Seq(3, 1, 2)), ContentView.NumberBars(Seq(1, 3, 2), Some(ListCommand.Swap(0, 1))),
      ContentView.NumberBars(Seq(1, 3, 9), Some(ListCommand.Set(2, 9)))))
    assertEquals(arguments(changes.counts), Seq(1, 1, 3).map(MessageArg.Number(_)))
    val all = changes.copy(includesReads = true)
    assertEquals(all.last, recorded.size)
    assertEquals(all.counts, changes.counts)
    assertEquals(views(all)(3), ContentView.NumberBars(Seq(3, 1, 2), Some(ListCommand.Get(1, 1))))
    assertEquals(views(all).last, ContentView.NumberBars(Seq(1, 3, 9), Some(ListCommand.Get(2, 9))))
  }

  test("the steps of a robot world are the world after each command") {
    val world = RobotWorld(2, 1, 1, RobotPosition(0, 0, Heading.East), Vector(Vector(0, 0)), Vector(Vector(false, false)), Vector(Vector(false, false)))
    val steps = StepSequence.World(world, Vector(RobotCommand("move"), RobotCommand("turn_left")))
    assertEquals(views(steps).collect { case ContentView.World(WorldSource.Fixed(shown)) => shown.robot },
      Seq(world.robot, RobotPosition(1, 0, Heading.East), RobotPosition(1, 0, Heading.East.left)))
    assertEquals(steps.captionAt(1), MessageText.Untranslated("move()"))
  }
}
