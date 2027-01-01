package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.modules.ArduinoFunctionality
import it.evadid.vm.naming.BeEntityName

/** The Arduino library ([[ArduinoFunctionality.operations]]): Python and Java call an operation as a static method of the
  * class `Arduino` (`Arduino.pinMode`), Arduino C by its own spelling (`pinMode`, `Serial.begin`). The binder reads them
  * by name ([[named]]), in any of these spellings; their calls need the library (`KnownDependencies.arduino`, which
  * Arduino C programs always have). A constant (`HIGH`, `Arduino.HIGH`) is read as a call without arguments
  * ([[ReadIntrinsicCalls]]) and written as a field.
  */
private[evadid] object ArduinoIntrinsics extends NamedIntrinsicTheme {
  private val byAlias: Map[String, NamedIntrinsic] = ArduinoFunctionality.operations.flatMap { operation =>
    val named = NamedIntrinsic(BeEntityName.fromLiteral(operation.name), Some(BeIntrinsic.Arduino), Some(ArduinoFunctionality.method(operation)))
    Seq(s"${ArduinoFunctionality.moduleName}.${operation.name}".toLowerCase, operation.arduino.mkString(".").toLowerCase).map(_ -> named)
  }.toMap

  override def named(written: String): Option[NamedIntrinsic] = byAlias.get(written.trim.toLowerCase)

  /** The library's constants, read as calls of the path as written. */
  override val fields: Seq[IntrinsicField] = for {
    operation <- ArduinoFunctionality.operations.filter(_.isConstant)
    language <- Seq(Python, Java, ArduinoC)
  } yield IntrinsicField(language, spelling(language, operation), spelling(language, operation))

  /** How `language` writes the library's constant `definition` (`HIGH`, `Arduino.HIGH`), the path of its field. */
  def constant(language: ProgrammingLanguage, definition: BeFunctionSignature): Option[String] =
    ArduinoFunctionality.operation(definition).filter(_.isConstant).map(spelling(language, _).mkString("."))

  private def spelling(language: ProgrammingLanguage, operation: ArduinoFunctionality.Operation) =
    if language == ArduinoC then operation.arduino else Seq(ArduinoFunctionality.moduleName, operation.name)

  /** The functions' calls; constants are [[fields]], written by each writer. */
  override val spellings: Seq[IntrinsicSpelling] = ArduinoFunctionality.operations.filterNot(_.isConstant).flatMap { operation =>
    val meaning = IntrinsicTheme.operation(BeIntrinsic.Arduino, ArduinoFunctionality.moduleName, operation.name)
    Seq(Python, Java, ArduinoC).map(language => IntrinsicSpelling(language, spelling(language, operation), Some(operation.parameters.size), None, meaning))
  }
}
