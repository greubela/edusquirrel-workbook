package it.evadid.vm.execution.unittest

import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.execution.{FunctionReference, ModuleInputs, ProgramEntry, ProgramValue}
import it.evadid.vm.modules.ArduinoFunctionality

import scala.util.Try
import upickle.default.ReadWriter

/** Where a unit test entered the program when its assertion failed (or its drawing passed): `run_program()` as the
  * program's start, `run_function(name, arguments)` as a call of the function the test named (by its Python name in
  * the module the test runs against) with at most eight values; the values the Arduino library's reads answered in it
  * (`pins=`, [[ModuleInputs]]); with a published comparison, how its commands compare with the expected ones.
  */
case class ProgrammingTestInvocation(entry: ProgramEntry, commandComparison: Option[ProgrammingTestCommandComparison] = None,
    inputs: ModuleInputs = ModuleInputs.none) derives ReadWriter {
  require(entry match {
    case ProgramEntry.Startup(_) => true
    case ProgramEntry.Call(_, arguments) => arguments != null && arguments.size <= 8 && arguments.forall(ProgrammingTestInvocation.validValue)
    case null => false
  }, "Invalid invocation.")
  require(commandComparison != null && commandComparison.forall(_ != null), "Invalid command comparison.")
}

object ProgrammingTestInvocation {
  /** A value a test passes that the harness reports: a boolean, an integer or a finite double. */
  private def validValue(value: ProgramValue): Boolean = ProgramValue.valid(value) && (value match {
    case _: ProgramValue.NumberList => false
    case _ => true
  })

  /** A reported value, `{"kind": "bool" | "int" | "double", "value": …}`; a double comes as the hexadecimal bits of its
    * IEEE 754 form, so it arrives exactly.
    */
  private def value(report: ujson.Value): Option[ProgramValue] = for {
    fields <- Option(report).flatMap(_.objOpt).filter(fields => fields != null && fields.keySet.toSet == Set("kind", "value"))
    parsed <- (fields("kind"), fields("value")) match {
      case (ujson.Str("bool"), ujson.Bool(value)) => Some(ProgramValue.Bool(value))
      case (ujson.Str("int"), ujson.Str(text)) if text.length <= 79 && text.matches("0|-?[1-9][0-9]*") =>
        Some(ProgramValue.Integer(BigInt(text)))
      case (ujson.Str("double"), ujson.Str(bits)) if bits.matches("[0-9a-f]{16}") =>
        Some(ProgramValue.Number(java.lang.Double.longBitsToDouble(java.lang.Long.parseUnsignedLong(bits, 16))))
      case _ => None
    }
    valid <- Option.when(validValue(parsed))(parsed)
  } yield valid

  /** The values of `{"A0": [300.0], ...}`, the pins a test gave the Arduino library: none where malformed. */
  private def pins(report: ujson.Value): Option[ModuleInputs] = for {
    fields <- Option(report).flatMap(_.objOpt).filter(fields => fields != null && fields.size <= 32)
    inputs <- fields.foldLeft(Option(ModuleInputs.none)) { case (previous, (pin, values)) =>
      for {
        accumulated <- previous
        numbers <- Option(values).flatMap(_.arrOpt).filter(numbers => numbers != null && numbers.size <= 256 && pin.nonEmpty && pin.length <= 16)
        parsed <- numbers.foldLeft(Option(Vector.empty[Double]))((done, number) =>
          for {found <- done; value <- number.numOpt.filter(_.isFinite)} yield found :+ value)
      } yield accumulated.withValues(ArduinoFunctionality.moduleName, pin, parsed)
    }
  } yield inputs

  /** The input's lines a test gave, `["Montag", ...]`: none where malformed or beyond the harness's bounds (at most 256
    * lines of at most 1024 characters, which its `use_lines` checks too, as it runs the test's untrusted values).
    */
  private def lines(report: ujson.Value): Option[Vector[String]] =
    Option(report).flatMap(_.arrOpt).filter(lines => lines != null && lines.size <= 256)
      .flatMap(lines => lines.foldLeft(Option(Vector.empty[String]))((done, line) =>
        for {found <- done; text <- line.strOpt.filter(_.length <= 1024)} yield found :+ text))

  /** The invocation the harness reported, `{"target": name | null, "arguments": [...]}`, with `"main": name` for a run
    * from a main method the test chose (resolved by `mains`), `"pins": {...}` for the pins and `"lines": [...]` for the
    * input it gave: none for a malformed report.
    */
  private[evadid] def fromReport(report: ujson.Value, includeCommandComparison: Boolean = false,
      mains: String => Option[StructurePath] = _ => None): Option[ProgrammingTestInvocation] = Try {
    for {
      fields <- Option(report).flatMap(_.objOpt).filter(fields => fields != null &&
        fields.keySet.toSet -- Set("commandComparison", "main", "pins", "lines") == Set("target", "arguments"))
      target <- fields("target") match {
        case ujson.Null => Some(None)
        case ujson.Str(name) if Try(FunctionReference(name)).isSuccess => Some(Some(FunctionReference(name)))
        case _ => None
      }
      values <- Option(fields("arguments")).flatMap(_.arrOpt).filter(values => values != null && values.size <= 8)
      arguments <- values.foldLeft(Option(Vector.empty[ProgramValue])) { (previous, next) =>
        for {accumulated <- previous; parsed <- value(next)} yield accumulated :+ parsed
      }
      entry <- target match {
        case None => fields.get("main") match {
          case None => Option.when(arguments.isEmpty)(ProgramEntry.start)
          case Some(ujson.Str(name)) => mains(name).filter(_ => arguments.isEmpty).map(path => ProgramEntry.Startup(Some(path)))
          case Some(_) => None
        }
        case Some(function) => Some(ProgramEntry.Call(function, arguments))
      }
      comparison = Option.when(includeCommandComparison)(fields.get("commandComparison")
        .flatMap(ProgrammingTestCommandComparison.fromReport)).flatten
      pinned <- fields.get("pins").fold(Option(ModuleInputs.none))(pins)
      inputs <- fields.get("lines").fold(Option(pinned))(lines(_).map(read => pinned.copy(lines = read)))
      invocation <- Try(ProgrammingTestInvocation(entry, comparison, inputs)).toOption
      bounded <- Option.when(report.render().length <= 4096)(invocation)
    } yield bounded
  }.toOption.flatten
}
