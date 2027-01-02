package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, Scala, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.execution.behaviour.{Behaviour, ProgramError, RuntimeValue}
import it.evadid.vm.naming.ErrorKind
import it.evadid.vm.types.BeDataType.{AnyType, Boolean as Truth, Int as Whole, Numeric, String as Text}

/** Conversions between numbers, text and truth values. Python's names are the shared ones. Java and Arduino C write a
  * number's conversion as a cast, which their lowerings read, and a text's as the call noted here.
  */
private[vm] object ConversionIntrinsics extends IntrinsicTheme {
  /** The shared conversion a Java primitive cast means: `(int)` truncates like `int`, `(double)` converts like `float`. */
  def javaCast(javaTypeName: String): Option[String] = javaTypeName match {
    case "int" | "long" | "short" | "byte" => Some("int")
    case "double" | "float" => Some("float")
    case _ => None
  }

  import IntrinsicTheme.*
  import SharedOperation.fixed

  /** The shared conversions, which the binder reads by name in every language ([[SharedOperations.reservedNames]]). */
  val names: Set[String] = Set("int", "float", "str")

  override val operations: Seq[SharedOperation] = Seq(
    fixed(namedFunction(BeIntrinsic.ToText, "str", "value" -> AnyType)(Text))(
      Java -> call("String", "valueOf"), Scala -> syntax.reading(SourceForm.Call(Seq("String", "valueOf"))), Python -> call("str"), ArduinoC -> call("String"), SnapLanguage -> syntax)(
      Behaviour.Computed(operands => RuntimeValue.Text(operands.allShown.mkString))),
    fixed(namedFunction(BeIntrinsic.ToInteger, "int", "value" -> AnyType)(Whole))(
      Java -> call("Integer", "parseInt"), Scala -> syntax.reading(SourceForm.Call(Seq("Integer", "parseInt"))), Python -> call("int"), ArduinoC -> syntax, SnapLanguage -> syntax)(
      // A number loses its decimals; a text with decimals is no whole number.
      Behaviour.Computed(operands => RuntimeValue.Num(operands.values.head match {
        case RuntimeValue.Text(text) if !text.trim.matches("[+-]?\\d+") => ProgramError.raise(ErrorKind.InvalidNumber, s"The text \"$text\" is not a whole number.")
        case value if value.number < 0 => math.ceil(value.number)
        case value => math.floor(value.number)
      }))),
    fixed(namedFunction(BeIntrinsic.ToNumber, "float", "value" -> AnyType)(Numeric))(
      Java -> call("Double", "parseDouble"), Scala -> syntax.reading(SourceForm.Call(Seq("java", "lang", "Double", "parseDouble"))), Python -> call("float"), ArduinoC -> syntax, SnapLanguage -> syntax)(
      Behaviour.Computed(operands => RuntimeValue.Num(operands.number(0)))),
    fixed(namedFunction(BeIntrinsic.ToBoolean, "bool", "value" -> AnyType)(Truth))(
      Java -> syntax, Scala -> syntax, Python -> call("bool"), ArduinoC -> syntax)(Behaviour.Computed(operands => RuntimeValue.truth(operands.values.head.truthy))))

  override val unsupported: Seq[UnsupportedCall] =
    Seq(Seq("isinstance"), Seq("type")).map(UnsupportedCall(Python, _)) ++
      Seq(Seq("Integer", "toString"), Seq("Long", "toString"), Seq("Double", "toString")).map(UnsupportedCall(Java, _))
}
