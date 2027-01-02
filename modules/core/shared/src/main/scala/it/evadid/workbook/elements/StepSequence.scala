package it.evadid.workbook.elements

import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageArg, MessageText}
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.vm.modules.{BeModules, RobotCommand}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.elements.WorkbookContent.DerivedContent

/** What is shown step by step: position 0 is the start, position k what the first k steps lead to. Each position is
  * content, as a slide is, with a caption naming the step that led to it. Equal sequences show the same.
  */
sealed trait StepSequence {
  /** The last position. */
  def last: Int

  def contentAt(position: Int): WorkbookContent

  def captionAt(position: Int): MessageText
}

object StepSequence {
  /** The drawing `commands` make over `template`, a command per step. */
  final case class Drawing(commands: Vector[TurtleCommand[Double]], template: Option[TurtleGraphic]) extends StepSequence {
    def last: Int = commands.size

    def contentAt(position: Int): WorkbookContent = DerivedContent(WorkbookContent(InteractionEditorLabel.TurtleSteps("Title")),
      ContentView.Drawing(DrawingSource.Fixed(TurtleGraphic.TurtleGraphicProgram(commands)), Some(DrawingMark.Step(position, template))))

    def captionAt(position: Int): MessageText =
      if position == 0 then MessageText.Entry(InteractionEditorLabel.TurtleSteps("Start"))
      else MessageText.Entry(InteractionEditorLabel.TurtleSteps("Command"),
        Vector(MessageArg.Number(position), MessageArg.Code(Drawing.call(commands(position - 1)))))
  }

  object Drawing {
    /** What `run` draws over `template`; nothing before there is a run. */
    def of(run: Option[ProgramRunRecord], template: Option[TurtleGraphic]): Drawing =
      Drawing(run.fold(Vector.empty)(_.turtleCommands.toVector), template)

    /** `command` as it is called, e.g. `forward(100)`. */
    def call(command: TurtleCommand[Double]): String = {
      def number(value: Double) = if value.isWhole then value.toLong.toString else value.toString

      val arguments = command.args.map(number) ++ command.stringArgs.map(text => s"\"$text\"")
      s"${command.name.universalInterpretation()}(${arguments.mkString(", ")})"
    }
  }

  /** The list `initial` as the recorded `commands` change it; only changes are steps, unless it `includesReads`. */
  final case class NumberList(initial: Vector[Int], commands: List[ListCommand], includesReads: Boolean) extends StepSequence {
    /** The shown commands, each with the list it leaves. */
    private val steps: Vector[(ListCommand, Vector[Int])] =
      commands.toVector.zip(commands.scanLeft(initial)((list, command) => command.appliedTo(list)).tail)
        .filter((command, _) => includesReads || command.changes.nonEmpty)

    def last: Int = steps.size

    def contentAt(position: Int): WorkbookContent = DerivedContent(WorkbookContent(InteractionEditorLabel.ProgramData("List")),
      if position == 0 then ContentView.NumberBars(initial)
      else {
        val (command, list) = steps(position - 1)
        ContentView.NumberBars(list, Some(command))
      })

    def captionAt(position: Int): MessageText =
      if position == 0 then MessageText.Entry(InteractionEditorLabel.SortSteps("Start"))
      else {
        def entry(label: LanguageMapContentId, values: Int*) = MessageText.Entry(label, values.map(MessageArg.Number(_)).toVector)

        steps(position - 1)._1 match {
          case ListCommand.Get(index, value) => entry(InteractionEditorLabel.SortSteps("Get"), index, value)
          case ListCommand.Set(index, value) => entry(InteractionEditorLabel.SortSteps("Set"), index, value)
          case ListCommand.Swap(first, second) => entry(InteractionEditorLabel.SortSteps("Swap"), first, second)
          case ListCommand.Length(length) => entry(InteractionEditorLabel.SortSteps("Length"), length)
        }
      }

    /** How often the whole run swapped, set and read, whichever of them are steps. */
    def counts: MessageText = MessageText.Entry(InteractionEditorLabel.SortSteps("Stats"), Vector(
      commands.count(_.isInstanceOf[ListCommand.Swap]), commands.count(_.isInstanceOf[ListCommand.Set]),
      commands.count(_.isInstanceOf[ListCommand.Get])).map(MessageArg.Number(_)))
  }

  object NumberList {
    /** What `run` does to `list`, the exchange of two values as one step. */
    def of(run: Option[ProgramRunRecord], list: Seq[Int], includesReads: Boolean): NumberList =
      NumberList(list.toVector, run.fold(Nil)(shown => ListCommand.withSwaps(list, shown.observations.listCommands)), includesReads)
  }

  /** The world `start` as the robot's `commands` change it. */
  final case class World(start: RobotWorld, commands: Vector[RobotCommand]) extends StepSequence {
    private val worlds: Vector[RobotWorld] = start.replay(commands)

    def last: Int = worlds.size - 1

    def contentAt(position: Int): WorkbookContent =
      DerivedContent(WorkbookContent(InteractionEditorLabel.RobotWorld("Steps")), ContentView.World(WorldSource.Fixed(worlds(position))))

    def captionAt(position: Int): MessageText =
      if position == 0 then MessageText.Entry(InteractionEditorLabel.RobotWorld("Start"))
      else MessageText.Untranslated(commands(position - 1).call)
  }

  object World {
    /** What `run` does in the world `start`. */
    def of(run: Option[ProgramRunRecord], start: RobotWorld): World = World(start, run.fold(Vector.empty)(_.commands(BeModules.Robot)))
  }
}
