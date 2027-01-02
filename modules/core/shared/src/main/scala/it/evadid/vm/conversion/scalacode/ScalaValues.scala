package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Scala}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeFunctionKind, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeSuperInstance, BeUseValue}
import it.evadid.vm.conversion.cfamily.{FlooredRemainder, WholeDivision}
import it.evadid.vm.conversion.intrinsics.{OperatorIntrinsics, SharedOperations, SourceForm, TextIntrinsics}
import it.evadid.vm.conversion.neutral.NeutralCollectionOperation
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.writing.FormWriter
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.modules.{ErrorFunctionality, RobotFunctionality, SystemFunctionality}
import it.evadid.vm.naming.{BeEntityName, NamingStyle, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}

/** How Scala spells the program's names: entities in the human language, types and classes. */
private[scalacode] final class ScalaNames(humanLanguage: HumanLanguage) {
  /** A name in Scala's style, before Scala keeps it apart ([[entity]]). */
  def styled(name: BeEntityName): String = name.getNameIn(humanLanguage, NamingStyle.CamelCase)

  def entity(name: BeEntityName): String = SourceNames.identifier(styled(name), Scala)

  def variable(variable: BeDefineVariable): String = entity(variable.name)

  def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(Scala)

  /** A variable as a declaration or parameter names it with its type: `count: Int`; one that only holds `null` has its type. */
  def typed(variable: BeDefineVariable): String =
    s"${this.variable(variable)}: ${if variable.variableType == BeDataType.Unit then "Null" else typeName(variable.variableType)}"

  def className(name: BeEntityName): String = typeName(BeDataType.ClassType(name))
}

/** Scala values: literals, variables, members, calls of functions and intrinsics, operators, text and collection
  * operations, with the conversions Scala's types need. A whole number widens to a decimal by itself; the other way is
  * `.toInt`. A static member is named through its class's companion object. A statement that appears as a value is written
  * by `statement`.
  */
private[scalacode] final class ScalaValues(names: ScalaNames, humanLanguage: HumanLanguage, statement: BeExpression => String) {

  private val list = "ArrayBuffer"
  private val set = "mutable.LinkedHashSet"
  private val dict = "mutable.LinkedHashMap"

  /** An operand: operator calls in parentheses. */
  def operand(expression: BeExpression): String = if isOperator(expression) then s"(${value(expression)})" else value(expression)

  private def isOperator(expression: BeExpression): Boolean = expression match {
    case call: BeFunctionCall => call.isOperator || wholeQuotient(call).nonEmpty || SharedOperations.of(call).flatMap(_.written(Scala)).exists {
      // `a | b` of two sets.
      case _: SourceForm.Operator => true
      case _ => false
    }
    case _ => false
  }

  /** Argument `index` of the binary operator `outer`: an operand, without parentheses where precedence makes them
    * redundant ([[OperatorIntrinsics.bare]]).
    */
  private def operandOf(outer: String, index: Int, expression: BeExpression): String = expression match {
    case call: BeFunctionCall if wholeQuotient(call).nonEmpty && OperatorIntrinsics.bare(outer, index, "/") => value(expression)
    case _ => if OperatorIntrinsics.bare(outer, index, expression) then value(expression) else operand(expression)
  }

  /** The operands of a whole-number division, which Scala's `/` is: the quotient of two whole numbers made whole again. */
  private def wholeQuotient(call: BeFunctionCall): Option[(BeExpression, BeExpression)] = (call.signature.intrinsic, call.arguments) match {
    case (Some(BeIntrinsic.ToInteger), Seq(quotient: BeFunctionCall)) if quotient.operatorSymbol.contains("/") && quotient.arguments.size == 2 &&
      quotient.arguments.forall(isWhole) => Some(quotient.arguments.head -> quotient.arguments(1))
    case _ => None
  }

  private def isWhole(expression: BeExpression): Boolean = expression.staticInformationExpression.staticType == BeDataType.Int

  def isText(expression: BeExpression): Boolean = expression.staticInformationExpression.staticType == BeDataType.String

  def value(expression: BeExpression): String = expression match {
    case source: BeExpressionUnparsable => source.sourceFor(Scala)
    case source: BeExpressionUnsupported => source.sourceFor(Scala)
    case BeSingleLineComment(text) => s"// ${text.getInLanguage(humanLanguage)}"
    case BeCurrentInstance(_) => "this"
    case BeSuperInstance(_) => "super"
    case BeClassReference(owner) => names.className(owner.name)
    case BeMemberAccess(receiver, member) => s"${operand(receiver)}.${names.entity(member.name)}"
    case BeAssignMember(receiver, member, assigned) =>
      s"${operand(receiver)}.${names.entity(member.name)} = ${as(assigned, member.attributeType)}"
    case BeUseValue(BeDataValueUnit(), _) => "null"
    case BeUseValue(BeUseValueReference(variable), _) => names.variable(variable)
    case BeUseValue(BeDataValueLiteral(raw@("True" | "False")), _) => raw.toLowerCase
    case BeUseValue(BeDataValueLiteral(raw), _) if StringLiteral.isQuoted(raw) => StringLiteral.quote(StringLiteral.content(raw))
    case BeUseValue(BeDataValueLiteral(raw), _) => raw
    case call: BeFunctionCall => this.call(call)
    case BeStartProgram(_) | _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeDefineFunction |
         _: BeDefineClass | _: BeDefineVariable | _: BeAssignVariable | _: BeReturn | _: BeThrow | _: BeTry | _: BeDependency => statement(expression)
    case other => throw UnsupportedOperationException(s"${other.getClass.getSimpleName} has no Scala form.")
  }

  /** `expression` as a value of type `wanted`: a decimal as a whole number with `.toInt`, a new empty collection with the items
    * wanted, all others as they are.
    */
  def as(expression: BeExpression, wanted: BeDataType): String = expression match {
    case call: BeFunctionCall if call.arguments.isEmpty && call.signature.intrinsic.exists(emptyCollections) && isCollection(wanted) => s"${names.typeName(wanted)}()"
    case _ if wanted == BeDataType.Int && expression.staticInformationExpression.staticType == BeDataType.Numeric => s"${operand(expression)}.toInt"
    case _ => value(expression)
  }

  private val emptyCollections = Set[BeIntrinsic](BeIntrinsic.ListOf, BeIntrinsic.SetOf, BeIntrinsic.DictOf)

  private def isCollection(dataType: BeDataType): Boolean = dataType match {
    case _: BeDataType.ListType | _: BeDataType.SetType | _: BeDataType.DictType => true
    case _ => false
  }

  private val forms: FormWriter = new FormWriter({
    case (E.Member(receiver, name), inner) => FormWriter.Written(s"${inner(receiver).operand}.$name")
    case (E.CollectionOperation(NeutralCollectionOperation.ToList, source, _), inner) => FormWriter.Written(s"$list.from(${inner(source).value})")
  }, brackets = ("(", ")"))

  private def call(call: BeFunctionCall): String = call.signature.intrinsic match {
    case Some(intrinsic) => operation(intrinsic, call)
    case None if call.isOperator => operator(call)
    case None => s"${callName(call)}(${call.signature.inputs.map(input => as(call.parameterValueMap(input), input.variableType)).mkString(", ")})"
  }

  /** A call of a shared built-in or library function: the form its operation has in Scala ([[SharedOperations]]), but for
    * conversions, constructions, and what depends on the values.
    */
  private def operation(intrinsic: BeIntrinsic, call: BeFunctionCall): String = {
    def arguments = call.signature.inputs.zip(TextIntrinsics.writtenArguments(call)).map((input, argument) => written(argument, as(argument, input.variableType)))

    def form = SharedOperations.of(call).flatMap(_.written(Scala)).flatMap(forms(_, call.receiver.map(receiver => written(receiver, value(receiver))).toSeq ++ arguments))
      .getOrElse(noForm(call.signature.universalName))

    (intrinsic, call.arguments) match {
      case (output, values) if SystemFunctionality.intrinsics(output) =>
        val printer = SharedOperations.of(call).flatMap(_.written(Scala)).flatMap(_.path).fold(noForm(call.signature.universalName))(_.mkString("."))
        values match {
          // `print()` would show Scala's empty value.
          case Seq() => if SystemFunctionality.inline(output) then s"$printer(\"\")" else s"$printer()"
          case Seq(only) => s"$printer(${shownByMessage(only).getOrElse(value(only))})"
          case several =>
            // Scala adds to a text what stands after it, so the first value is made one.
            val terms = several.zipWithIndex.map((argument, index) => shownByMessage(argument).getOrElse(
              if index == 0 then startingText(argument) else operandOf("+", 1, argument)))
            s"$printer(${terms.mkString(" + \" \" + ")})"
        }
      case (BeIntrinsic.ToText, Seq(argument)) => shownByMessage(argument).getOrElse(s"${operand(argument)}.toString")
      case (BeIntrinsic.ToInteger, _) if wholeQuotient(call).nonEmpty =>
        wholeQuotient(call).map((dividend, divisor) => s"${operandOf("/", 0, dividend)} / ${operandOf("/", 1, divisor)}").mkString
      case (BeIntrinsic.ToInteger, Seq(argument)) => s"${operand(argument)}.toInt"
      case (BeIntrinsic.ToNumber, Seq(argument)) => s"${operand(argument)}.toDouble"
      case (BeIntrinsic.ToBoolean, Seq(argument)) => argument.staticInformationExpression.staticType match {
        case BeDataType.Boolean => value(argument)
        case BeDataType.Int | BeDataType.Numeric | BeDataType.String => truthValue(argument, operand(argument))
        case _ => throw ProgrammingConversionException.unsupported(UnsupportedReason.TruthValue(Scala.name))
      }
      // Scala rounds a `Double` to a `Long`.
      case (BeIntrinsic.RoundHalfUp, _) => s"$form.toInt"
      // Scala's position in a text is a character.
      case (BeIntrinsic.TextLetter, Seq(text, index)) => s"${operand(text)}(${as(index, BeDataType.Int)}).toString"
      case (BeIntrinsic.Error, values) if ErrorFunctionality.made(call).nonEmpty => s"${callName(call)}(${values.map(text).mkString(", ")})"
      // The library's names follow the program's human language.
      case (BeIntrinsic.Robot, values) => s"${RobotFunctionality.moduleName}.${names.styled(call.signature.name)}(${values.map(value).mkString(", ")})"
      case (BeIntrinsic.SetRetainAll, Seq(set, kept)) => s"${operand(set)}.filterInPlace(${operand(kept)}.contains)"
      case _ => construction(intrinsic, call).getOrElse(form)
    }
  }

  private def noForm(what: String): Nothing = throw ProgrammingConversionException.unsupported(UnsupportedReason.NoForm(what, Scala.name))

  private def written(expression: BeExpression, alone: => String): FormWriter.Written =
    new FormWriter.Written(alone, operand(expression), operandOf(_, _, expression))

  /** Scala's new lists, sets and dictionaries, mutable and in insertion order like the shared runtime's. Their items' types
    * are written where the items do not show them: for none, and for items of another type.
    */
  private def construction(intrinsic: BeIntrinsic, call: BeFunctionCall): Option[String] = {
    val inputs = call.signature.inputs.map(_.variableType)

    def items = inputs.zip(call.arguments).map((wanted, argument) => as(argument, wanted))

    def shown = call.arguments.map(_.staticInformationExpression.staticType) == inputs && !inputs.contains(BeDataType.AnyType)

    /** The type of the new collection as written, `ArrayBuffer[Int]`, where its items do not show it. */
    def typed(collection: String) = if call.arguments.nonEmpty && shown then collection
    else collection + names.typeName(call.staticInformationExpression.staticType).dropWhile(_ != '[')

    intrinsic match {
      case BeIntrinsic.ListOf => Some(s"${typed(list)}(${items.mkString(", ")})")
      case BeIntrinsic.ListFilled => Some(s"$list.fill(${items.head})(${items(1)})")
      case BeIntrinsic.ListTable => Some(s"$list.fill(${items.head}, ${items(1)})(${items(2)})")
      case BeIntrinsic.ListFrom => Some(s"$list.from(${value(call.arguments.head)})")
      case BeIntrinsic.SetOf => Some(s"${typed(set)}(${items.mkString(", ")})")
      case BeIntrinsic.SetFrom => Some(s"$set.from(${value(call.arguments.head)})")
      case BeIntrinsic.DictFrom => Some(s"$dict.from(${value(call.arguments.head)})")
      case BeIntrinsic.DictOf => Some(s"${typed(dict)}(${call.arguments.grouped(2).map(pair => s"${operand(pair.head)} -> ${operand(pair(1))}").mkString(", ")})")
      case _ => None
    }
  }

  /** `expression` as a text, an error's by its message. */
  private def text(expression: BeExpression): String = if isText(expression) then value(expression) else startingText(expression)

  /** `expression` as the first operand of joined texts. */
  private def startingText(expression: BeExpression): String =
    shownByMessage(expression).getOrElse(if isText(expression) then operandOf("+", 0, expression) else s"${operand(expression)}.toString")

  /** An error shown as text: Scala shows it with its class's name, the shared tree by its message. */
  private def shownByMessage(expression: BeExpression): Option[String] =
    ErrorFunctionality.kindOf(expression).map(_ => value(ErrorFunctionality.messageOf(expression)))

  /** Scala's conditions and logical operands must be booleans: numbers compare with zero and text with the empty string,
    * as Python and Snap treat them as truth values. `written` is the operand form.
    */
  def truthValue(expression: BeExpression, written: String): String = expression.staticInformationExpression.staticType match {
    case BeDataType.Int | BeDataType.Numeric => s"$written != 0"
    case BeDataType.String => s"$written != \"\""
    case _ => written
  }

  private def callName(call: BeFunctionCall): String = {
    val name = names.entity(call.signature.name)

    call.signature.kind match {
      case BeFunctionKind.Method(_, _) => call.receiver.map(operand).mkString + "." + name
      case BeFunctionKind.StaticMethod(owner, _) => names.className(owner.name) + "." + name
      case BeFunctionKind.Constructor(owner) => "new " + names.className(owner.name)
      case BeFunctionKind.Function(_) | BeFunctionKind.Operator(_, _) => name
    }
  }

  private def isToText(expression: BeExpression): Option[BeExpression] = expression match {
    case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.ToText) => call.arguments.headOption
    case _ => None
  }

  private def operator(call: BeFunctionCall): String = {
    val symbol = call.signature.universalName
    val whole = call.staticInformationExpression.staticType == BeDataType.Int

    def truth(expression: BeExpression) = {
      val written = operand(expression)
      val text = truthValue(expression, written)
      if text == written then text else s"($text)"
    }

    def formed(operands: Seq[String]) = SharedOperations.of(call).flatMap(_.written(Scala)).flatMap(forms(_, operands.map(FormWriter.Written(_)))).getOrElse(noForm(symbol))

    def both = call.arguments.zipWithIndex.map((argument, index) => operandOf(symbol, index, argument))

    (symbol, call.arguments) match {
      case ("and" | "or" | "not", values) => formed(values.map(truth))
      // Scala's `+` joins a value to a text before it, so its `.toString` is left out there; before a text it is written.
      case ("+", Seq(left, right)) if isText(left) => s"${operandOf("+", 0, left)} + ${shownByMessage(right).getOrElse(operandOf("+", 1, isToText(right).getOrElse(right)))}"
      case ("+", Seq(left, right)) if isText(right) => s"${startingText(left)} + ${operandOf("+", 1, right)}"
      case ("*", Seq(left, right)) if isText(right) => s"${operand(right)} * ${operandOf("*", 1, left)}"
      // Decimals: floor division is the floor of the quotient, Python's remainder (its sign follows the divisor) is Scala's
      // shifted by the divisor; ScalaToNeutral reads each back.
      case ("//", Seq(_, _)) if !whole => forms(OperatorIntrinsics.floorOfQuotient("math"), both.map(FormWriter.Written(_))).mkString
      case ("%", Seq(_, _)) if !whole => FlooredRemainder.written(operand(call.arguments.head), operand(call.arguments(1)))
      // Division is true division: two whole numbers have one written as a decimal, as Scala would truncate (WholeDivision).
      case ("/", Seq(dividend, divisor)) if isWhole(dividend) && isWhole(divisor) =>
        WholeDivision.write(dividend -> both.head, divisor -> both(1), number => s"${operand(number)}.toDouble")
      case ("**", Seq(_, _)) if whole => s"${formed(both)}.toInt"
      case (_, values) => formed(if values.size == 2 then both else values.map(operand))
    }
  }
}
