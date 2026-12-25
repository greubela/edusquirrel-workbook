package it.evadid.vm.execution.python

import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperations}

import it.evadid.core.util.io.JsonText
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramExecutionRecord}
import upickle.default.ReadWriter

/** A variable of a [[StepFrame]] and its value as Python's `repr` shows it, shortened to
  * [[ProgramSteps.maxValueLength]] characters; `parameter` for a parameter of its call. `items` are the parts a reader
  * can unfold, as variables of their own: a list's or tuple's elements (named `[0]`, `[1]`, …), a dictionary's entries
  * (named by their keys' `repr`) and an object's attributes, at most [[ProgramSteps.maxItems]] of each value and
  * [[ProgramSteps.maxItemDepth]] levels deep; a value met again inside itself has none.
  */
final case class StepVariable(name: String, value: String, parameter: Boolean = false, items: Vector[StepVariable] = Vector.empty)
  derives ReadWriter

/** A call of the program's code that runs at a step: the `function` (none at module level), the `line` it is at and its
  * variables (at module level the program's own, without its functions, classes and modules).
  */
final case class StepFrame(function: Option[String] = None, line: Int, variables: Vector[StepVariable]) derives ReadWriter

/** One line a stepped run executed: where it was about to run, with the calls it ran in, outermost first, and their
  * variables before it ran; `log` holds what running it logged ([[ProgramLogEvent]]s: output, errors, traced calls).
  * The last step of a run that ended, also by an error, is its final state instead, `ended`: at the line of the step
  * before it, with the calls the error left or the module's variables.
  */
final case class ProgramStep(line: Int, frames: Vector[StepFrame], log: Vector[ProgramLogEvent] = Vector.empty,
    ended: Boolean = false) derives ReadWriter

/** A program run line by line as an annotation: its first steps (by default [[ProgramSteps.defaultMaxSteps]]), after `start`, what was logged
  * before the first line ran (e.g. which of several main methods ran). `entry` and `outcome` are where it started and
  * how it ended, as for a [[ProgramTrace]]. Everything a run logged belongs to exactly one place, so the state before a
  * step derives from the steps before it ([[logBefore]], [[turtleCommandsBefore]]).
  */
final case class ProgramSteps(start: Vector[ProgramLogEvent], steps: Vector[ProgramStep], entry: ProgramEntry,
    outcome: ExecutionOutcome = ExecutionOutcome.Cancelled) extends ProgramExecutionRecord derives ReadWriter {
  def log: Vector[ProgramLogEvent] = logBefore(steps.size)

  /** What the run logged before step `index` ran. */
  def logBefore(index: Int): Vector[ProgramLogEvent] = start ++ steps.take(index).flatMap(_.log)

  /** The turtle commands issued before step `index` ran, decoded from the calls the run traced, e.g.
    * `forward(100)` ([[ProgramSteps.turtleCommand]]).
    */
  def turtleCommandsBefore(index: Int): Vector[TurtleCommand[Double]] = {
    val prefix = ProgramLogEvent.callMessage(PythonConsoleProgram.turtleReceiver, "")
    logBefore(index).collect { case ProgramLogEvent(_, ProgramLogKind.Call, message) if message.startsWith(prefix) => message.drop(prefix.length) }
      .flatMap(ProgramSteps.turtleCommand)
  }

  /** These steps followed by `part`, a later part of the same run: what the part logged before its first step belongs to
    * this run's last step. The part says where the run started and how it ended so far.
    */
  def followedBy(part: ProgramSteps): ProgramSteps = {
    val joined = steps.lastOption.fold(copy(start = start ++ part.start))(last =>
      copy(steps = steps.init :+ last.copy(log = last.log ++ part.start)))
    joined.copy(steps = joined.steps ++ part.steps, entry = part.entry, outcome = part.outcome)
  }
}

object ProgramSteps {
  /** A stepped run stops after this many steps unless its exercise says otherwise ([[PythonConsoleProgram.wrap]],
    * [[it.evadid.workbook.interactions.programming.ProgrammingEditorConfig.debugSteps]]).
    */
  val defaultMaxSteps = 1000
  val maxValueLength = 200
  val maxItems = 50
  val maxItemDepth = 3
  val empty: ProgramSteps = ProgramSteps(Vector.empty, Vector.empty, ProgramEntry.start)

  private val tracedCall = """(?s)(\w+)\((.*)\)""".r
  private val keyword = """(?s)\w+=.*""".r

  /** The command of a traced turtle call such as `forward(100)` or `write('Hi')`, whose arguments are Python `repr`s,
    * decoded as the interpreter decodes such a call in a program: its turtle command by Python name, then its numbers
    * and its texts. Keyword arguments are left out, as the interpreter leaves them out.
    */
  def turtleCommand(call: String): Option[TurtleCommand[Double]] = call match {
    case tracedCall(python, arguments) =>
      val values = reprs(arguments).filterNot(keyword.matches)
      val texts = values.collect { case text if text.startsWith("'") || text.startsWith("\"") => unquoted(text) }
      val name = TurtleOperations.named(python).fold(python)(_.python)
      Some(TurtleCommand.fromCall(BeEntityName.fromCodeString(name), values.flatMap(_.toDoubleOption), texts))
    case _ => None
  }

  /** The comma-separated `repr`s of `arguments`, split outside quotes and brackets. */
  private def reprs(arguments: String): Vector[String] = {
    val (parts, last, _, _, _) = arguments.foldLeft((Vector.empty[String], "", Option.empty[Char], false, 0)) {
      case ((parts, current, Some(quote), escaped, depth), char) =>
        (parts, current + char, Option.when(escaped || char != quote)(quote), !escaped && char == '\\', depth)
      case ((parts, current, None, _, depth), char) => char match {
        case '\'' | '"' => (parts, current + char, Some(char), false, depth)
        case '(' | '[' | '{' => (parts, current + char, None, false, depth + 1)
        case ')' | ']' | '}' => (parts, current + char, None, false, depth - 1)
        case ',' if depth == 0 => (parts :+ current.trim, "", None, false, depth)
        case _ => (parts, current + char, None, false, depth)
      }
    }
    (parts :+ last.trim).filter(_.nonEmpty)
  }

  /** The text a Python string `repr` shows. */
  private def unquoted(repr: String): String =
    """\\(.)""".r.replaceAllIn(repr.drop(1).dropRight(1), found => java.util.regex.Matcher.quoteReplacement(found.group(1) match {
      case "n" => "\n"
      case "t" => "\t"
      case other => other
    }))

  /** The steps of a stepped run's log, which started at `entry` and ended with `outcome`: each [[ProgramLogKind.Step]]
    * entry starts a step, which the entries after it belong to.
    */
  def of(log: Seq[ProgramLogEvent], entry: ProgramEntry = ProgramEntry.start,
      outcome: ExecutionOutcome = ExecutionOutcome.Completed): ProgramSteps = {
    val (start, steps) = log.foldLeft((Vector.empty[ProgramLogEvent], Vector.empty[ProgramStep])) {
      case ((start, steps), ProgramLogEvent(_, ProgramLogKind.Step, message)) => (start, steps :+ JsonText.read[ProgramStep](message))
      case ((start, steps), entry) => steps.lastOption.fold((start :+ entry, steps))(last => (start, steps.init :+ last.copy(log = last.log :+ entry)))
    }
    ProgramSteps(start, steps, entry, outcome)
  }
}
