package it.evadid.vm.execution.python

import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperations}

import it.evadid.core.util.io.JsonText
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.execution.ProgramLogEvent
import upickle.default.ReadWriter

/** A variable of a [[StepFrame]] and its value as Python's `repr` shows it, shortened to
  * [[ProgramStep.maxValueLength]] characters; `parameter` for a parameter of its call. `items` are the parts a reader
  * can unfold, as variables of their own: a list's or tuple's elements (named `[0]`, `[1]`, …), a dictionary's entries
  * (named by their keys' `repr`) and an object's attributes, at most [[ProgramStep.maxItems]] of each value and
  * [[ProgramStep.maxItemDepth]] levels deep; a value met again inside itself has none.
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

/** What a stepped run records of a value, and how Pyodide's traced calls read as turtle commands. */
object ProgramStep {
  val maxValueLength = 200
  val maxItems = 50
  val maxItemDepth = 3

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
}
