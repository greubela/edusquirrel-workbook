package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.defining.{
  BeAttributeSignature, BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeFunctionKind,
  BeIntrinsic, BeReference
}
import it.evadid.vm.conversion.cfamily.FlooredRemainder
import it.evadid.vm.diagnostics.{Diagnostic, UnsupportedReason}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeNewInstance, BeObjectCreation, BeSuperInstance, BeUseValue}
import it.evadid.vm.conversion.cfamily.WholeDivision
import it.evadid.vm.conversion.intrinsics.{OperationSignature, OperatorIntrinsics, SharedOperations, TextIntrinsics}
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralExpression as E}
import it.evadid.vm.conversion.writing.FormWriter
import it.evadid.vm.modules.{DictFunctionality, ErrorFunctionality, ListFunctionality, RobotFunctionality, SetFunctionality, SystemFunctionality}
import it.evadid.vm.naming.{BeEntityName, NamingStyle, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}

/** What the writer knows where it writes: names declared so far, whether it writes `Main`'s members, the class being
  * written (whose static members its code names without the class) and the current method's parameters and locals
  * (which hide those members), how deeply repetitions nest, and the changes it reported so far, in writing order
  * ([[JavaWritingPatterns]]).
  */
private[javacode] final case class JavaScope(declared: Set[String], insideMain: Boolean, ownClass: Option[BeReference.OfClass], localNames: Set[String],
    repeatDepth: Int, entryClass: Option[BeDefineClass], returnType: Option[BeDataType] = None, reported: Vector[Diagnostic] = Vector.empty) {
  def declaring(name: String): JavaScope = copy(declared = declared + name)

  def reporting(change: Diagnostic): JavaScope = copy(reported = reported :+ change)

  /** This scope with what `written`, a scope written from it, reported since. */
  def reportedIn(written: JavaScope): JavaScope = copy(reported = written.reported)
}

/** How Java spells the program's names: entities in the human language, types and classes; names of `kept` are spelled as
  * the program has them ([[it.evadid.vm.conversion.writing.KeptNames]]).
  */
private[javacode] final class JavaNames(humanLanguage: HumanLanguage, kept: Set[String] = Set.empty) {
  /** A name in Java's style, before Java keeps it apart ([[entityName]]). */
  def styled(name: BeEntityName): String =
    Some(name.spelling(humanLanguage)).filter(kept).getOrElse(name.getNameIn(humanLanguage, NamingStyle.CamelCase))

  def entityName(name: BeEntityName): String = SourceNames.identifier(styled(name), Java)

  def javaName(variable: BeDefineVariable): String = entityName(variable.name)

  def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(Java)

  def javaType(variable: BeDefineVariable): String = if variable.variableType == BeDataType.Unit then "Void" else typeName(variable.variableType)

  /** A variable as a declaration or parameter names it with its type: `int count`. */
  def typed(variable: BeDefineVariable): String = s"${javaType(variable)} ${javaName(variable)}"

  def className(name: BeEntityName): String = typeName(BeDataType.ClassType(name))

  def isOwnStatic(scope: JavaScope, owner: BeReference.OfClass, member: BeAttributeSignature): Boolean =
    scope.ownClass.contains(owner) && !scope.localNames(entityName(member.name))
}

/** Java values: literals, variables, members, calls of functions and intrinsics, operators, text and collection
  * operations, with the casts and conversions Java's types need. A statement that appears as a value is written by
  * `statement`; `moduleFunctions` are `Main`'s static methods, which classes
  * call as `Main.f(…)` (none in loose code, whose classes call them by name), and `loopCounters` the variables Java declares as `int`.
  */
private[javacode] final class JavaValues(names: JavaNames, humanLanguage: HumanLanguage, moduleFunctions: Set[String],
    loopCounters: Set[BeDefineVariable], statement: (BeExpression, JavaScope) => (String, JavaScope)) {

  import names.*

  /** An operand: operator calls in parentheses. */
  def operand(expression: BeExpression, scope: JavaScope): String = {
    val written = value(expression, scope)
    expression match {
      case call: BeFunctionCall if call.isOperator => s"($written)"
      case _ => written
    }
  }

  /** Argument `index` of the binary operator `outer`: an operand, without parentheses where precedence makes them
    * redundant ([[OperatorIntrinsics.bare]]).
    */
  private def operandOf(outer: String, index: Int, expression: BeExpression, scope: JavaScope): String =
    if OperatorIntrinsics.bare(outer, index, expression) then value(expression, scope) else operand(expression, scope)

  def value(expression: BeExpression, scope: JavaScope): String = expression match {
    case source: BeExpressionUnparsable => source.sourceFor(Java)
    case source: BeExpressionUnsupported => source.sourceFor(Java)
    case BeSingleLineComment(text) => s"// ${text.getInLanguage(humanLanguage)}"
    case BeCurrentInstance(_) => "this"
    case BeSuperInstance(_) => "super"
    case BeClassReference(owner) => className(owner.name)
    case BeMemberAccess(BeClassReference(owner), member) if isOwnStatic(scope, owner, member) => entityName(member.name)
    case BeMemberAccess(receiver, member) => s"${operand(receiver, scope)}.${entityName(member.name)}"
    case BeAssignMember(BeClassReference(owner), member, assigned) if isOwnStatic(scope, owner, member) => s"${entityName(member.name)} = ${value(assigned, scope)}"
    case BeAssignMember(receiver, member, assigned) => s"${operand(receiver, scope)}.${entityName(member.name)} = ${value(assigned, scope)}"
    case BeUseValue(BeDataValueUnit(), _) => "null"
    case BeUseValue(BeUseValueReference(variable), _) => javaName(variable)
    case BeUseValue(BeDataValueLiteral(raw@("True" | "False")), _) => raw.toLowerCase
    // Java strings are double-quoted: Python's '…' literals keep their text.
    case BeUseValue(BeDataValueLiteral(raw), _) if StringLiteral.isQuoted(raw) => StringLiteral.quote(StringLiteral.content(raw))
    case BeUseValue(BeDataValueLiteral(raw), _) => raw
    case call: BeFunctionCall => this.call(call, scope)
    case BeObjectCreation(call) => this.call(call, scope)
    case BeStartProgram(_) | _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeDefineFunction |
         _: BeDefineClass | _: BeDefineVariable | _: BeAssignVariable | _: BeReturn | _: BeThrow | _: BeTry | _: BeDependency => statement(expression, scope)._1
    case other => throw UnsupportedOperationException(s"${other.getClass.getSimpleName} has no Java form.")
  }

  private val forms: FormWriter = new FormWriter({
    case (E.NoneValue, _) => FormWriter.Written("null")
    case (E.CollectionOperation(NeutralCollectionOperation.ToList, collection, Nil), written) => FormWriter.Written(newList(written(collection).value))
  })

  private def newList(content: String): String = s"new ArrayList<>($content)"

  private def call(call: BeFunctionCall, scope: JavaScope): String = call.signature.intrinsic match {
    case Some(intrinsic) => operation(intrinsic, call, scope)
    case None if call.isOperator => operator(call, scope)
    case None => s"${callName(call, scope)}(${call.signature.inputs.map(input => value(call.parameterValueMap(input), scope)).mkString(", ")})"
  }

  /** A call of a shared built-in or library function: the form its operation has in Java ([[SharedOperations]]), but for
    * casts, constructions, and what depends on the values.
    */
  private def operation(intrinsic: BeIntrinsic, call: BeFunctionCall, scope: JavaScope): String = {
    def form = written(call, scope)

    (intrinsic, call.arguments) match {
      case (output, Nil) if SystemFunctionality.intrinsics(output) => s"${printer(call)}(\"\")"
      case (_, arguments) if joinsPrinted(call) =>
        // Joining is left-associative, just like the shared text + operator read from this source.
        val terms = arguments.zipWithIndex.map((argument, index) => shownByMessage(argument, scope).getOrElse(operandOf("+", index min 1, argument, scope)))
        s"${printer(call)}(${terms.mkString(" + \" \" + ")})"
      // Numbers are cast and text is parsed (by the argument's static type), `bool` of a number compares with zero.
      case (BeIntrinsic.ToInteger, Seq(argument)) if !isText(argument) => s"(int) ${operand(argument, scope)}"
      case (BeIntrinsic.ToNumber, Seq(argument)) if !isText(argument) => s"(double) ${operand(argument, scope)}"
      case (BeIntrinsic.ToBoolean, Seq(argument)) => argument.staticInformationExpression.staticType match {
        case BeDataType.Boolean => value(argument, scope)
        case BeDataType.Int | BeDataType.Numeric => s"${operand(argument, scope)} != 0"
        case _ => throw ProgrammingConversionException.unsupported(UnsupportedReason.JavaTruthValue)
      }
      // Java rounds a `double` to a `long`.
      case (BeIntrinsic.RoundHalfUp, _) => s"(int) $form"
      case (BeIntrinsic.Error, arguments) if ErrorFunctionality.made(call).nonEmpty => s"${callName(call, scope)}(${arguments.map(text(_, scope)).mkString(", ")})"
      // The library's names follow the program's human language.
      case (BeIntrinsic.Robot, arguments) =>
        s"${RobotFunctionality.moduleName}.${styled(call.signature.name)}(${arguments.map(value(_, scope)).mkString(", ")})"
      // Only an assignment's whole value, written by the statement writer as a copy and the in-place operation.
      case (algebra, _) if SetFunctionality.algebra.contains(algebra) => throw ProgrammingConversionException.unsupported(UnsupportedReason.SetAlgebraPlacement)
      case _ => construction(intrinsic, call, scope).getOrElse(form)
    }
  }

  /** `call` in the form its operation has in Java; every argument as its input's type where Java does not convert it
    * itself: to an `int`, and to the boxed type of a collection's item. An error is its message where the call shows it.
    */
  private def written(call: BeFunctionCall, scope: JavaScope): String = {
    val boxed = SharedOperations.of(call).exists(_.signature match {
      case OperationSignature.OfReceiver(_) => call.receiver.nonEmpty
      case OperationSignature.OfItems => true
      case _ => false
    })
    val shows = call.signature.intrinsic.exists(intrinsic => intrinsic == BeIntrinsic.ToText || SystemFunctionality.intrinsics(intrinsic))
    val arguments = call.signature.inputs.zip(TextIntrinsics.writtenArguments(call)).map { (input, argument) =>
      val wanted = if boxed || input.variableType == BeDataType.Int then input.variableType else BeDataType.AnyType
      Option.when(shows)(argument).flatMap(shownByMessage(_, scope)).fold(operandWritten(argument, scope, asNumber(argument, wanted, scope)))(FormWriter.Written(_))
    }
    SharedOperations.of(call).flatMap(_.written(Java)).flatMap(forms(_, call.receiver.map(operandWritten(_, scope)).toSeq ++ arguments))
      .getOrElse(throw ProgrammingConversionException.unsupported(UnsupportedReason.NoJavaForm(call.signature.universalName)))
  }

  private def operandWritten(expression: BeExpression, scope: JavaScope): FormWriter.Written = operandWritten(expression, scope, value(expression, scope))

  private def operandWritten(expression: BeExpression, scope: JavaScope, alone: => String): FormWriter.Written =
    new FormWriter.Written(alone, operand(expression, scope), operandOf(_, _, expression, scope))

  private def methodName(call: BeFunctionCall): String = SharedOperations.of(call).toSeq.flatMap(_.methods(Java)).headOption.mkString

  /** Java's new lists, sets and maps ([[ListFunctionality]], [[SetFunctionality]], [[DictFunctionality]]), mutable and in
    * insertion order like the shared runtime's: `new ArrayList<>(List.of(a, b))`, also for arrays,
    * `new ArrayList<>(Collections.nCopies(n, v))`, `new LinkedHashSet<>(List.of(a, b))` (`List.of`, as `Set.of` rejects
    * duplicates), `new LinkedHashMap<>(Map.of(k, v, …))` (more than ten entries with `Map.ofEntries(Map.entry(k, v), …)`)
    * and copies. Generic collections hold boxed items, which Java does not widen or narrow, so values of another number
    * type are cast to the item type.
    */
  private def construction(intrinsic: BeIntrinsic, call: BeFunctionCall, scope: JavaScope): Option[String] = {
    def items = call.signature.inputs.zip(call.arguments).map((input, argument) => asNumber(argument, input.variableType, scope))

    intrinsic match {
      case BeIntrinsic.ListOf => Some(newList(if items.isEmpty then "" else s"List.of(${items.mkString(", ")})"))
      case BeIntrinsic.ListFilled => Some(newList(s"Collections.nCopies(${items.mkString(", ")})"))
      case BeIntrinsic.ListFrom => Some(newList(value(call.arguments.head, scope)))
      case BeIntrinsic.SetOf => Some(if items.isEmpty then "new LinkedHashSet<>()" else s"new LinkedHashSet<>(List.of(${items.mkString(", ")}))")
      case BeIntrinsic.SetFrom => Some(s"new LinkedHashSet<>(${value(call.arguments.head, scope)})")
      case BeIntrinsic.DictFrom => Some(s"new LinkedHashMap<>(${value(call.arguments.head, scope)})")
      case BeIntrinsic.DictOf =>
        val entries = items.grouped(2).map(_.mkString(", ")).toSeq
        Some(if entries.isEmpty then "new LinkedHashMap<>()"
        else if entries.size <= 10 then s"new LinkedHashMap<>(Map.of(${entries.mkString(", ")}))"
        else s"new LinkedHashMap<>(Map.ofEntries(${entries.map(entry => s"Map.entry($entry)").mkString(", ")}))")
      case _ => None
    }
  }

  /** `expression` as a text, an error's by its message. */
  private def text(expression: BeExpression, scope: JavaScope): String =
    if isText(expression) then value(expression, scope)
    else shownByMessage(expression, scope).getOrElse(s"String.valueOf(${value(expression, scope)})")

  /** An error shown as text: Java shows it with its class's name, the shared tree by its message. */
  private def shownByMessage(expression: BeExpression, scope: JavaScope): Option[String] =
    ErrorFunctionality.kindOf(expression).map(_ => value(ErrorFunctionality.messageOf(expression), scope))

  private def isText(expression: BeExpression): Boolean = expression.staticInformationExpression.staticType == BeDataType.String

  /** Java conditions and logical operands must be booleans: numbers compare with zero and text with the empty string,
    * as Python and Snap treat them as truth values. `written` is the operand form.
    */
  def truthValue(expression: BeExpression, written: String): String = expression.staticInformationExpression.staticType match {
    case BeDataType.Int | BeDataType.Numeric => s"$written != 0"
    case BeDataType.String => s"!$written.isEmpty()"
    case _ => written
  }

  /** Whether `call` prints several values, which Java joins into one text ([[JavaWritingPatterns.PrintedValuesJoined]]). */
  def joinsPrinted(call: BeFunctionCall): Boolean = call.signature.intrinsic.exists(SystemFunctionality.intrinsics) && call.arguments.size > 1

  /** `System.out.println`, `System.err.print`, …. */
  private def printer(call: BeFunctionCall): String = SharedOperations.of(call).flatMap(_.written(Java)).flatMap(_.path).map(_.mkString("."))
    .getOrElse(throw ProgrammingConversionException.unsupported(UnsupportedReason.NoJavaForm(call.signature.universalName)))

  private def callName(call: BeFunctionCall, scope: JavaScope): String = {
    val definition = call.signature
    val name = entityName(definition.name)

    definition.kind match {
      case BeFunctionKind.StaticMethod(_, _) if definition.owner == scope.ownClass => name
      case BeFunctionKind.Function(_) if !scope.insideMain && moduleFunctions(definition.universalName) => "Main." + name
      case BeFunctionKind.Method(_, _) => call.receiver.map(operand(_, scope)).mkString + "." + name
      case BeFunctionKind.StaticMethod(owner, _) => className(owner.name) + "." + name
      case BeFunctionKind.Constructor(_) => call.receiver match {
        case Some(BeNewInstance(made)) => "new " + className(made.name)
        case _ => "super"
      }
      case BeFunctionKind.Function(_) | BeFunctionKind.Operator(_, _) => name
    }
  }

  private def isToText(expression: BeExpression): Boolean = expression match {
    case call: BeFunctionCall => call.signature.intrinsic.contains(BeIntrinsic.ToText) && call.arguments.size == 1
    case _ => false
  }

  private def operator(call: BeFunctionCall, scope: JavaScope): String = {
    val symbol = call.signature.universalName
    val values = call.arguments

    // Java compares text by content with equals, and only booleans are truth values.
    def truth(expression: BeExpression) = {
      val written = operand(expression, scope)
      val text = truthValue(expression, written)
      if text != written && symbol == "not" then s"($text)" else text
    }

    // Python's `s * n` (empty text for a negative count) as Java's method.
    def repeated(text: BeExpression, count: BeExpression) =
      s"${operand(text, scope)}.${methodName(call)}(Math.max(0, ${asNumber(count, BeDataType.Int, scope)}))"

    // Java's `+` converts a value it joins to text itself, so `String.valueOf` is left out where another operand is text.
    def joinedText(index: Int) = symbol == "+" && values.zipWithIndex.exists((other, at) => at != index && isText(other) && !isToText(other))

    val arguments = if Set("and", "or", "not")(symbol) then values.map(truth)
    else values.zipWithIndex.map {
      case (call: BeFunctionCall, index) if isToText(call) && joinedText(index) => operandOf(symbol, index, call.arguments.head, scope)
      case (expression, index) => if values.size == 2 then operandOf(symbol, index, expression, scope) else operand(expression, scope)
    }

    def formed(written: Seq[String]) = SharedOperations.of(call).flatMap(_.written(Java)).flatMap(forms(_, written.map(FormWriter.Written(_))))
      .getOrElse(throw ProgrammingConversionException.unsupported(UnsupportedReason.NoJavaForm(symbol)))

    (symbol, values) match {
      case ("==" | "!=", Seq(_, _)) if values.exists {
        case BeUseValue(BeDataValueUnit(), _) => true
        case _ => false
      } => arguments.mkString(s" $symbol ")
      // Decimals: floor division is the floor of the quotient, Python's remainder (its sign follows the divisor) is Java's
      // shifted by the divisor; JavaToNeutral reads each back.
      case ("//", Seq(_, _)) if call.staticInformationExpression.staticType != BeDataType.Int =>
        forms(OperatorIntrinsics.floorOfQuotient, arguments.map(FormWriter.Written(_))).mkString
      case ("%", Seq(_, _)) if call.staticInformationExpression.staticType != BeDataType.Int => FlooredRemainder.written(arguments.head, arguments(1))
      // Division is true division: with a decimal operand as written, with two whole numbers one written as a decimal,
      // as Java would truncate (WholeDivision).
      case ("/", Seq(dividend, divisor)) if values.exists(_.staticInformationExpression.staticType == BeDataType.Numeric) =>
        arguments.mkString(" / ")
      case ("/", Seq(dividend, divisor)) =>
        WholeDivision.write(dividend -> arguments.head, divisor -> arguments(1), operand(_, scope))
      case ("*", Seq(left, right)) if isText(left) => repeated(left, right)
      case ("*", Seq(left, right)) if isText(right) => repeated(right, left)
      case ("**", Seq(_, _)) if call.staticInformationExpression.staticType == BeDataType.Int => s"(int) ${formed(arguments)}"
      case ("==" | "!=", Seq(left, right)) if isText(left) || isText(right) =>
        val (receiver, other) = if isText(left) then (arguments.head, arguments(1)) else (arguments(1), arguments.head)
        (if symbol == "!=" then "!" else "") + s"$receiver.equals($other)"
      case _ => formed(arguments)
    }
  }

  /** Whether Java computes `expression` as an `int`: whole numbers, `int`s and loop counters, truncations and their
    * sums, differences and products.
    */
  def isJavaInt(expression: BeExpression, wholeRemainder: Boolean = false): Boolean = expression match {
    case literal@BeUseValue(_: BeDataValueLiteral, _) => BeUseValue.wholeNumber(literal).nonEmpty
    case BeUseValue(BeUseValueReference(variable), _) => loopCounters(variable) || variable.variableType == BeDataType.Int
    case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.ToInteger) => true
    case call: BeFunctionCall if call.isOperator =>
      val operator = call.signature.universalName
      (Set("+", "-", "*")(operator) || wholeRemainder && operator == "fmod") &&
        call.arguments.nonEmpty && call.arguments.forall(isJavaInt(_, wholeRemainder))
    case other => other.staticInformationExpression.staticType == BeDataType.Int
  }

  /** `expression` as the value of a variable or result of type `wanted`: a whole number converted to a decimal without
    * its cast, as Java widens it there by itself ([[JavaImplicitWidening]]), else [[asNumber]].
    */
  def assignedNumber(expression: BeExpression, wanted: BeDataType, scope: JavaScope): String =
    JavaImplicitWidening.widened(expression, wanted).fold(asNumber(expression, wanted, scope))(value(_, scope))

  /** `expression` as a Java `int` or `double` where `wanted` is one; other values are written unchanged. */
  def asNumber(expression: BeExpression, wanted: BeDataType, scope: JavaScope): String = {
    val written = value(expression, scope)
    wanted match {
      case BeDataType.Int if !isJavaInt(expression) && expression.staticInformationExpression.staticType == BeDataType.Numeric => s"(int) ${operand(expression, scope)}"
      case BeDataType.Numeric if written.matches("-?[0-9]+") => written + ".0"
      case BeDataType.Numeric if isJavaInt(expression) => s"(double) ${operand(expression, scope)}"
      case _ => written
    }
  }
}
