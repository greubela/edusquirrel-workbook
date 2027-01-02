package it.evadid.vm.modules

import it.evadid.vm.conversion.dependencies.{LibraryDeclarations, LibraryTexts}
import it.evadid.vm.conversion.printing.NumberText
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic, BeReference}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** The Arduino library ([[BeModules.Arduino]]): every operation in one table ([[operations]]), from which the library
  * class programs call ([[library]]), the spellings ([[it.evadid.vm.conversion.intrinsics.ArduinoIntrinsics]]), the
  * recorded commands ([[ArduinoCommand]]) and what a run's reads answer follow. Python and Java call an operation as a
  * static method of the class `Arduino` (`Arduino.pinMode(13, Arduino.OUTPUT)`), Arduino C by its own spelling
  * (`pinMode(13, OUTPUT)`, `Serial.begin(9600)`); a constant is a method without parameters that each language writes as
  * a field.
  */
object ArduinoFunctionality {
  /** The module's name: the class Python and Java call, and the key of its inputs in a run's request
    * ([[it.evadid.vm.execution.ModuleInputs]]).
    */
  val moduleName = "Arduino"

  enum Kind {
    /** Changes the board and is recorded (`pinMode`, `digitalWrite`, `delay`). */
    case Command
    /** Answers the next value its pin's inputs give and is recorded with it (`analogRead`). */
    case Read
    /** Answers the milliseconds since the start: the delays recorded so far (`millis`). */
    case Clock
    /** A fixed number (`HIGH`). */
    case Constant(value: Int)
  }

  /** One operation: its `name` as Python and Java call it, how Arduino C writes it (`arduino`) and what it does. */
  final case class Operation(name: String, arduino: Seq[String], kind: Kind) {
    def isConstant: Boolean = kind.isInstanceOf[Kind.Constant]
  }

  private def operation(name: String, kind: Kind) = Operation(name, Seq(name), kind)

  private val file: LibraryDeclarations = LibraryDeclarations(LibraryTexts.Python.arduino, Some(moduleName))

  /** The library's functions, then the numbers its file names. */
  val operations: Seq[Operation] = Seq(
    operation("pinMode", Kind.Command),
    operation("digitalWrite", Kind.Command),
    operation("analogWrite", Kind.Command),
    operation("delay", Kind.Command),
    Operation("serialBegin", Seq("Serial", "begin"), Kind.Command),
    operation("digitalRead", Kind.Read),
    operation("analogRead", Kind.Read),
    operation("millis", Kind.Clock)) ++ file.constants.map((name, value) => operation(name, Kind.Constant(value)))

  private val byName: Map[String, Operation] = operations.map(operation => operation.name -> operation).toMap

  def named(name: String): Option[Operation] = byName.get(name)

  /** The operation `definition` calls, if it is one of the library's. */
  def operation(definition: BeFunctionSignature): Option[Operation] =
    Option.when(definition.intrinsic.contains(BeIntrinsic.Arduino))(definition.universalName).flatMap(byName.get)

  /** The input a read of `pin` takes its value from: the pin's Arduino C name (`A0` for 14), else its number. */
  def input(pin: Double): String =
    operations.collectFirst { case Operation(name, _, Kind.Constant(value)) if name.startsWith("A") && value == pin => name }
      .getOrElse(NumberText(pin))

  lazy val library: BeDefineClass = {
    val name = BeEntityName.fromLiteral(moduleName)
    BeDefineClass(name, methods = operations.flatMap { operation =>
      val kind = BeFunctionKind.StaticMethod(BeReference.OfClass(name), BeEntityName.fromLiteral(operation.name))
      if operation.isConstant then Seq(BeFunctionSignature(kind, Nil, Some(BeDefineVariable(BeEntityName.fromLiteral("result"), BeDataType.Int)), Some(BeIntrinsic.Arduino)))
      else file.signatures(operation.name, kind, BeIntrinsic.Arduino)
    }.map(_.withoutBody).toList)
  }

  /** The library's method for `operation`. */
  def method(operation: Operation): BeFunctionSignature = library.methods.map(_.signature).find(_.universalName == operation.name).get
}

/** One recorded call of an Arduino operation that changes the board or reads it: the operation's name, its arguments and,
  * for a read, the value it answered.
  */
final case class ArduinoCommand(operation: String, arguments: Seq[Double], answered: Option[Double] = None)
