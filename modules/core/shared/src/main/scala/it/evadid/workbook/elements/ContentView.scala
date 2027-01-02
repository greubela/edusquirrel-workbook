package it.evadid.workbook.elements

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.interactions.clustering.NearestNeighbours
import it.evadid.workbook.interactions.programming.ExerciseDataView
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.datastructures.language.LanguageMapContentId
import upickle.default.*
import upickle.implicits.key

/** Where the program of a [[ContentView]] comes from. */
enum ProgramSource derives ReadWriter {
  /** A program written into the workbook. */
  @key("Fixed") case Fixed(state: ProgrammingState)
  /** Code from the language map, in the current human language. */
  @key("Localized") case Localized(id: LanguageMapContentId)
  /** The answer of the programming exercise in whose line or editor the content stands. */
  @key("OwnAnswer") case OwnAnswer
  /** The answer of another programming exercise of the same workbook. */
  @key("AnswerOf") case AnswerOf(elementId: ElementId)

  /** This source, with `answer` in place of the own answer. */
  def answeredBy(answer: ProgramSource): ProgramSource = this match {
    case OwnAnswer => answer
    case other => other
  }

  /** The programming exercise whose answer this is, by ID; `None` for the own answer and for programs without one. */
  def answeredBy: Option[ElementId] = this match {
    case AnswerOf(elementId) => Some(elementId)
    case _ => None
  }
}

/** Where the drawing of a [[ContentView]] comes from. */
enum DrawingSource derives ReadWriter {
  /** A drawing written into the workbook. */
  @key("Fixed") case Fixed(graphic: TurtleGraphic)
  /** An image or SVG from the language map, in the current human language: it can be shown, not compared. */
  @key("Localized") case Localized(id: LanguageMapContentId)
  /** The target of the recreate-shape grader `testId` of the programming exercise `elementId` of the same workbook, with
    * the grader's comparison policy and entry: steps framed by it run the answer from that entry.
    */
  @key("TargetOf") case TargetOf(elementId: ElementId, testId: String)
  /** What `program` draws. */
  @key("DrawnBy") case DrawnBy(program: ProgramSource)

  /** This source, with `answer` in place of the own answer ([[ProgramSource.answeredBy]]). */
  def answeredBy(answer: ProgramSource): DrawingSource = this match {
    case DrawnBy(program) => DrawnBy(program.answeredBy(answer))
    case other => other
  }

  /** Whether this is a turtle graphic known without running anything, so it can be marked or frame steps. */
  def isGraphic: Boolean = this match {
    case Fixed(_) | TargetOf(_, _) => true
    case Localized(_) | DrawnBy(_) => false
  }
}

/** What stands out in a turtle graphic a [[ContentView.Drawing]] shows. */
enum DrawingMark derives ReadWriter {
  /** One of its lines, such as the line a find-line task asks for. */
  @key("Line") case Line(index: Int)
  /** What the last of the first `step` commands of a program's graphic drew, with the turtle where it then stands, later
    * lines faint and `template` beneath.
    */
  @key("Step") case Step(step: Int, template: Option[TurtleGraphic] = None)
}

/** Where the robot world of a [[ContentView]] comes from: a world written into the workbook, the start or target world of the recreate-world grader `testId`
  * of the programming exercise `elementId` of the same workbook, or the world that exercise's own runs start in
  * ([[it.evadid.workbook.interactions.programming.ProgrammingExercise.startWorld]]).
  */
enum WorldSource derives ReadWriter {
  @key("Fixed") case Fixed(world: RobotWorld)
  @key("StartOf") case StartOf(elementId: ElementId, testId: String)
  @key("TargetOf") case TargetOf(elementId: ElementId, testId: String)
  @key("RunStart") case RunStart(elementId: ElementId)
}

/** Where the steps of [[ContentView.Steps]] come from: what a run of `program` does, one command per step. The run's
  * steps are a [[StepSequence]].
  */
enum StepSource derives ReadWriter {
  /** How it draws, over `frame` as the template. */
  @key("Drawing") case Drawing(program: ProgramSource, frame: Option[DrawingSource] = None)
  /** How it changes the number list of `view`'s call. */
  @key("NumberList") case NumberList(program: ProgramSource, view: ExerciseDataView)
  /** How it changes the robot world `start`. */
  @key("World") case World(program: ProgramSource, start: WorldSource)

  def program: ProgramSource

  /** Whether the steps open at the last one, as a program's drawing is shown: those of an exercise's own run of a robot
    * program. The others open at the start.
    */
  def opensAtEnd: Boolean = this match {
    case World(_, WorldSource.RunStart(_)) => true
    case _ => false
  }

  /** This source, with `answer` in place of the own answer ([[ProgramSource.answeredBy]]). */
  def answeredBy(answer: ProgramSource): StepSource = this match {
    case Drawing(program, frame) => Drawing(program.answeredBy(answer), frame.map(_.answeredBy(answer)))
    case NumberList(program, view) => NumberList(program.answeredBy(answer), view)
    case World(program, start) => World(program.answeredBy(answer), start)
  }
}

/** How [[WorkbookContent.DerivedContent]] shows its sources. A view only reads: it never changes an answer, so it can
  * stand anywhere content does (a content display, an item, an option, an exercise's line or editor). An editor writes an
  * answer and is no view, though it may show views.
  */
enum ContentView derives ReadWriter {
  /** The program in the selected programming language. */
  @key("Program") case Program(source: ProgramSource)
  /** The drawing; `mark` says what stands out in a turtle graphic. */
  @key("Drawing") case Drawing(source: DrawingSource, mark: Option[DrawingMark] = None)
  /** What `actual` leaves against the target of the test `testId` of the programming exercise `elementId` of the same
    * workbook, run and judged as that test runs and judges it: a recreate-shape test's drawing from its entry, a
    * recreate-world test's world from its start
    * ([[it.evadid.workbook.interactions.programming.ProgrammingExercise.targetGrader]]).
    */
  @key("Comparison") case Comparison(actual: ProgramSource, elementId: ElementId, testId: String)
  /** What a program does, step by step; each step is content of its own ([[StepSequence]]). */
  @key("Steps") case Steps(source: StepSource)
  /** The console of `program`'s run, with Run and Stop; its program is an exercise's answer, whose runs it shows. */
  @key("Console") case Console(program: ProgramSource)
  /** The list or sudoku `program` leaves behind after `view`'s call. */
  @key("Data") case Data(program: ProgramSource, view: ExerciseDataView)
  /** A number list as bars, with the positions `operation`, which led to it, read or changed. */
  @key("NumberBars") case NumberBars(list: Seq[Int], operation: Option[ListCommand] = None)
  /** A robot world. */
  @key("World") case World(source: WorldSource)
  /** How k-nearest neighbours assigns the new point of `example` for this `k`. */
  @key("Neighbours") case Neighbours(example: NearestNeighbours, k: Int)

  /** The programs the view shows or runs, directly or through what they draw. */
  def programs: Seq[ProgramSource] = this match {
    case Program(source) => Seq(source)
    case Drawing(source, _) => ContentView.programsOf(source)
    case Comparison(actual, _, _) => Seq(actual)
    case Steps(StepSource.Drawing(program, frame)) => program +: frame.toSeq.flatMap(ContentView.programsOf)
    case Steps(source) => Seq(source.program)
    case Console(program) => Seq(program)
    case Data(program, _) => Seq(program)
    case World(_) | NumberBars(_, _) | Neighbours(_, _) => Nil
  }

  /** The programs whose drawing the view shows; a comparison's, where its test compares drawings, is its test's to say
    * ([[it.evadid.workbook.interactions.programming.ProgrammingExercise.lineShowsDrawing]]).
    */
  def drawnPrograms: Seq[ProgramSource] = this match {
    case Drawing(source, _) => ContentView.programsOf(source)
    case Steps(StepSource.Drawing(program, _)) => Seq(program)
    case Program(_) | Comparison(_, _, _) | Steps(_) | Console(_) | Data(_, _) | NumberBars(_, _) | World(_) | Neighbours(_, _) => Nil
  }

  /** This view of `answer` where it shows the own answer, e.g. of an answer of the history ([[ProgramSource.answeredBy]]). */
  def answeredBy(answer: ProgramSource): ContentView = this match {
    case Program(source) => Program(source.answeredBy(answer))
    case Drawing(source, mark) => Drawing(source.answeredBy(answer), mark)
    case Comparison(actual, elementId, testId) => Comparison(actual.answeredBy(answer), elementId, testId)
    case Steps(source) => Steps(source.answeredBy(answer))
    case Console(program) => Console(program.answeredBy(answer))
    case Data(program, view) => Data(program.answeredBy(answer), view)
    case NumberBars(list, operation) => NumberBars(list, operation)
    case World(source) => World(source)
    case Neighbours(example, k) => Neighbours(example, k)
  }

  /** The drawings the view shows. */
  def drawings: Seq[DrawingSource] = this match {
    case Drawing(source, _) => Seq(source)
    case Steps(StepSource.Drawing(_, frame)) => frame.toSeq
    case Program(_) | Comparison(_, _, _) | Steps(_) | Console(_) | Data(_, _) | NumberBars(_, _) | World(_) | Neighbours(_, _) => Nil
  }

  /** The tests whose targets the view compares with: each its exercise's ID and its test ID. */
  def comparedTargets: Seq[(ElementId, String)] = this match {
    case Comparison(_, elementId, testId) => Seq(elementId -> testId)
    case _ => Nil
  }

  /** The robot worlds the view shows. */
  def worlds: Seq[WorldSource] = this match {
    case World(source) => Seq(source)
    case Steps(StepSource.World(_, start)) => Seq(start)
    case _ => Nil
  }

  /** Why the view cannot show its sources as they are given, whatever they refer to: marks and step frames need a
    * turtle graphic known without running a program, a step of one its commands, a console runs an exercise's answer, and robot steps
    * start from a start world.
    */
  def problems: Seq[String] = this match {
    case Drawing(source, Some(_)) if !source.isGraphic => Seq("only a turtle graphic can have a mark")
    case Drawing(DrawingSource.Fixed(graphic), Some(DrawingMark.Step(_, _))) if !graphic.isInstanceOf[TurtleGraphic.TurtleGraphicProgram] =>
      Seq("only a turtle graphic given as commands has steps")
    case Drawing(DrawingSource.TargetOf(_, _), Some(DrawingMark.Step(_, _))) => Seq("only a turtle graphic given as commands has steps")
    case Steps(StepSource.Drawing(_, Some(frame))) if !frame.isGraphic => Seq("only a turtle graphic can frame steps")
    case Console(ProgramSource.Fixed(_) | ProgramSource.Localized(_)) => Seq("a console runs an exercise's answer")
    case Steps(StepSource.NumberList(_, ExerciseDataView.Sudoku(_, _))) => Seq("only a number list is shown step by step")
    case Steps(StepSource.World(_, WorldSource.TargetOf(_, _))) => Seq("robot steps start from a start world")
    case _ => Nil
  }
}

object ContentView {
  private def programsOf(drawing: DrawingSource): Seq[ProgramSource] = drawing match {
    case DrawingSource.DrawnBy(program) => Seq(program)
    case _ => Nil
  }
}
