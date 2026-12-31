package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.cfamily.FlooredRemainder
import it.evadid.vm.diagnostics.{Diagnostic, UnsupportedReason}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.cfamily.WholeDivision
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.intrinsics.{ArduinoIntrinsics, IntrinsicSpellings, OperatorIntrinsics, SystemIntrinsics, TextIntrinsics}
import it.evadid.vm.modules.{ArduinoFunctionality, DictFunctionality, ListFunctionality, RobotFunctionality, SetFunctionality, SystemFunctionality}
import it.evadid.vm.naming.{BeEntityName, NamingStyle, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}

/** What the writer knows where it writes: names declared so far, whether it writes `Main`'s members, the class being
  * written (whose static members its code names without the class) and the current method's parameters and locals
  * (which hide those members), how deeply repetitions nest, and the changes it reported so far, in writing order
  * ([[JavaWritingPatterns]]).
  */
private[javacode] final case class JavaScope(declared: Set[String], insideMain: Boolean, ownClass: Option[BeEntityName], localNames: Set[String],
    repeatDepth: Int, entryClass: Option[BeDefineClass], returnType: Option[BeDataType] = None, reported: Vector[Diagnostic] = Vector.empty) {
  def declaring(name: String): JavaScope = copy(declared = declared + name)

  def reporting(change: Diagnostic): JavaScope = copy(reported = reported :+ change)

  /** This scope with what `written`, a scope written from it, reported since. */
  def reportedIn(written: JavaScope): JavaScope = copy(reported = written.reported)
}

/** How Java spells the program's names: entities in the human language, types and classes. */
private[javacode] final class JavaNames(humanLanguage: HumanLanguage) {
  /** A name in Java's style, before Java keeps it apart ([[entityName]]). */
  def styled(name: BeEntityName): String = name.getNameIn(humanLanguage, NamingStyle.CamelCase)

  def entityName(name: BeEntityName): String = SourceNames.identifier(styled(name), Java)

  def javaName(variable: BeDefineVariable): String = entityName(variable.name)

  def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(Java)

  def javaType(variable: BeDefineVariable): String = if variable.variableType == BeDataType.Unit then "Void" else typeName(variable.variableType)

  /** A variable as a declaration or parameter names it with its type: `int count`. */
  def typed(variable: BeDefineVariable): String = s"${javaType(variable)} ${javaName(variable)}"

  def className(name: BeEntityName): String = typeName(BeDataType.ClassType(name))

  def isOwnStatic(scope: JavaScope, owner: BeEntityName, member: BeDefineVariable): Boolean =
    scope.ownClass.exists(_.universalInterpretation() == owner.universalInterpretation()) && !scope.localNames(javaName(member))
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
    case BeClassReference(name) => className(name)
    case BeMemberAccess(BeClassReference(owner), member) if isOwnStatic(scope, owner, member) => javaName(member)
    case BeMemberAccess(receiver, member) => s"${operand(receiver, scope)}.${entityName(member.name)}"
    case BeAssignMember(BeClassReference(owner), member, assigned) if isOwnStatic(scope, owner, member) => s"${javaName(member)} = ${value(assigned, scope)}"
    case BeAssignMember(receiver, member, assigned) => s"${operand(receiver, scope)}.${entityName(member.name)} = ${value(assigned, scope)}"
    case BeUseValue(BeDataValueUnit(), _) => "null"
    case BeUseValue(BeUseValueReference(variable), _) => javaName(variable)
    case BeUseValue(BeDataValueLiteral(raw@("True" | "False")), _) => raw.toLowerCase
    // Java strings are double-quoted: Python's '…' literals keep their text.
    case BeUseValue(BeDataValueLiteral(raw), _) if StringLiteral.isQuoted(raw) => StringLiteral.quote(StringLiteral.content(raw))
    case BeUseValue(BeDataValueLiteral(raw), _) => raw
    case call: BeFunctionCall => this.call(call, scope)
    case BeStartProgram(_) | _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeDefineFunction |
         _: BeDefineClass | _: BeDefineVariable | _: BeAssignVariable | _: BeReturn | _: BeDependency => statement(expression, scope)._1
    case other => throw UnsupportedOperationException(s"${other.getClass.getSimpleName} has no Java form.")
  }

  private def call(call: BeFunctionCall, scope: JavaScope): String = call.funcDef.intrinsic match {
    case Some(intrinsic) if TextIntrinsics.intrinsics(intrinsic) => textOperation(call, scope)
    case Some(BeIntrinsic.Pi) if IntrinsicSpellings.fieldOf(Java, Seq("pi")).nonEmpty => IntrinsicSpellings.fieldOf(Java, Seq("pi")).mkString
    case Some(BeIntrinsic.Arduino) if ArduinoIntrinsics.constant(Java, call.funcDef).nonEmpty => ArduinoIntrinsics.constant(Java, call.funcDef).mkString
    case Some(BeIntrinsic.RoundHalfUp) => s"(int) Math.round(${value(call.arguments.head, scope)})"
    case Some(BeIntrinsic.ReadLine) => s"WorkbookInput.readLine(${value(call.arguments.head, scope)})"
    case Some(BeIntrinsic.RandomInteger) => s"WorkbookRandom.between(${call.arguments.map(asNumber(_, BeDataType.Int, scope)).mkString(", ")})"
    case _ if ListFunctionality.isListOperation(call.funcDef) => listOperation(call, scope)
    case _ if SetFunctionality.isSetOperation(call.funcDef) || DictFunctionality.isDictOperation(call.funcDef) => setOrDictOperation(call, scope)
    case Some(intrinsic) if SystemFunctionality.intrinsics(intrinsic) && call.arguments.isEmpty => s"${printer(call)}(\"\")"
    case _ if joinsPrinted(call) =>
      // Joining is left-associative, just like the shared text + operator read from this source.
      val terms = call.arguments.zipWithIndex.map((argument, index) => operandOf("+", index min 1, argument, scope))
      s"${printer(call)}(${terms.mkString(" + \" \" + ")})"
    case Some(intrinsic) if builtins(intrinsic) => builtin(call, scope)
    case _ if call.isOperator => operator(call, scope)
    case _ =>
      if call.funcDef.functionTypeInfo.isNamed.isEmpty && !call.target.isInstanceOf[BeCallTarget.Constructor] then
        throw UnsupportedOperationException("Anonymous function calls have no Java form.")
      s"${callName(call, scope)}(${call.funcDef.inputs.map(input => value(call.parameterValueMap(input), scope)).mkString(", ")})"
  }

  private def textOperation(call: BeFunctionCall, scope: JavaScope): String = {
    val receiver = operand(call.arguments.head, scope)
    val arguments = call.arguments.tail.map(value(_, scope))
    call.funcDef.intrinsic.get match {
      case BeIntrinsic.TextLength => s"$receiver.length()"
      case BeIntrinsic.TextLetter => s"String.valueOf($receiver.charAt(${asNumber(call.arguments(1), BeDataType.Int, scope)}))"
      case BeIntrinsic.TextUpper => s"$receiver.toUpperCase()"
      case BeIntrinsic.TextLower => s"$receiver.toLowerCase()"
      case BeIntrinsic.TextTrim => s"$receiver.trim()"
      case BeIntrinsic.TextContains => s"$receiver.contains(${arguments.head})"
      case BeIntrinsic.TextSplit => s"WorkbookText.split(${value(call.arguments.head, scope)}, ${arguments.head})"
      case BeIntrinsic.TextCode => s"Character.codePointAt(${value(call.arguments.head, scope)}, 0)"
      case BeIntrinsic.TextFromCode => s"Character.toString(${asNumber(call.arguments.head, BeDataType.Int, scope)})"
      case BeIntrinsic.TextIsLetters => s"WorkbookText.isLetters(${value(call.arguments.head, scope)})"
      case other => throw IllegalArgumentException(s"$other is not a text operation")
    }
  }

  private def isText(expression: BeExpression): Boolean = expression.staticInformationExpression.staticType == BeDataType.String

  /** Java conditions and logical operands must be booleans: numbers compare with zero and text with the empty string,
    * as Python and Snap treat them as truth values. `written` is the operand form.
    */
  def truthValue(expression: BeExpression, written: String): String = expression.staticInformationExpression.staticType match {
    case BeDataType.Int | BeDataType.Numeric => s"$written != 0"
    case BeDataType.String => s"!$written.isEmpty()"
    case _ => written
  }

  private val builtins: Set[BeIntrinsic] = Set(BeIntrinsic.ToInteger, BeIntrinsic.ToNumber, BeIntrinsic.ToText, BeIntrinsic.ToBoolean,
    BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum, BeIntrinsic.SquareRoot, BeIntrinsic.Random)

  /** A built-in call: numbers are cast and text is parsed (by the argument's static type), `bool` of a number compares
    * with zero; every other built-in is written as the intrinsic table spells its shared name ([[IntrinsicSpellings]]).
    */
  private def builtin(call: BeFunctionCall, scope: JavaScope): String = {
    val arguments = call.arguments

    def spelled = {
      val name = call.funcDef.universalName
      val path = IntrinsicSpellings.spelling(Java, Seq(name), arguments.size)
        .getOrElse(throw ProgrammingConversionException.unsupported(UnsupportedReason.JavaValueCount(name)))
      s"${path.mkString(".")}(${arguments.map(value(_, scope)).mkString(", ")})"
    }

    (call.funcDef.intrinsic.get, arguments) match {
      case (BeIntrinsic.ToInteger, Seq(argument)) if !isText(argument) => s"(int) ${operand(argument, scope)}"
      case (BeIntrinsic.ToNumber, Seq(argument)) if !isText(argument) => s"(double) ${operand(argument, scope)}"
      case (BeIntrinsic.ToBoolean, Seq(argument)) => argument.staticInformationExpression.staticType match {
        case BeDataType.Boolean => value(argument, scope)
        case BeDataType.Int | BeDataType.Numeric => s"${operand(argument, scope)} != 0"
        case _ => throw ProgrammingConversionException.unsupported(UnsupportedReason.JavaTruthValue)
      }
      case _ => spelled
    }
  }

  /** Whether `call` prints several values, which Java joins into one text ([[JavaWritingPatterns.PrintedValuesJoined]]). */
  def joinsPrinted(call: BeFunctionCall): Boolean = call.funcDef.intrinsic.exists(SystemFunctionality.intrinsics) && call.arguments.size > 1

  /** `System.out.println`, `System.err.print`, …, as the intrinsic table spells console output. */
  private def printer(call: BeFunctionCall): String = spelled(Seq(SystemIntrinsics.sharedName(call.funcDef.intrinsic.get)), 1)

  /** The Java path of the shared function `path`, from the intrinsic table. */
  private def spelled(path: Seq[String], arity: Int): String = IntrinsicSpellings.spelling(Java, path, arity).map(_.mkString("."))
    .getOrElse(throw ProgrammingConversionException.unsupported(UnsupportedReason.NoJavaForm(path.mkString("."))))

  private def callName(call: BeFunctionCall, scope: JavaScope): String = {
    val definition = call.funcDef
    // A library function is named by the library, not kept apart as the program's names are (`SourceNames`).
    val name = if definition.intrinsic.nonEmpty then styled(definition.functionTypeInfo.displayName) else entityName(definition.functionTypeInfo.displayName)

    def owner = definition.functionTypeInfo.isMethodInClass.getOrElse(throw IllegalArgumentException("Method or constructor has no owning class."))

    definition.intrinsic match {
      case None if call.target.isInstanceOf[BeCallTarget.StaticMethod] && scope.ownClass.exists(own =>
        definition.functionTypeInfo.isMethodInClass.exists(_.name.universalInterpretation() == own.universalInterpretation())) => name
      case Some(intrinsic) if SystemFunctionality.intrinsics(intrinsic) => printer(call)
      case Some(BeIntrinsic.Turtle) => spelled(Seq("turtle", definition.universalName), call.arguments.size)
      case Some(BeIntrinsic.Arduino) => ArduinoFunctionality.qualified(definition).get
      case Some(BeIntrinsic.Robot) => s"${RobotFunctionality.moduleName}.$name"
      case Some(intrinsic) if KnownDependencies.javaCall(intrinsic).nonEmpty => KnownDependencies.javaCall(intrinsic).get
      case _ if call.target.isInstanceOf[BeCallTarget.Function] && !scope.insideMain &&
        moduleFunctions(definition.universalName) => "Main." + name
      case _ => call.target match {
        case BeCallTarget.Function(_) => name
        case BeCallTarget.InstanceMethod(receiver, _) => operand(receiver, scope) + "." + name
        case BeCallTarget.StaticMethod(_) => className(owner.name) + "." + name
        case BeCallTarget.Constructor(_) => "new " + className(owner.name)
      }
    }
  }

  private def isToText(expression: BeExpression): Boolean = expression match {
    case call: BeFunctionCall => call.funcDef.intrinsic.contains(BeIntrinsic.ToText) && call.arguments.size == 1
    case _ => false
  }

  private def operator(call: BeFunctionCall, scope: JavaScope): String = {
    val symbol = call.funcDef.universalName
    val values = call.arguments

    // Java compares text by content with equals, and only booleans are truth values.
    def truth(expression: BeExpression) = {
      val written = operand(expression, scope)
      val text = truthValue(expression, written)
      if text != written && symbol == "not" then s"($text)" else text
    }

    // Python's `s * n` (empty text for a negative count) as Java's repetition method ([[TextIntrinsics.repetitionMethod]]).
    def repeated(text: BeExpression, count: BeExpression) =
      s"${operand(text, scope)}.${TextIntrinsics.repetitionMethod(Java).mkString}(Math.max(0, ${asNumber(count, BeDataType.Int, scope)}))"

    // Java's `+` converts a value it joins to text itself, so `String.valueOf` is left out where another operand is text.
    def joinedText(index: Int) = symbol == "+" && values.zipWithIndex.exists((other, at) => at != index && isText(other) && !isToText(other))

    val arguments = if Set("and", "or", "not")(symbol) then values.map(truth)
    else values.zipWithIndex.map {
      case (call: BeFunctionCall, index) if isToText(call) && joinedText(index) => operandOf(symbol, index, call.arguments.head, scope)
      case (expression, index) => if values.size == 2 then operandOf(symbol, index, expression, scope) else operand(expression, scope)
    }
    (symbol, values) match {
      case ("==" | "!=", Seq(_, _)) if values.exists {
        case BeUseValue(BeDataValueUnit(), _) => true
        case _ => false
      } => arguments.mkString(s" $symbol ")
      case ("//", Seq(_, _)) if call.staticInformationExpression.staticType == BeDataType.Int =>
        s"Math.floorDiv(${arguments.mkString(", ")})"
      case ("%", Seq(_, _)) if call.staticInformationExpression.staticType == BeDataType.Int =>
        s"Math.floorMod(${arguments.mkString(", ")})"
      // Decimals: floor division is the floor of the quotient, Python's remainder (its sign follows the divisor) is Java's
      // shifted by the divisor, and `math.fmod` is Java's `%`; JavaToNeutral reads each back.
      case ("//", Seq(_, _)) => s"Math.floor(${arguments.head} / ${arguments(1)})"
      case ("%", Seq(_, _)) => FlooredRemainder.written(arguments.head, arguments(1))
      case ("fmod", Seq(_, _)) => s"${arguments.head} % ${arguments(1)}"
      // Division is true division: with a decimal operand as written, with two whole numbers one written as a decimal,
      // as Java would truncate (WholeDivision).
      case ("/", Seq(dividend, divisor)) if values.exists(_.staticInformationExpression.staticType == BeDataType.Numeric) =>
        arguments.mkString(" / ")
      case ("/", Seq(dividend, divisor)) =>
        WholeDivision.write(dividend -> arguments.head, divisor -> arguments(1), operand(_, scope))
      case ("*", Seq(left, right)) if isText(left) => repeated(left, right)
      case ("*", Seq(left, right)) if isText(right) => repeated(right, left)
      case ("<" | "<=" | ">" | ">=", Seq(left, right)) if isText(left) && isText(right) =>
        s"${arguments.head}.compareTo(${arguments(1)}) $symbol 0"
      case ("**", Seq(_, _)) =>
        val power = s"Math.pow(${arguments.head}, ${arguments(1)})"
        if call.staticInformationExpression.staticType == BeDataType.Int then s"(int) $power" else power
      case ("==" | "!=", Seq(left, right)) if isText(left) || isText(right) =>
        val (receiver, other) = if isText(left) then (arguments.head, arguments(1)) else (arguments(1), arguments.head)
        (if symbol == "!=" then "!" else "") + s"$receiver.equals($other)"
      case _ =>
        val operator = OperatorIntrinsics.javaOperator(symbol)
        if arguments.size == 1 then s"$operator${arguments.head}" else arguments.mkString(s" $operator ")
    }
  }

  /** Java lists (also for arrays): `new ArrayList<>(List.of(a, b))`, `new ArrayList<>(Collections.nCopies(n, v))`,
    * `xs.get(i)`, `xs.set(i, v)`, `xs.add(v)` and `xs.size()`. Generic lists hold boxed items, which Java does not
    * widen or narrow, so values of another number type are cast to the item type.
    */
  private def listOperation(call: BeFunctionCall, scope: JavaScope): String = {
    val element = call.funcDef.intrinsic match {
      case Some(BeIntrinsic.ListOf | BeIntrinsic.ListFilled | BeIntrinsic.ListFrom) => call.funcDef.outputs.get.variableType match {
        case BeDataType.ListType(item) => item
        case _ => BeDataType.AnyType
      }
      case _ => ListFunctionality.elementOf(call.target.receiver.get)
    }

    def list = operand(call.target.receiver.get, scope)

    def item(expression: BeExpression) = asNumber(expression, element, scope)

    def index(expression: BeExpression) = asNumber(expression, BeDataType.Int, scope)

    (call.funcDef.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.ListOf, Nil) => "new ArrayList<>()"
      case (BeIntrinsic.ListOf, items) => s"new ArrayList<>(List.of(${items.map(item).mkString(", ")}))"
      case (BeIntrinsic.ListFilled, Seq(length, filler)) => s"new ArrayList<>(Collections.nCopies(${index(length)}, ${item(filler)}))"
      case (BeIntrinsic.ListGet, Seq(position)) => s"$list.get(${index(position)})"
      case (BeIntrinsic.ListSet, Seq(position, assigned)) => s"$list.set(${index(position)}, ${item(assigned)})"
      case (BeIntrinsic.ListAppend, Seq(appended)) => s"$list.add(${item(appended)})"
      case (BeIntrinsic.ListIndexOf, Seq(searched)) => s"$list.indexOf(${item(searched)})"
      case (BeIntrinsic.ListRemoveAt, Seq(position)) => s"$list.remove(${index(position)})"
      case (BeIntrinsic.ListInsert, Seq(position, inserted)) => s"$list.add(${index(position)}, ${item(inserted)})"
      case (BeIntrinsic.ListLength, Nil) => s"$list.size()"
      case (BeIntrinsic.ListContains, Seq(searched)) => s"$list.contains(${item(searched)})"
      case (BeIntrinsic.ListFrom, Seq(collection)) => s"new ArrayList<>(${value(collection, scope)})"
      case (BeIntrinsic.ListSlice, Seq(start, end)) => s"new ArrayList<>($list.subList(${index(start)}, ${index(end)}))"
      case (other, _) => throw IllegalArgumentException(s"$other is not a list operation")
    }
  }

  /** Java sets and maps ([[SetFunctionality]], [[DictFunctionality]]), mutable and in insertion order like the shared
    * runtime's: `new LinkedHashSet<>()`, `new LinkedHashSet<>(List.of(a, b))` (`List.of`, as `Set.of` rejects
    * duplicates), `s.add(x)`, `s.remove(x)`, `s.contains(x)`, `s.size()`; `new LinkedHashMap<>()`,
    * `new LinkedHashMap<>(Map.of(k, v, …))` (more than ten entries with
    * `Map.ofEntries(Map.entry(k, v), …)`), `d.get(k)`, `d.getOrDefault(k, v)`, `d.put(k, v)`, `d.containsKey(k)`,
    * `d.remove(k)`, `d.size()`, `new ArrayList<>(d.keySet())`, `new ArrayList<>(d.values())`; `a.addAll(b)`,
    * `a.retainAll(b)`, `a.removeAll(b)`, `a.containsAll(b)`; copies
    * `new LinkedHashSet<>(c)`, `new LinkedHashMap<>(d)`. Items, keys and values are cast to the boxed type like list items.
    */
  private def setOrDictOperation(call: BeFunctionCall, scope: JavaScope): String = {
    val (element, key, entryType) = call.funcDef.intrinsic.get match {
      case BeIntrinsic.SetOf | BeIntrinsic.DictOf | BeIntrinsic.SetFrom | BeIntrinsic.DictFrom => call.funcDef.outputs.get.variableType match {
        case BeDataType.SetType(item) => (item, BeDataType.AnyType, BeDataType.AnyType)
        case BeDataType.DictType(keyType, valueType) => (BeDataType.AnyType, keyType, valueType)
        case _ => (BeDataType.AnyType, BeDataType.AnyType, BeDataType.AnyType)
      }
      case _ if SetFunctionality.isSetOperation(call.funcDef) =>
        (SetFunctionality.elementOf(call.target.receiver.get), BeDataType.AnyType, BeDataType.AnyType)
      case _ =>
        val (keyType, valueType) = DictFunctionality.typesOf(call.target.receiver.get)
        (BeDataType.AnyType, keyType, valueType)
    }

    def receiver = operand(call.target.receiver.get, scope)

    def item(argument: BeExpression) = asNumber(argument, element, scope)

    def keyed(argument: BeExpression) = asNumber(argument, key, scope)

    def valued(argument: BeExpression) = asNumber(argument, entryType, scope)

    (call.funcDef.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.SetOf, Nil) => "new LinkedHashSet<>()"
      case (BeIntrinsic.SetOf, items) => s"new LinkedHashSet<>(List.of(${items.map(item).mkString(", ")}))"
      case (BeIntrinsic.SetFrom, Seq(collection)) => s"new LinkedHashSet<>(${value(collection, scope)})"
      case (BeIntrinsic.DictFrom, Seq(dict)) => s"new LinkedHashMap<>(${value(dict, scope)})"
      case (BeIntrinsic.SetAdd, Seq(argument)) => s"$receiver.add(${item(argument)})"
      case (BeIntrinsic.SetRemove, Seq(argument)) => s"$receiver.remove(${item(argument)})"
      case (BeIntrinsic.SetContains, Seq(argument)) => s"$receiver.contains(${item(argument)})"
      case (BeIntrinsic.SetSize, Nil) => s"$receiver.size()"
      case (BeIntrinsic.SetAddAll, Seq(items)) => s"$receiver.addAll(${value(items, scope)})"
      case (BeIntrinsic.SetRetainAll, Seq(items)) => s"$receiver.retainAll(${value(items, scope)})"
      case (BeIntrinsic.SetRemoveAll, Seq(items)) => s"$receiver.removeAll(${value(items, scope)})"
      case (BeIntrinsic.SetContainsAll, Seq(items)) => s"$receiver.containsAll(${value(items, scope)})"
      // Only an assignment's whole value, written by the statement writer as a copy and the in-place operation.
      case (operation, _) if SetFunctionality.algebra.contains(operation) => throw ProgrammingConversionException.unsupported(UnsupportedReason.SetAlgebraPlacement)
      case (BeIntrinsic.DictOf, Nil) => "new LinkedHashMap<>()"
      case (BeIntrinsic.DictOf, _) =>
        val entries = DictFunctionality.entries(call).map((entryKey, entryValue) => (keyed(entryKey), valued(entryValue)))
        if entries.size <= 10 then s"new LinkedHashMap<>(Map.of(${entries.map((k, v) => s"$k, $v").mkString(", ")}))"
        else s"new LinkedHashMap<>(Map.ofEntries(${entries.map((k, v) => s"Map.entry($k, $v)").mkString(", ")}))"
      case (BeIntrinsic.DictGet, Seq(argument)) => s"$receiver.get(${keyed(argument)})"
      case (BeIntrinsic.DictGetOrDefault, Seq(argument, fallback)) => s"$receiver.getOrDefault(${keyed(argument)}, ${valued(fallback)})"
      case (BeIntrinsic.DictPut, Seq(argument, entryValue)) => s"$receiver.put(${keyed(argument)}, ${valued(entryValue)})"
      case (BeIntrinsic.DictContainsKey, Seq(argument)) => s"$receiver.containsKey(${keyed(argument)})"
      case (BeIntrinsic.DictRemove, Seq(argument)) => s"$receiver.remove(${keyed(argument)})"
      case (BeIntrinsic.DictSize, Nil) => s"$receiver.size()"
      case (BeIntrinsic.DictKeys, Nil) => s"new ArrayList<>($receiver.keySet())"
      case (BeIntrinsic.DictValues, Nil) => s"new ArrayList<>($receiver.values())"
      case (other, _) => throw IllegalArgumentException(s"$other is not a set or dictionary operation")
    }
  }

  /** Whether Java computes `expression` as an `int`: whole numbers, `int`s and loop counters, truncations and their
    * sums, differences and products.
    */
  def isJavaInt(expression: BeExpression, wholeRemainder: Boolean = false): Boolean = expression match {
    case literal@BeUseValue(_: BeDataValueLiteral, _) => BeUseValue.wholeNumber(literal).nonEmpty
    case BeUseValue(BeUseValueReference(variable), _) => loopCounters(variable) || variable.variableType == BeDataType.Int
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToInteger) => true
    case call: BeFunctionCall if call.isOperator =>
      val operator = call.funcDef.universalName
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
