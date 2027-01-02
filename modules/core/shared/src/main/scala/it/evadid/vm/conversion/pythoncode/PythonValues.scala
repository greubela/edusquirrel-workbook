package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.{
  BeDefineAttribute, BeDefineClass, BeDefineFunction, BeDefineVariable, BeNamedFunction, BeDependency, BeFunctionKind,
  BeIntrinsic, BeVisibility
}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeNewInstance, BeObjectCreation, BeSuperInstance, BeUseValue}
import it.evadid.vm.modules.{DictFunctionality, ErrorFunctionality, ListFunctionality, RobotFunctionality, SetFunctionality, SystemFunctionality}
import it.evadid.vm.conversion.intrinsics.{ListIntrinsics, OperatorIntrinsics, SharedOperation, SharedOperations, SourceForm, TextIntrinsics}
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralExpression as E}
import it.evadid.vm.conversion.writing.FormWriter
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
  * are the program's classes whose source has no shared form, which a plain call names as a class (`Box()`); names of
  * `kept` are spelled as the program has them ([[it.evadid.vm.conversion.writing.KeptNames]]).
  */
private[pythoncode] final class PythonNames(humanLanguage: HumanLanguage, classes: Set[String] = Set.empty, functions: Set[String] = Set.empty,
    kept: Set[String] = Set.empty) {
  /** The name a plain call of `name` calls: a class of [[classes]], else a function; one the program does not define
    * ([[functions]]: a library's or an undefined one) is named as written, not kept apart.
    */
  def calledName(name: BeEntityName): String =
    if classes(name.universalInterpretation()) then className(name)
    else if functions(name.universalInterpretation()) then entityName(name) else styled(name)

  /** A name in Python's style, before Python keeps it apart ([[entityName]]). */
  def styled(name: BeEntityName): String =
    Some(name.spelling(humanLanguage)).filter(kept).getOrElse(name.getNameIn(humanLanguage, NamingStyle.SnakeCase).trim)

  def entityName(name: BeEntityName): String = SourceNames.identifier(styled(name), Python)

  def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(Python)

  /** A variable as a parameter names it with its hint: `count: int`; in no `scope`, for a message, every class exists. */
  def typed(variable: BeDefineVariable, scope: PythonScope = PythonScope(Set.empty, Set.empty)): String = s"${entityName(variable.name)}: ${hint(variable.variableType, scope)}"

  /** `dataType` as a type hint, quoted where it names a class that does not exist yet: `next: "Node"`. The value of a
    * function kept as source has no type in the shared tree, which is `Any`.
    */
  def hint(dataType: BeDataType, scope: PythonScope): String =
    if dataType == BeDataType.Unit then typeName(BeDataType.AnyType)
    else if dataType.classes.exists(name => scope.later(name.universalInterpretation())) then StringLiteral.quote(typeName(dataType)) else typeName(dataType)

  def className(name: BeEntityName): String = typeName(BeDataType.ClassType(name))

  /** A name with its visibility's prefix ([[PythonMemberVisibility]]); only class members have a visibility other than
    * public; package-private ones are public by then ([[PythonWritingPatterns.PackageMembersPublic]]).
    */
  def memberName(name: BeEntityName, visibility: BeVisibility): String = PythonMemberVisibility.spelled(entityName(name), visibility)
}

private[pythoncode] object PythonNames {
  /** The names of `program`, those of `kept` as written. */
  def of(program: BeExpression, humanLanguage: HumanLanguage, kept: Set[String] = Set.empty): PythonNames = PythonNames(humanLanguage,
    program.subtree.collect { case BeExpressionUnsupported.OfClass(name) => name.universalInterpretation() }.toSet,
    program.subtree.collect { case function: BeNamedFunction if !function.signature.isConstructor => function.signature.universalName }.toSet, kept)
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
      case call: BeFunctionCall if SharedOperations.of(call).flatMap(form(_, call)).exists {
        case _: SourceForm.Operator | SourceForm.Shape(_: E.CollectionOperation) => true
        case _ => false
      } => s"($written)"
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
    case BeObjectCreation(call) => this.call(call, scope)
    case BeStartProgram(_) | _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeDefineFunction |
         _: BeDefineClass | _: BeDefineVariable | _: BeAssignVariable | _: BeReturn | _: BeThrow | _: BeTry | _: BeDependency => statement(expression, scope)._1
    case other => throw UnsupportedOperationException(s"${other.getClass.getSimpleName} has no Python form.")
  }

  private val forms: FormWriter = new FormWriter({
    case (E.NoneValue, _) => FormWriter.Written("None")
    case (E.CollectionOperation(NeutralCollectionOperation.ToList, collection, Nil), written) => FormWriter.Written(s"list(${written(collection).value})")
    case (E.CollectionOperation(NeutralCollectionOperation.Contains, collection, Seq(item)), written) =>
      val text = s"${written(item).operand} in ${written(collection).operand}"
      new FormWriter.Written(text, s"($text)", (_, _) => s"($text)")
  })

  private def call(call: BeFunctionCall, scope: PythonScope): String = call.signature.intrinsic match {
    case Some(intrinsic) => operation(intrinsic, call, scope)
    case None if call.isOperator => operator(call, scope)
    // Positional arguments, as Java's: Snap slot literals stay in place when read again.
    case None => s"${callName(call, scope)}(${call.signature.inputs.map(input => typedValue(call.parameterValueMap(input), input.variableType, scope)).mkString(", ")})"
  }

  /** A call of a shared built-in or library function: the form its operation has in Python ([[SharedOperations]]), but for
    * literals and what depends on the values.
    */
  private def operation(intrinsic: BeIntrinsic, call: BeFunctionCall, scope: PythonScope): String = {
    def receiver = operand(call.receiver.get, scope)

    (intrinsic, call.arguments) match {
      case (output, _) if SystemFunctionality.intrinsics(output) => print(call, scope)
      case (BeIntrinsic.ToBoolean, Seq(number)) if Set(BeDataType.Int, BeDataType.Numeric)(number.staticInformationExpression.staticType) => s"${operand(number, scope)} != 0"
      // `input()` for an empty prompt.
      case (BeIntrinsic.ReadLine, Seq(BeUseValue(BeDataValueLiteral(raw), _))) if StringLiteral.isQuoted(raw) && StringLiteral.content(raw).isEmpty => written(call, scope, Nil)
      // The library's names follow the program's human language.
      case (BeIntrinsic.Robot, arguments) => s"${RobotFunctionality.moduleName}.${styled(call.signature.name)}(${arguments.map(value(_, scope)).mkString(", ")})"
      case (BeIntrinsic.TextSlice, text +: bounds) => slice(operand(text, scope), bounds, TextIntrinsics.isToEnd(call), scope)
      case (BeIntrinsic.ListSlice, bounds) => slice(receiver, bounds, ListFunctionality.isLengthOfReceiver(bounds(1), call), scope)
      case (BeIntrinsic.ListOf, _) => typedArguments(call, scope).mkString("[", ", ", "]")
      case (BeIntrinsic.ListFilled, Seq(length, _)) => s"[${typedArguments(call, scope)(1)}] * ${operand(length, scope)}"
      case (BeIntrinsic.ListTable, Seq(_, columns, _)) =>
        val arguments = typedArguments(call, scope)
        s"[[${arguments(2)}] * ${operand(columns, scope)} for _ in range(${arguments.head})]"
      case (BeIntrinsic.ListRemoveAt, _) if removal(call).nonEmpty => removal(call).map {
        // Python's removals without a position, each with its method ([[ListIntrinsics.removalMethod]]).
        case (ListFunctionality.Removal.First(removed), method) => s"$receiver.$method(${typedValue(removed, ListFunctionality.elementOf(call.receiver.get), scope)})"
        case (ListFunctionality.Removal.Last, method) => s"$receiver.$method()"
      }.mkString
      case (BeIntrinsic.Error, arguments) if ErrorFunctionality.made(call).nonEmpty => s"${callName(call, scope)}(${arguments.map(value(_, scope)).mkString(", ")})"
      // An error is shown by its message.
      case (BeIntrinsic.Error, _) => s"str(${value(call.receiver.get, scope)})"
      case (BeIntrinsic.SetOf, items) => if items.isEmpty then "set()" else items.map(value(_, scope)).mkString("{", ", ", "}")
      case (BeIntrinsic.DictOf, _) => DictFunctionality.entries(call).map((key, entry) => s"${value(key, scope)}: ${value(entry, scope)}").mkString("{", ", ", "}")
      case _ => written(call, scope)
    }
  }

  /** `call` in the form its operation has in Python. */
  private def written(call: BeFunctionCall, scope: PythonScope): String = {
    val arguments = if ListFunctionality.isListOperation(call.signature) then typedArguments(call, scope) else call.arguments.map(value(_, scope))
    written(call, scope, call.receiver.map(operandWritten(_, scope)).toSeq ++ call.arguments.zip(arguments).map((argument, alone) =>
      new FormWriter.Written(alone, operand(argument, scope), operandOf(_, _, argument, scope))))
  }

  private def written(call: BeFunctionCall, scope: PythonScope, operands: Seq[FormWriter.Written]): String =
    SharedOperations.of(call).flatMap(form(_, call)).flatMap(forms(_, operands))
      .getOrElse(throw IllegalArgumentException(s"${call.signature.universalName} has no Python form."))

  /** The form `operation` has for `call`: Python's operators on sets take sets only, its methods any items. */
  private def form(operation: SharedOperation, call: BeFunctionCall): Option[SourceForm] = operation.written(Python) match {
    case Some(_: SourceForm.Operator) if SetFunctionality.isSetOperation(call.signature) && !call.arguments.forall(SetFunctionality.isSet) =>
      operation.methods(Python).headOption.map(SourceForm.Method(_))
    case written => written
  }

  private def operandWritten(expression: BeExpression, scope: PythonScope): FormWriter.Written =
    new FormWriter.Written(value(expression, scope), operand(expression, scope), operandOf(_, _, expression, scope))

  /** Argument `index` of the binary operator `outer`, without parentheses where precedence makes them redundant
    * ([[OperatorIntrinsics.bare]]).
    */
  private def operandOf(outer: String, index: Int, expression: BeExpression, scope: PythonScope): String =
    if OperatorIntrinsics.bare(outer, index, expression) then value(expression, scope) else operand(expression, scope)

  /** A list's new items and positions, converted to their input's type. */
  private def typedArguments(call: BeFunctionCall, scope: PythonScope): List[String] =
    call.signature.inputs.map(input => typedValue(call.parameterValueMap(input), input.variableType, scope))

  private def removal(call: BeFunctionCall): Option[(ListFunctionality.Removal, String)] =
    ListFunctionality.removal(call).flatMap(found => ListIntrinsics.removalMethod(Python, found).map(found -> _))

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

  private def callName(call: BeFunctionCall, scope: PythonScope): String = {
    val definition = call.signature

    definition.kind match {
      case BeFunctionKind.Function(_) | BeFunctionKind.Operator(_, _) => calledName(definition.name)
      case BeFunctionKind.Method(_, _) => call.receiver.map(operand(_, scope)).mkString + "." + memberName(definition.name, definition.visibility)
      case BeFunctionKind.StaticMethod(owner, _) => className(owner.name) + "." + memberName(definition.name, definition.visibility)
      case BeFunctionKind.Constructor(_) => call.receiver match {
        case Some(BeNewInstance(made)) => className(made.name)
        case _ => "super().__init__"
      }
    }
  }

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
    val written = SharedOperations.operator(symbol, ofText = joinsText).flatMap(_.written(Python)).flatMap(forms(_, arguments.map(FormWriter.Written(_))))
      .getOrElse(throw IllegalArgumentException(s"The operator $symbol has no Python form for ${arguments.size} values."))
    // `math.fmod` and a power return a decimal.
    if Set("fmod", "**")(symbol) && call.staticInformationExpression.staticType == BeDataType.Int then s"int($written)" else written
  }
}
