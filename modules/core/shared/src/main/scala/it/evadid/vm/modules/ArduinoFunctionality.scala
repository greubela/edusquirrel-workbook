package it.evadid.vm.modules

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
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

  /** One operation: its `name` as Python and Java call it, its `parameters`, how Arduino C writes it (`arduino`) and what
    * it does.
    */
  final case class Operation(name: String, parameters: Seq[String], arduino: Seq[String], kind: Kind) {
    def isConstant: Boolean = kind.isInstanceOf[Kind.Constant]

    def result: Option[BeDataType] = Option.when(kind != Kind.Command)(BeDataType.Int)
  }

  private def command(name: String, parameters: String*) = Operation(name, parameters, Seq(name), Kind.Command)

  private def constant(name: String, value: Int) = Operation(name, Nil, Seq(name), Kind.Constant(value))

  /** The pins `A0` to `A5` are an Arduino Uno's digital pins 14 to 19. */
  val operations: Seq[Operation] = Seq(
    command("pinMode", "pin", "mode"),
    command("digitalWrite", "pin", "value"),
    command("analogWrite", "pin", "value"),
    command("delay", "milliseconds"),
    Operation("serialBegin", Seq("baud"), Seq("Serial", "begin"), Kind.Command),
    Operation("digitalRead", Seq("pin"), Seq("digitalRead"), Kind.Read),
    Operation("analogRead", Seq("pin"), Seq("analogRead"), Kind.Read),
    Operation("millis", Nil, Seq("millis"), Kind.Clock),
    constant("HIGH", 1), constant("LOW", 0), constant("INPUT", 0), constant("OUTPUT", 1), constant("INPUT_PULLUP", 2),
    constant("LED_BUILTIN", 13)) ++ (0 to 5).map(index => constant(s"A$index", 14 + index))

  private val byName: Map[String, Operation] = operations.map(operation => operation.name -> operation).toMap

  def named(name: String): Option[Operation] = byName.get(name)

  /** The operation `definition` calls, if it is one of the library's. */
  def operation(definition: BeDefineFunction): Option[Operation] =
    Option.when(definition.intrinsic.contains(BeIntrinsic.Arduino))(definition.universalName).flatMap(byName.get)

  /** The input a read of `pin` takes its value from: the pin's Arduino C name (`A0` for 14), else its number. */
  def input(pin: Double): String =
    operations.collectFirst { case Operation(name, _, _, Kind.Constant(value)) if name.startsWith("A") && value == pin => name }
      .getOrElse(if pin == math.rint(pin) then pin.toLong.toString else pin.toString)

  lazy val library: BeDefineClass = {
    val signatures = operations.map(operation => BeDefineClass.MethodSignature(BeEntityName.fromLiteral(operation.name),
      operation.parameters.map(name => BeDefineVariable(BeEntityName.fromLiteral(name), BeDataType.Int)).toList,
      operation.result.map(BeDefineVariable(BeEntityName.fromLiteral("result"), _)))).toList
    val definition = BeDefineClass.withMethods(BeEntityName.fromLiteral(moduleName), Nil, signatures)
    definition.copy(methods = definition.methods.map(method => method.copy(
      functionTypeInfo = method.functionTypeInfo.copy(funcType = BeDefineFunction.StaticMethod), intrinsic = Some(BeIntrinsic.Arduino))))
  }

  /** How Python and Java write a call of `definition`, an operation of the library: `Arduino.HIGH` for a constant,
    * `Arduino.pinMode` for a function (its arguments follow).
    */
  def qualified(definition: BeDefineFunction): Option[String] = operation(definition).map(found => s"$moduleName.${found.name}")

  /** The library's method for `operation`. */
  def method(operation: Operation): BeDefineFunction = library.methods.find(_.universalName == operation.name).get
}

/** One recorded call of an Arduino operation that changes the board or reads it: the operation's name, its arguments and,
  * for a read, the value it answered.
  */
final case class ArduinoCommand(operation: String, arguments: Seq[Double], answered: Option[Double] = None)
