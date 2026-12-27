package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.arduinocode.ArduinoType.{ArrayOf, Named, PointerTo, Primitive, ReferenceTo, Unsigned}
import it.evadid.vm.conversion.javacode.NumericWidth
import it.evadid.vm.conversion.layer.Phase.Adjusted

/** How wide an Arduino C number may be, as far as the source shows, by the widths of Java's reading ([[NumericWidth]]):
  * what decides whether `/` and `%` keep their meaning in the shared tree and which difference of Python's number
  * model applies ([[ArduinoNumberModel]]). `int` is 32 bits (decision C5), `long` and `unsigned` whole numbers beyond
  * `short` are as wide as Java's `long`.
  */
private[arduinocode] final class ArduinoNumericWidths(structs: Map[String, Map[String, ArduinoType]], functions: Map[String, ArduinoType]) {

  import NumericWidth.*

  /** The width of `value` where `variables` are the declared types of the names in scope. */
  def of(value: ArduinoExpression[Adjusted], variables: Map[String, ArduinoType]): NumericWidth = value match {
    case ArduinoLiteral(_, ArduinoLiteralKind.Integer, raw) => if raw.toIntOption.isDefined then Int32 else Int64
    case ArduinoLiteral(_, ArduinoLiteralKind.Decimal, _) => Floating
    case ArduinoLiteral(_, ArduinoLiteralKind.OtherNumber, raw) => ArduinoNumberLiteral.read(raw) match {
      case Right((ArduinoLiteralKind.Decimal, _)) => Floating
      case Right((_, text)) => if text.toIntOption.isDefined && !raw.exists("lLuU".contains(_)) then Int32 else Int64
      case Left(_) => Unknown
    }
    case ArduinoCast(_, cast, _) => width(cast) match {
      case Int32 => Int32Overflowing
      case other => other
    }
    case ArduinoParenthesized(_, inner) => of(inner, variables)
    case ArduinoUnary(_, operator@(ArduinoUnaryOperator.Plus | ArduinoUnaryOperator.Negate), inner) =>
      val kind = of(inner, variables)
      if kind == Int32 && operator == ArduinoUnaryOperator.Negate && !inner.isInstanceOf[ArduinoLiteral[?]] then Int32Overflowing else kind
    case _: ArduinoName[Adjusted] | _: ArduinoMember[Adjusted] | _: ArduinoSubscript[Adjusted] => typeOf(value, variables).fold(Unknown)(width)
    case ArduinoCall(_, None, name, arguments, _) => functions.get(name).map(width).getOrElse(library(name, arguments, variables))
    case ArduinoBinary(_, left, ArduinoBinaryOperator.Divide, right) if Seq(of(left, variables), of(right, variables)).forall(_ == Int32) => Int32
    case ArduinoBinary(_, left, ArduinoBinaryOperator.Plus | ArduinoBinaryOperator.Minus | ArduinoBinaryOperator.Times | ArduinoBinaryOperator.Divide |
                                ArduinoBinaryOperator.Remainder, right) => promoted(Seq(of(left, variables), of(right, variables)))
    case _ => Unknown
  }

  /** The declared type of a variable, a struct's field or an array's item, where the source shows it. */
  def typeOf(value: ArduinoExpression[Adjusted], variables: Map[String, ArduinoType]): Option[ArduinoType] = (value match {
    case ArduinoName(_, name) => variables.get(name)
    case ArduinoParenthesized(_, inner) => typeOf(inner, variables)
    case ArduinoMember(_, receiver, name, _) => typeOf(receiver, variables).map(referenced).collect { case Named(struct) => struct }
      .flatMap(structs.get).flatMap(_.get(name))
    case ArduinoSubscript(_, receiver, _) => typeOf(receiver, variables).map(referenced).collect { case ArrayOf(element, _) => element }
    case _ => None
  }).map(ArduinoType.unqualified)

  /** A type without `const` and the pointer or reference that reads as the object itself (decision C1b). */
  private def referenced(value: ArduinoType): ArduinoType = ArduinoType.unqualified(value) match {
    case PointerTo(element) => ArduinoType.unqualified(element)
    case ReferenceTo(element) => ArduinoType.unqualified(element)
    case other => other
  }

  private def promoted(kinds: Seq[NumericWidth]): NumericWidth =
    if kinds.contains(Floating) then Floating
    else if kinds.isEmpty || kinds.contains(Unknown) then Unknown
    else if kinds.contains(Int64) then Int64
    else Int32Overflowing

  private def width(value: ArduinoType): NumericWidth = ArduinoType.unqualified(value) match {
    case Primitive.Char | Primitive.Byte | Primitive.Short | Primitive.Int => Int32
    case Unsigned(Primitive.Char | Primitive.Byte | Primitive.Short) => Int32
    case Primitive.Long | _: Unsigned => Int64
    case Primitive.Float | Primitive.Double => Floating
    case _ => Unknown
  }

  /** The width the Arduino library and the math functions return. */
  private def library(name: String, arguments: Seq[ArduinoExpression[Adjusted]], variables: Map[String, ArduinoType]): NumericWidth = name match {
    case "analogRead" | "digitalRead" => Int32
    case "millis" | "micros" => Int64
    case "sqrt" | "pow" | "sin" | "cos" | "tan" | "floor" | "ceil" | "fabs" => Floating
    case "abs" | "min" | "max" => promoted(arguments.map(of(_, variables)))
    case _ => Unknown
  }
}
