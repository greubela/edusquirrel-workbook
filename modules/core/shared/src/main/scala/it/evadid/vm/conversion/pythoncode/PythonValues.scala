package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.{
  BeDefineAttribute, BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeFunctionKind,
  BeIntrinsic, BeVisibility
}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeSuperInstance, BeUseValue}
import it.evadid.vm.modules.{ArduinoFunctionality, BeModules, DictFunctionality, ListFunctionality, SetFunctionality, SystemFunctionality}
import it.evadid.vm.conversion.intrinsics.{ArduinoIntrinsics, IntrinsicSpellings, ListIntrinsics, OperatorIntrinsics, SetIntrinsics, TextIntrinsics}
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.naming.{BeEntityName, NamingStyle, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}

/** What the writer knows where it writes: the names annotated so far in the current scope (a variable's type hint is
  * written once), the static attributes of the class being written (annotated `ClassVar[T]`) and the classes
  * that do not exist yet when Python evaluates a hint here (`later`: the class being written and those after it; none
  * in a function's body, whose hints are not evaluated).
  */
private[pythoncode] final case class PythonScope(declared: Set[String], classVariables: Set[BeDefineAttribute], returnType: Option[BeDataType] = None,
    later: Set[String] = Set.empty) {
  def declaring(name: String): PythonScope = copy(declared = declared + name)

  /** This scope after the class `name` is defined. */
  def defining(name: BeEntityName): PythonScope = copy(later = later - name.universalInterpretation())
}

/** How Python spells the program's names: entities in the human language (snake case), types and classes. `classes`
  * are the program's classes whose source has no shared form, which a plain call names as a class (`Box()`).
  * `recorded`: the recording stub module turtle calls go to in execution Python ([[it.evadid.vm.conversion.ExecutionRecording]]),
  * e.g. `_eva_turtle.forward(100)`.
  */
private[pythoncode] final class PythonNames(humanLanguage: HumanLanguage, classes: Set[String] = Set.empty, functions: Set[String] = Set.empty,
    val recorded: Option[String] = None) {
  /** The name a plain call of `name` calls: a class of [[classes]], else a function; one the program does not define
    * ([[functions]]: a library's or an undefined one) is named as written, not kept apart.
    */
  def calledName(name: BeEntityName): String =
    if classes(name.universalInterpretation()) then className(name)
    else if functions(name.universalInterpretation()) then entityName(name) else styled(name)

  /** A name in Python's style, before Python keeps it apart ([[entityName]]). */
  def styled(name: BeEntityName): String = name.getNameIn(humanLanguage, NamingStyle.SnakeCase)

  def entityName(name: BeEntityName): String = SourceNames.python(name, humanLanguage)

  def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(Python)

  /** A variable as a parameter names it with its hint: `count: int`; in no `scope`, for a message, every class exists. */
  def typed(variable: BeDefineVariable, scope: PythonScope = PythonScope(Set.empty, Set.empty)): String = s"${entityName(variable.name)}: ${hint(variable.variableType, scope)}"

  /** `dataType` as a type hint, quoted where it names a class that does not exist yet: `next: "Node"`. */
  def hint(dataType: BeDataType, scope: PythonScope): String =
    if dataType.classes.exists(name => scope.later(name.universalInterpretation())) then StringLiteral.quote(typeName(dataType)) else typeName(dataType)

  def className(name: BeEntityName): String = typeName(BeDataType.ClassType(name))

  /** A name with its visibility's prefix ([[PythonMemberVisibility]]); only class members have a visibility other than
    * public; package-private ones are public by then ([[PythonWritingPatterns.PackageMembersPublic]]).
    */
  def memberName(name: BeEntityName, visibility: BeVisibility): String = PythonMemberVisibility.spelled(entityName(name), visibility)
}

/** Python values: literals, variables, members, calls of functions and intrinsics, operators, text and collection
  * operations, with the conversions Python's types need. A statement that appears as a value is written by `statement`;
  * `withoutUnparsable` leaves unparsable source out.
  */
private[pythoncode] final class PythonValues(names: PythonNames, humanLanguage: HumanLanguage, withoutUnparsable: Boolean,
    statement: (BeExpression, PythonScope) => (String, PythonScope)) {

  import names.*

  /** An operand: operator calls in parentheses. */

  /** Membership (`x in c`) binds looser than arithmetic, so as an operand it is parenthesized like an operator. */
  def typedValue(expression: BeExpression, wanted: BeDataType, scope: PythonScope): String = {
    val raw = value(expression, scope)
    (wanted, expression.staticInformationExpression.staticType) match {
      case (BeDataType.Numeric, BeDataType.Int) if raw.matches("-?[0-9]+") => raw + ".0"
      case (BeDataType.Numeric, BeDataType.Int) => s"float($raw)"
      case (BeDataType.Int, BeDataType.Numeric) => s"int($raw)"
      case _ => raw
    }
  }

  private def operand(expression: BeExpression, scope: PythonScope): String = {
    val written = value(expression, scope)
    expression match {
      case _: BeExpressionUnsupported | _: BeExpressionUnparsable => s"($written)"
      case call: BeFunctionCall if call.isOperator => s"($written)"
      case call: BeFunctionCall if call.signature.intrinsic.exists(Set(BeIntrinsic.ListContains, BeIntrinsic.SetContains, BeIntrinsic.DictContainsKey)) ||
        setOperator(call).nonEmpty =>
        s"($written)"
      case _ => written
    }
  }

  def value(expression: BeExpression, scope: PythonScope): String = expression match {
    case source: BeExpressionUnparsable => if withoutUnparsable then "" else source.sourceFor(Python)
    case source: BeExpressionUnsupported => source.sourceFor(Python)
    case BeSingleLineComment(text) => s"# ${text.getInLanguage(humanLanguage)}"
    case BeCurrentInstance(_) => "self"
    case BeSuperInstance(_) => "super()"
    case BeClassReference(owner) => className(owner.name)
    case BeMemberAccess(receiver, member) => s"${operand(receiver, scope)}.${memberName(member.name, member.visibility)}"
    case BeAssignMember(receiver, member, assigned) => s"${operand(receiver, scope)}.${memberName(member.name, member.visibility)} = ${value(assigned, scope)}"
    case BeUseValue(BeDataValueUnit(), _) => "None"
    case BeUseValue(BeUseValueReference(variable), _) => entityName(variable.name)
    // Strings are written double-quoted whatever their source spelling, so '…' and "…" convert alike.
    case BeUseValue(BeDataValueLiteral(raw), _) if StringLiteral.isQuoted(raw) => StringLiteral.quote(StringLiteral.content(raw))
    case BeUseValue(BeDataValueLiteral(raw), _) => raw
    case call: BeFunctionCall => this.call(call, scope)
    case BeStartProgram(_) | _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeDefineFunction |
         _: BeDefineClass | _: BeDefineVariable | _: BeAssignVariable | _: BeReturn | _: BeDependency => statement(expression, scope)._1
    case other => throw UnsupportedOperationException(s"${other.getClass.getSimpleName} has no Python form.")
  }

  private def call(call: BeFunctionCall, scope: PythonScope): String = {
    val definition = call.signature
    if TextIntrinsics.intrinsics.exists(definition.intrinsic.contains) then textOperation(call, scope)
    else if definition.intrinsic.contains(BeIntrinsic.Pi) && IntrinsicSpellings.fieldOf(Python, Seq("pi")).nonEmpty then
      IntrinsicSpellings.fieldOf(Python, Seq("pi")).mkString
    else if ArduinoIntrinsics.constant(Python, definition).nonEmpty then ArduinoIntrinsics.constant(Python, definition).mkString
    else if definition.intrinsic.contains(BeIntrinsic.RoundHalfUp) then s"math.floor(${value(call.arguments.head, scope)} + 0.5)"
    else if definition.intrinsic.contains(BeIntrinsic.ToBoolean) && Set(BeDataType.Int, BeDataType.Numeric)(call.arguments.head.staticInformationExpression.staticType) then s"${operand(call.arguments.head, scope)} != 0"
    else if definition.intrinsic.contains(BeIntrinsic.RandomInteger) then s"randint(${call.arguments.map(value(_, scope)).mkString(", ")})"
    else if definition.intrinsic.contains(BeIntrinsic.ReadLine) then readLine(call, scope)
    else if ListFunctionality.isListOperation(definition) then listOperation(call, scope)
    else if SetFunctionality.isSetOperation(definition) || DictFunctionality.isDictOperation(definition) then setOrDictOperation(call, scope)
    else if SystemFunctionality.isOutput(definition) then print(call, scope)
    else if call.isOperator then operator(call, scope)
    else {
      // Positional arguments, as Java's: Snap slot literals stay in place when read again.
      s"${callName(call, scope)}(${definition.inputs.map(input => if definition.intrinsic.nonEmpty then value(call.parameterValueMap(input), scope) else typedValue(call.parameterValueMap(input), input.variableType, scope)).mkString(", ")})"
    }
  }

  /** Console output as Python's `print`, the form [[PythonToNeutral]] reads: `file=sys.stderr` for the error stream;
    * inline text with `end=""`, or, when its last value is a text `+` ending with a literal other than "" and a line
    * break, with that literal as `end` (`print(i, end=" ")` for `print_inline(i + " ")`). A value already converted
    * with `str` keeps the `+`, as `end` reads back without the conversion.
    */
  private def print(call: BeFunctionCall, scope: PythonScope): String = {
    val intrinsic = call.signature.intrinsic.get
    val (values, end) =
      if !SystemFunctionality.inline(intrinsic) then (call.arguments, None)
      else call.arguments.lastOption match {
        case Some(joined: BeFunctionCall) if joined.operatorSymbol.contains("+") =>
          joined.arguments match {
            case Seq(text, BeUseValue(BeDataValueLiteral(raw), _)) if StringLiteral.isQuoted(raw) &&
              !Set("", "\n")(StringLiteral.content(raw)) && !isToText(text) =>
              (call.arguments.init :+ text, Some(StringLiteral.quote(StringLiteral.content(raw))))
            case _ => (call.arguments, Some("\"\""))
          }
        case _ => (call.arguments, Some("\"\""))
      }
    val written = values.map(value(_, scope)) match {
      case Seq() if end.isEmpty && !SystemFunctionality.toErrorStream(intrinsic) => Seq("\"\"")
      case other => other
    }
    val keywords = end.map(text => s"end=$text") ++ Option.when(SystemFunctionality.toErrorStream(intrinsic))("file=sys.stderr")
    s"print(${(written ++ keywords).mkString(", ")})"
  }

  /** `input(prompt)`, and `input()` for an empty prompt. */
  private def readLine(call: BeFunctionCall, scope: PythonScope): String = {
    val prompt = call.arguments.map(value(_, scope)).filterNot(written => StringLiteral.isQuoted(written) && StringLiteral.content(written).isEmpty)
    s"${spelled(Seq(call.signature.universalName), 1)}(${prompt.mkString})"
  }

  private def isToText(expression: BeExpression): Boolean = expression match {
    case call: BeFunctionCall => call.signature.intrinsic.contains(BeIntrinsic.ToText)
    case _ => false
  }

  /** The part of the list or text `whole` between `bounds`, leaving out what Python may: the start 0 and the end
    * at its length (`toEnd`).
    */
  private def slice(whole: String, bounds: Seq[BeExpression], toEnd: Boolean, scope: PythonScope): String = {
    val start = bounds.head match {
      case BeUseValue(BeDataValueLiteral("0"), _) => ""
      case other => value(other, scope)
    }
    s"$whole[$start:${if toEnd then "" else value(bounds(1), scope)}]"
  }

  private def textOperation(call: BeFunctionCall, scope: PythonScope): String = {
    val receiver = operand(call.arguments.head, scope)
    val arguments = call.arguments.tail.map(value(_, scope))
    (call.signature.intrinsic.get, method(call, arguments.size)) match {
      case (_, Some(name)) => s"$receiver.$name(${arguments.mkString(", ")})"
      case (BeIntrinsic.TextLength, _) => s"len(${value(call.arguments.head, scope)})"
      case (BeIntrinsic.TextLetter, _) => s"$receiver[${arguments.head}]"
      case (BeIntrinsic.TextSlice, _) => slice(receiver, call.arguments.tail, TextIntrinsics.isToEnd(call), scope)
      case (BeIntrinsic.TextContains, _) => s"${operand(call.arguments(1), scope)} in $receiver"
      case (BeIntrinsic.TextCharacters, _) => s"list(${value(call.arguments.head, scope)})"
      case (BeIntrinsic.TextCode, _) => s"ord(${value(call.arguments.head, scope)})"
      case (BeIntrinsic.TextFromCode, _) => s"chr(${value(call.arguments.head, scope)})"
      case (other, _) => throw IllegalArgumentException(s"$other is not a text operation")
    }
  }

  /** The Python path of the shared function `path` (`turtle.penup`), from the intrinsic table. */
  private def spelled(path: Seq[String], arity: Int): String = IntrinsicSpellings.spelling(Python, path, arity).getOrElse(path).mkString(".")

  private def callName(call: BeFunctionCall, scope: PythonScope): String = {
    val definition = call.signature
    // A library function is named by the library, not kept apart as the program's names are (`SourceNames`).
    val name = if definition.intrinsic.nonEmpty then styled(definition.name) else entityName(definition.name)

    if TurtleOperations.isTurtleMethod(definition) then {
      val turtleCall = spelled(Seq("turtle", definition.universalName), call.arguments.size)
      recorded.fold(turtleCall)(module => s"$module.${turtleCall.stripPrefix("turtle.")}")
    }
    else if BeModules.qualifiedName(definition).nonEmpty then BeModules.qualifiedName(definition).get + "." + name
    else definition.kind match {
      case BeFunctionKind.Function(_) | BeFunctionKind.Operator(_, _) => calledName(definition.name)
      case BeFunctionKind.Method(_, _) => call.receiver.map(operand(_, scope)).mkString + "." + memberName(definition.name, definition.visibility)
      case BeFunctionKind.StaticMethod(owner, _) => className(owner.name) + "." + memberName(definition.name, definition.visibility)
      case BeFunctionKind.Constructor(_) if call.callsSuperConstructor => "super().__init__"
      case BeFunctionKind.Constructor(owner) => className(owner.name)
    }
  }

  /** Python lists: `[a, b]`, `[v] * n`, `xs[i]`, `xs[i] = v`, `xs.append(v)`, `len(xs)`, `x in xs` and `list(c)`. */
  private def listOperation(call: BeFunctionCall, scope: PythonScope): String = {
    val arguments = call.signature.inputs.map(input => typedValue(call.parameterValueMap(input), input.variableType, scope))

    def list = operand(call.receiver.get, scope)

    // Python's removals without a position, each with its method ([[ListIntrinsics.removalMethod]]).
    lazy val removal = ListFunctionality.removal(call).flatMap(found => ListIntrinsics.removalMethod(Python, found).map(method => (found, method)))

    call.signature.intrinsic.get match {
      case BeIntrinsic.ListOf => arguments.mkString("[", ", ", "]")
      case BeIntrinsic.ListFilled => s"[${arguments(1)}] * ${operand(call.arguments.head, scope)}"
      case BeIntrinsic.ListTable => s"[[${arguments(2)}] * ${operand(call.arguments(1), scope)} for _ in range(${arguments.head})]"
      case BeIntrinsic.ListGet => s"$list[${arguments.head}]"
      case BeIntrinsic.ListSet => s"$list[${arguments.head}] = ${arguments(1)}"
      case BeIntrinsic.ListIndexOf if ListIntrinsics.functionName(Python, BeIntrinsic.ListIndexOf).nonEmpty =>
        s"${ListIntrinsics.functionName(Python, BeIntrinsic.ListIndexOf).mkString}($list, ${arguments.head})"
      case BeIntrinsic.ListRemoveAt if removal.nonEmpty => removal match {
        case Some((ListFunctionality.Removal.First(value), method)) =>
          s"$list.$method(${typedValue(value, ListFunctionality.elementOf(call.receiver.get), scope)})"
        case _ => s"$list.${removal.map(_._2).mkString}()"
      }
      case _ if method(call, arguments.size).nonEmpty => s"$list.${method(call, arguments.size).mkString}(${arguments.mkString(", ")})"
      case BeIntrinsic.ListLength => s"len($list)"
      case BeIntrinsic.ListContains => s"${operand(call.arguments.head, scope)} in $list"
      case BeIntrinsic.ListFrom => s"list(${arguments.head})"
      case BeIntrinsic.ListSlice => slice(list, call.arguments, ListFunctionality.isLengthOfReceiver(call.arguments(1), call), scope)
      case other => throw IllegalArgumentException(s"$other is not a list operation")
    }
  }

  /** Python sets and dictionaries ([[SetFunctionality]], [[DictFunctionality]]): `{a, b}`, `set()`, `s.add(x)`,
    * `s.discard(x)`, `x in s`, `len(s)`, `a | b`, `a & b`, `a - b`, `a.update(b)`, …, `a >= b`; `{k: v}`, `d[k]`, `d.get(k, v)`, `d[k] = v`, `k in d`, `d.pop(k, None)`,
    * `len(d)`, `list(d.keys())`, `list(d.values())`; copies `set(c)`, `dict(d)`.
    */
  private def setOrDictOperation(call: BeFunctionCall, scope: PythonScope): String = {
    val arguments = call.arguments.map(value(_, scope))

    def receiver = operand(call.receiver.get, scope)

    (call.signature.intrinsic.get, method(call, arguments.size)) match {
      case (BeIntrinsic.SetOf, _) if arguments.isEmpty => "set()"
      case (BeIntrinsic.SetOf, _) => arguments.mkString("{", ", ", "}")
      case (BeIntrinsic.SetFrom, _) => s"set(${arguments.head})"
      case (BeIntrinsic.DictFrom, _) => s"dict(${arguments.head})"
      case (_, _) if setOperator(call).nonEmpty => s"$receiver ${setOperator(call).map(_.symbol).mkString} ${operand(call.arguments.head, scope)}"
      // Python's `pop(k)` fails for a missing key, which the shared removal ignores.
      case (BeIntrinsic.DictRemove, Some(name)) => s"$receiver.$name(${arguments.head}, None)"
      // A dictionary's keys and values as a new list.
      case (BeIntrinsic.DictKeys | BeIntrinsic.DictValues, Some(name)) => s"list($receiver.$name())"
      case (_, Some(name)) => s"$receiver.$name(${arguments.mkString(", ")})"
      case (BeIntrinsic.SetContains | BeIntrinsic.DictContainsKey, _) => s"${operand(call.arguments.head, scope)} in $receiver"
      case (BeIntrinsic.SetSize | BeIntrinsic.DictSize, _) => s"len($receiver)"
      case (BeIntrinsic.DictOf, _) =>
        DictFunctionality.entries(call).map((key, entry) => s"${value(key, scope)}: ${value(entry, scope)}").mkString("{", ", ", "}")
      case (BeIntrinsic.DictGet, _) => s"$receiver[${arguments.head}]"
      case (BeIntrinsic.DictPut, _) => s"$receiver[${arguments.head}] = ${arguments(1)}"
      case (other, _) => throw IllegalArgumentException(s"$other is not a set or dictionary operation")
    }
  }

  /** The method Python writes `call`'s operation with `arity` arguments as, from the themes' tables
    * ([[IntrinsicSpellings.methodName]]), as the binder reads it.
    */
  private def method(call: BeFunctionCall, arity: Int): Option[String] = call.signature.intrinsic.flatMap(IntrinsicSpellings.methodName(Python, _, arity))

  /** The operator Python writes `call`'s set operation as, from the table the binder reads ([[SetIntrinsics.operator]]):
    * the set algebra, whose argument is a set by binding, and `a >= b` of two sets, as Python's operators take no list.
    */
  private def setOperator(call: BeFunctionCall): Option[NeutralOperator] = call.signature.intrinsic.filter(_ =>
    SetFunctionality.isAlgebra(call) || call.arguments.headOption.exists(SetFunctionality.isSet)).flatMap(SetIntrinsics.operator(Python, _))

  private def operator(call: BeFunctionCall, scope: PythonScope): String = {
    val declaredSymbol = call.signature.universalName
    val symbol = if Set("==", "!=")(declaredSymbol) && call.arguments.exists(_.staticInformationExpression.staticType == BeDataType.Unit) then
      (if declaredSymbol == "==" then "is" else "is not") else declaredSymbol

    def isText(expression: BeExpression) = expression.staticInformationExpression.staticType == BeDataType.String

    // Python joins text only with text, so other values in a text `+` are converted with str().
    val joinsText = symbol == "+" && call.arguments.exists(isText)
    val arguments = call.arguments.zipWithIndex.map {
      case (argument, _) if joinsText && !isText(argument) => s"str(${value(argument, scope)})"
      case (argument, index) if call.arguments.size == 2 && OperatorIntrinsics.bare(symbol, index, argument) => value(argument, scope)
      case (argument, _) => operand(argument, scope)
    }
    symbol match {
      case "fmod" =>
        val remainder = s"math.fmod(${arguments.mkString(", ")})"
        if call.staticInformationExpression.staticType == BeDataType.Int then s"int($remainder)" else remainder
      case "**" if call.staticInformationExpression.staticType == BeDataType.Int => s"int(${arguments.mkString(" ** ")})"
      case "not" => s"not ${arguments.headOption.getOrElse("")}"
      case _ if arguments.size >= 2 => arguments.mkString(s" $symbol ")
      case _ if arguments.size == 1 => s"$symbol${arguments.head}"
      case _ => throw UnsupportedOperationException(s"The operator $symbol takes values.")
    }
  }
}
