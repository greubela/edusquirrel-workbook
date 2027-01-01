package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue, WorldOperands, WorldStep}
import it.evadid.vm.modules.{ArduinoCommand, ArduinoFunctionality, ModuleCommand}
import it.evadid.vm.modules.ArduinoFunctionality.Kind
import it.evadid.vm.naming.BeEntityName

/** The Arduino library ([[ArduinoFunctionality.operations]]): Python and Java call an operation as a static method of the
  * class `Arduino` (`Arduino.pinMode`), Arduino C by its own spelling (`pinMode`, `Serial.begin`). The binder reads them
  * by name ([[named]]), in any of these spellings; their calls need the library (`KnownDependencies.arduino`, which
  * Arduino C programs always have). A constant (`HIGH`, `Arduino.HIGH`) is read as a call without arguments
  * ([[ReadIntrinsicCalls]]) and written as a field.
  */
private[evadid] object ArduinoIntrinsics extends NamedIntrinsicTheme {

  import IntrinsicTheme.{call, field}

  private val byAlias: Map[String, NamedIntrinsic] = ArduinoFunctionality.operations.flatMap { operation =>
    val named = NamedIntrinsic(BeEntityName.fromLiteral(operation.name), Some(BeIntrinsic.Arduino), Some(ArduinoFunctionality.method(operation)))
    Seq(s"${ArduinoFunctionality.moduleName}.${operation.name}".toLowerCase, operation.arduino.mkString(".").toLowerCase).map(_ -> named)
  }.toMap

  override def named(written: String): Option[NamedIntrinsic] = byAlias.get(written.trim.toLowerCase)

  /** A constant is a field in every language, a function a call. */
  override val operations: Seq[SharedOperation] = ArduinoFunctionality.operations.map { operation =>
    val qualified = Seq(ArduinoFunctionality.moduleName, operation.name)
    SharedOperation.fixed(ArduinoFunctionality.method(operation))(Seq(Python -> qualified, Java -> qualified, ArduinoC -> operation.arduino).map(
      (language, path) => language -> (if operation.isConstant then field(path *) else call(path *))) *)(behaviour(operation))
  }

  /** A command and a read are recorded, a read with the next value its pin's inputs give ([[ModuleInputs.answer]]); `millis`
    * answers the delays so far.
    */
  private def behaviour(operation: ArduinoFunctionality.Operation): Behaviour = {
    def earlier(call: WorldOperands) = call.recorded.collect { case ModuleCommand.Arduino(command) => command }

    def recorded(call: WorldOperands, answered: Option[Double] = None) =
      Some(ModuleCommand.Arduino(ArduinoCommand(operation.name, call.operands.numbers, answered)))

    operation.kind match {
      case Kind.Constant(value) => Behaviour.Computed(_ => RuntimeValue.Num(value.toDouble))
      case Kind.Command => Behaviour.InWorld(call => WorldStep(command = recorded(call)))
      case Kind.Clock => Behaviour.InWorld(call =>
        WorldStep(RuntimeValue.Num(earlier(call).filter(_.operation == "delay").flatMap(_.arguments.headOption).sum)))
      case Kind.Read => Behaviour.InWorld { call =>
        val input = ArduinoFunctionality.input(call.operands.number(0))
        val read = earlier(call).count(command => command.operation == operation.name && command.arguments.headOption.map(ArduinoFunctionality.input).contains(input))
        val value = call.inputs.answer(ArduinoFunctionality.moduleName, input, read)
        WorldStep(RuntimeValue.Num(value), recorded(call, Some(value)))
      }
    }
  }
}
