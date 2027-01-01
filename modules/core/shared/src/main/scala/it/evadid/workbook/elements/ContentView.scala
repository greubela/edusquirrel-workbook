package it.evadid.workbook.elements

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.interactions.clustering.NearestNeighbours
import it.evadid.workbook.interactions.programming.ExerciseDataView
import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.datastructures.language.LanguageMapContentId
import upickle.default.*
import upickle.implicits.key

/** Where the program of a [[ContentView]] comes from. */
enum ProgramSource derives ReadWriter {
  /** A program written into the workbook, whose runs read `inputs`. */
  @key("Fixed") case Fixed(state: ProgrammingState, inputs: ModuleInputs = ModuleInputs.none)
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
    * the grader's comparison policy and entry: a comparison or steps framed by it run the answer from that entry.
    */
  @key("TargetOf") case TargetOf(elementId: ElementId, testId: String)
  /** What `program` draws. */
  @key("DrawnBy") case DrawnBy(program: ProgramSource)

  /** This source, with `answer` in place of the own answer ([[ProgramSource.answeredBy]]). */
  def answeredBy(answer: ProgramSource): DrawingSource = this match {
    case DrawnBy(program) => DrawnBy(program.answeredBy(answer))
    case other => other
  }

  /** Whether this is a turtle graphic known without running anything, so it can be compared, marked or frame steps. */
  def isGraphic: Boolean = this match {
    case Fixed(_) | TargetOf(_, _) => true
    case Localized(_) | DrawnBy(_) => false
  }
}

/** Where the robot world of a [[ContentView]] comes from: the start or target world of the recreate-world grader `testId`
  * of the programming exercise `elementId` of the same workbook.
  */
enum WorldSource derives ReadWriter {
  @key("StartOf") case StartOf(elementId: ElementId, testId: String)
  @key("TargetOf") case TargetOf(elementId: ElementId, testId: String)

  /** The grader this source names, by exercise and test ID. */
  def test: (ElementId, String) = this match {
    case StartOf(elementId, testId) => elementId -> testId
    case TargetOf(elementId, testId) => elementId -> testId
  }
}

/** How [[WorkbookContent.DerivedContent]] shows its sources. A view only reads: it never changes an answer, so it can
  * stand anywhere content does (a content display, an item, an option, an exercise's line or editor). An editor writes an
  * answer and is no view, though it may show views.
  */
enum ContentView derives ReadWriter {
  /** The program in the selected programming language. */
  @key("Program") case Program(source: ProgramSource)
  /** The drawing; `markedLine` highlights one line of a turtle graphic, such as the line a find-line task asks for. */
  @key("Drawing") case Drawing(source: DrawingSource, markedLine: Option[Int] = None)
  /** What `actual` draws against `target`, judged as the target's grader judges (else stroke by stroke). */
  @key("Comparison") case Comparison(actual: ProgramSource, target: DrawingSource)
  /** How `program` draws, one command per step, over `frame` as its template. */
  @key("Steps") case Steps(program: ProgramSource, frame: Option[DrawingSource] = None)
  /** What `program` prints in its own run, an error that ended it included: nothing to run, unlike a [[Console]]. */
  @key("Output") case Output(program: ProgramSource)
  /** The console of `program`'s run, with Run and Stop; its program is an exercise's answer, whose runs it shows. */
  @key("Console") case Console(program: ProgramSource)
  /** The list or sudoku `program` leaves behind after `view`'s call. */
  @key("Data") case Data(program: ProgramSource, view: ExerciseDataView)
  /** How `program` changes the number list of `view`'s call, one list operation per step. */
  @key("DataSteps") case DataSteps(program: ProgramSource, view: ExerciseDataView)
  /** A robot world. */
  @key("World") case World(source: WorldSource)
  /** How `program` changes the world `start`, one robot command per step, ending with the world it leaves judged by the
    * grader whose start world `start` is.
    */
  @key("WorldSteps") case WorldSteps(program: ProgramSource, start: WorldSource)
  /** How k-nearest neighbours assigns the new point of `example` for this `k`. */
  @key("Neighbours") case Neighbours(example: NearestNeighbours, k: Int)

  /** The programs the view shows or runs, directly or through what they draw. */
  def programs: Seq[ProgramSource] = this match {
    case Program(source) => Seq(source)
    case Drawing(source, _) => ContentView.programsOf(source)
    case Comparison(actual, target) => actual +: ContentView.programsOf(target)
    case Steps(program, frame) => program +: frame.toSeq.flatMap(ContentView.programsOf)
    case Output(program) => Seq(program)
    case Console(program) => Seq(program)
    case Data(program, _) => Seq(program)
    case DataSteps(program, _) => Seq(program)
    case World(_) | Neighbours(_, _) => Nil
    case WorldSteps(program, _) => Seq(program)
  }

  /** The programs whose drawing the view shows. */
  def drawnPrograms: Seq[ProgramSource] = this match {
    case Drawing(source, _) => ContentView.programsOf(source)
    case Comparison(actual, target) => actual +: ContentView.programsOf(target)
    case Steps(program, _) => Seq(program)
    case Program(_) | Output(_) | Console(_) | Data(_, _) | DataSteps(_, _) | World(_) | WorldSteps(_, _) | Neighbours(_, _) => Nil
  }

  /** This view of `answer` where it shows the own answer, e.g. of an answer of the history ([[ProgramSource.answeredBy]]). */
  def answeredBy(answer: ProgramSource): ContentView = this match {
    case Program(source) => Program(source.answeredBy(answer))
    case Drawing(source, markedLine) => Drawing(source.answeredBy(answer), markedLine)
    case Comparison(actual, target) => Comparison(actual.answeredBy(answer), target.answeredBy(answer))
    case Steps(program, frame) => Steps(program.answeredBy(answer), frame.map(_.answeredBy(answer)))
    case Output(program) => Output(program.answeredBy(answer))
    case Console(program) => Console(program.answeredBy(answer))
    case Data(program, view) => Data(program.answeredBy(answer), view)
    case DataSteps(program, view) => DataSteps(program.answeredBy(answer), view)
    case World(source) => World(source)
    case WorldSteps(program, start) => WorldSteps(program.answeredBy(answer), start)
    case Neighbours(example, k) => Neighbours(example, k)
  }

  /** The drawings the view shows. */
  def drawings: Seq[DrawingSource] = this match {
    case Drawing(source, _) => Seq(source)
    case Comparison(_, target) => Seq(target)
    case Steps(_, frame) => frame.toSeq
    case Program(_) | Output(_) | Console(_) | Data(_, _) | DataSteps(_, _) | World(_) | WorldSteps(_, _) | Neighbours(_, _) => Nil
  }

  /** The recreate-world graders the view shows, by exercise and test ID. */
  def worldTests: Seq[(ElementId, String)] = this match {
    case World(source) => Seq(source.test)
    case WorldSteps(_, start) => Seq(start.test)
    case _ => Nil
  }

  /** Why the view cannot show its sources as they are given, whatever they refer to: comparisons, marked lines and step
    * frames need a turtle graphic known without running a program, a console runs an exercise's answer, and robot steps
    * start from a start world.
    */
  def problems: Seq[String] = this match {
    case Drawing(source, Some(_)) if !source.isGraphic => Seq("only a turtle graphic can mark a line")
    case Comparison(_, target) if !target.isGraphic => Seq("only a turtle graphic can be compared with")
    case Steps(_, Some(frame)) if !frame.isGraphic => Seq("only a turtle graphic can frame steps")
    case Console(ProgramSource.Fixed(_, _) | ProgramSource.Localized(_)) => Seq("a console runs an exercise's answer")
    case DataSteps(_, ExerciseDataView.Sudoku(_, _)) => Seq("only a number list is shown step by step")
    case WorldSteps(_, WorldSource.TargetOf(_, _)) => Seq("robot steps start from a start world")
    case _ => Nil
  }
}

object ContentView {
  private def programsOf(drawing: DrawingSource): Seq[ProgramSource] = drawing match {
    case DrawingSource.DrawnBy(program) => Seq(program)
    case _ => Nil
  }
}
