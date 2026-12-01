package it.evadid.vm.conversion.expressionpython


import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.printing.{GenericJavaLikeStringPrinter, ModuleLayout}
import it.evadid.vm.conversion.printing.GenericJavaLikeStringPrinter.PythonSeparation
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.types.BeDataValueUnit
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.modules.{ListFunctionality, TextFunctionality}

case class BeExpressionToPythonString
(language: HumanLanguage, skipUnparsable: Boolean)
  extends GenericJavaLikeStringPrinter(
    Python, language, PythonSeparation(), skipUnparsable
  ) {

  override protected def currentInstanceName: String = "self"
  /** `__name` for private and `_name` for protected members; Python cannot show package-private ones, which its
    * state's meta information keeps.
    */
  override protected def memberName(name: it.evadid.vm.naming.BeEntityName, visibility: it.evadid.vm.code.defining.BeVisibility): String =
    (visibility match {
      case it.evadid.vm.code.defining.BeVisibility.Private => "__"
      case it.evadid.vm.code.defining.BeVisibility.Protected => "_"
      case _ => ""
    }) + entityName(name)
  override protected def constructorCallPrefix: String = ""
  override protected def callName(call: BeFunctionCall): String =
    if call.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.Print) then "print"
    else if it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand.isTurtleMethod(call.funcDef) then
      "turtle." + BeExpressionToPythonString.standardTurtleNames.getOrElse(entityName(call.funcDef.functionTypeInfo.displayName), entityName(call.funcDef.functionTypeInfo.displayName))
    else if it.evadid.vm.modules.BeModules.qualifiedName(call.funcDef).nonEmpty then
      it.evadid.vm.modules.BeModules.qualifiedName(call.funcDef).get + "." + entityName(call.funcDef.functionTypeInfo.displayName)
    else super.callName(call)
  override protected def functionDeclaration(function: BeDefineFunction, parameters: String, outputType: String): String =
    function.functionTypeInfo.funcType match {
      case BeDefineFunction.Constructor => s"def __init__$parameters:"
      case BeDefineFunction.StaticMethod => "@staticmethod\n" + super.functionDeclaration(function, parameters, outputType)
      case _ => super.functionDeclaration(function, parameters, outputType)
    }

  override protected def formatFunctionParameters(function: BeDefineFunction): String = {
    val explicit = formatFunctionParameters(function.inputs)
    if function.functionTypeInfo.funcType == BeDefineFunction.Method || function.functionTypeInfo.funcType == BeDefineFunction.Constructor then
      "(self" + (if function.inputs.isEmpty then ")" else ", " + explicit.drop(1))
    else explicit
  }

  override def forDefinition(definition: BeDefineStructure): String = definition match {
    case function: BeDefineFunction =>
      val previous = declared
      val parameters = function.inputs.map(input => entityName(input.name)).toSet
      // A function assigns module variables (as in the shared tree); Python needs `global` for that.
      val globals = ModuleLayout.assigned(function.body).map(variable => entityName(variable.name))
        .distinct.filter(name => moduleVariables(name) && !parameters(name))
      // Parameters are annotated in the signature; names declared `global` cannot be annotated.
      declared = parameters ++ globals
      val printed = if globals.isEmpty then function else function.copy(body = function.body.copy(body =
        it.evadid.vm.code.errors.BeExpressionUnsupported(s"global ${globals.mkString(", ")}", Some(Python)) +: function.body.body))
      try super.forDefinition(printed) finally declared = previous
    // The class body runs before the class exists, so its static attributes read earlier ones by their plain names.
    // A value that calls a method of the class may need the class itself (the method reads `Main.seed`): from the first
    // such attribute on, attributes are declared in the class and assigned right after it, in Java's order.
    case owner: it.evadid.vm.code.defining.BeDefineClass if owner.staticAttributes.nonEmpty =>
      val own = owner.name.universalInterpretation()
      val (inBody, after) = owner.staticAttributes.span(attribute => !attribute.initValue.exists(_.subtree.exists {
        case call: it.evadid.vm.code.usage.BeFunctionCall => call.funcDef.functionTypeInfo.isMethodInClass.exists(_.name.universalInterpretation() == own)
        case _ => false
      }))
      val plain = inBody.map(attribute => attribute.copy(initValue = attribute.initValue.map(value =>
        BeExpression.rewritten(value) {
          case it.evadid.vm.code.usage.BeMemberAccess(it.evadid.vm.code.usage.BeClassReference(name), member)
              if name.universalInterpretation() == own =>
            BeUseValue(it.evadid.vm.types.BeUseValueReference(member), Some(member))
        }))) ++ after.map(_.copy(initValue = None))
      classVariables = plain.toSet
      val definition = try super.forDefinition(owner.copy(staticAttributes = plain)) finally classVariables = Set.empty
      val assignments = after.flatMap(attribute => attribute.initValue.map(value => forExpression(
        it.evadid.vm.code.usage.BeAssignMember(it.evadid.vm.code.usage.BeClassReference(owner.name), attribute.copy(initValue = None), value))))
      (definition +: assignments).mkString("\n")
    case variable @ BeDefineVariable(name, variableType, initValue, _) =>
      declared += entityName(name)
      // A static attribute is annotated ClassVar[T], so it reads back as the class's own, not an instance default.
      val typeText = variableType.formatTypeForDisplay.getInLanguage(Python)
      defineVariableLine(memberName(name, variable.visibility), if classVariables(variable) then s"ClassVar[$typeText]" else typeText, initValue)
    case _ => super.forDefinition(definition)
  }

  private def multiLine(raw: String): Option[String] = it.evadid.vm.conversion.parsed.SourceLiterals.unquoted(raw.trim).filter(text =>
    text.contains('\n') && !text.contains("\"\"\"") && !text.endsWith("\"") && !text.contains('\\') &&
      text.forall(char => char == '\n' || char == '\t' || !char.isControl))

  override def forOther(other: BeExpression): String = other match {
    case call: BeFunctionCall if ListFunctionality.isListOperation(call.funcDef) => listOperation(call)
    case call: BeFunctionCall if TextFunctionality.isTextOperation(call.funcDef) => textOperation(call)
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.Pi) => "math.pi"
    // Python's `round` rounds halves to even; the shared rounding goes up.
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.RoundHalfUp) =>
      s"math.floor(${forValue(call.arguments.head)} + 0.5)"
    case BeUseValue(BeDataValueUnit(), _) => "None"
    // Strings print double-quoted whatever their source spelling, so '…' and "…" convert alike.
    // A text of several lines reads best as one, in triple quotes, when it needs no escapes there.
    case BeUseValue(it.evadid.vm.types.BeDataValueLiteral(raw), _) if multiLine(raw).nonEmpty => s"\"\"\"${multiLine(raw).get}\"\"\""
    case BeUseValue(it.evadid.vm.types.BeDataValueLiteral(raw), _) if raw.startsWith("'") && it.evadid.vm.types.StringLiteral.isQuoted(raw) =>
      it.evadid.vm.types.StringLiteral.quote(it.evadid.vm.types.StringLiteral.content(raw))
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.PrintErr) =>
      s"print(${(call.arguments.map(forValue) :+ "file=sys.stderr").mkString(", ")})"
    case call: BeFunctionCall if call.isOperator =>
      formatOperatorCall(call)
    case _ =>
      super.forOther(other)
  }

  /** Python lists: `[a, b]`, `[v] * n`, `xs[i]`, `xs[i] = v`, `xs.append(v)` and `len(xs)`. */
  private def listOperation(call: BeFunctionCall): String = {
    val arguments = call.arguments.map(forValue)
    def list = forOperand(call.target.receiver.get)
    call.funcDef.intrinsic.get match {
      case BeIntrinsic.ListOf => arguments.mkString("[", ", ", "]")
      case BeIntrinsic.ListFilled => s"[${arguments(1)}] * ${forOperand(call.arguments.head)}"
      case BeIntrinsic.ListGet => s"$list[${arguments.head}]"
      case BeIntrinsic.ListSet => s"$list[${arguments.head}] = ${arguments(1)}"
      case BeIntrinsic.ListAppend => s"$list.append(${arguments.head})"
      case BeIntrinsic.ListLength => s"len($list)"
      case BeIntrinsic.ListContains => s"${forOperand(call.arguments.head)} in $list"
      case BeIntrinsic.ListIndexOf => s"index_of(${forValue(call.target.receiver.get)}, ${arguments.head})"
      case BeIntrinsic.ListRemoveAt => s"$list.pop(${arguments.head})"
      case BeIntrinsic.ListInsert => s"$list.insert(${arguments.head}, ${arguments(1)})"
      case other => throw IllegalArgumentException(s"$other is not a list operation")
    }
  }

  /** Python texts: `len(t)`, `t[i]`, `t.upper()`, `t.lower()`, `t.strip()` and `part in t`. */
  private def textOperation(call: BeFunctionCall): String = {
    val arguments = call.arguments.map(forValue)
    def text = forOperand(call.target.receiver.get)
    call.funcDef.intrinsic.get match {
      case BeIntrinsic.TextLength => s"len($text)"
      case BeIntrinsic.TextLetter => s"$text[${arguments.head}]"
      case BeIntrinsic.TextUpperCase => s"$text.upper()"
      case BeIntrinsic.TextLowerCase => s"$text.lower()"
      case BeIntrinsic.TextTrim => s"$text.strip()"
      case BeIntrinsic.TextContains => s"${forOperand(call.arguments.head)} in $text"
      case BeIntrinsic.TextSplit => s"$text.split(${arguments.head})"
      case other => throw IllegalArgumentException(s"$other is not a text operation")
    }
  }

  private def formatOperatorCall(call: BeFunctionCall): String = {
    val symbol = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
    def isText(value: BeExpression) = value.staticInformationExpression.staticType == it.evadid.vm.types.BeDataType.String
    // Python joins text only with text, so other values in a text `+` are converted with str().
    val joinsText = symbol == "+" && call.arguments.exists(isText)
    val args = call.arguments.map(value => if joinsText && !isText(value) then s"str(${forValue(value)})" else forOperand(value))
    symbol match {
      case "quotient" => s"ieee_divide(${args.mkString(", ")})"
      case "fmod" => s"math.fmod(${args.mkString(", ")})"
      case "not" =>
        s"not ${args.headOption.getOrElse("")}"
      case _ if args.size >= 2 =>
        args.mkString(s" $symbol ")
      case _ if args.size == 1 =>
        s"$symbol${args.head}"
      case _ =>
        super.forOther(call)
    }
  }

  /** Python cannot annotate a loop counter and its `range` counts with `int`s, so a `float` counter (Java's
    * `for (double d = 0; …)`) is declared just before the loop, which the reader reads as the counter's type.
    */
  override protected def countingLoop(loop: it.evadid.vm.code.controlStructures.BeFor, start: String, end: String): String = {
    val name = entityName(loop.variable.name)
    val counterType = loop.variable.variableType
    val annotation = Option.when(!declared(name) && counterType == it.evadid.vm.types.BeDataType.Numeric)(
      s"$name: ${counterType.formatTypeForDisplay.getInLanguage(Python)}\n")
    declared += name
    annotation.getOrElse("") + super.countingLoop(loop, start, end)
  }

  override protected def forEachLoop(loop: it.evadid.vm.code.controlStructures.BeForEach, list: String): String = {
    declared += entityName(loop.variable.name)
    indentedBlock(s"for ${entityName(loop.variable.name)} in $list:", loop.body)
  }

  override protected def assignToFunctionPar(parName: String, parType: String, parValue: BeExpression): String = {
    // Positional call args (same as Java). Named "par = value" is not parsed by
    // bound by the Python conversion and would drop Snap slot literals on reload.
    forValue(parValue)
  }

  /** The static attributes of the class being printed. */
  private var classVariables = Set.empty[BeDefineVariable]

  /** Names already annotated in the current scope: a variable's type hint is printed once. */
  private var declared = Set.empty[String]
  private var renderingDepth = 0

  /** Variables declared or assigned by module-level statements of the program being printed. */
  private var moduleVariables = Set.empty[String]

  override def forExpression(expression: BeExpression): String = {
    if renderingDepth == 0 then {
      declared = Set.empty
      moduleVariables = expression match {
        case it.evadid.vm.code.others.BeStartProgram(Some(body)) => body.body.flatMap {
          case variable: BeDefineVariable => Some(variable)
          case it.evadid.vm.code.usage.BeAssignVariable(target, _) => Some(target)
          case _ => None
        }.map(variable => entityName(variable.name)).toSet
        case _ => Set.empty
      }
    }
    renderingDepth += 1
    try super.forExpression(expression) finally renderingDepth -= 1
  }

  override protected def assignToDefinedVar(varName: String, varType: String, varValue: BeExpression): String = {
    val renderedValue = forValue(varValue)
    val first = !declared(varName)
    declared += varName
    if (renderedValue.trim.startsWith("lambda ") || !first) s"$varName = $renderedValue"
    else s"$varName: $varType = $renderedValue"
  }

  override protected def defineVariableLine(nameStr: String, variableTypeString: String, initValue: Option[BeExpression]): String = {
    if (initValue.isEmpty) s"$nameStr: $variableTypeString"
    else s"$nameStr: $variableTypeString = ${forValue(initValue.get)}"
  }

  override protected def defineClassLine(nameStr: String): String =
    s"class $nameStr:"

  /** Functions without a result read as void when parsed back, so they need no `-> None`. */
  override protected def defineFunctionLine(nameStr: String, parStr: String, outputTypeStr: String): String =
    if outputTypeStr == BeExpressionToPythonString.noResult then s"def $nameStr$parStr:"
    else s"def $nameStr$parStr -> $outputTypeStr:"

  override protected def formatFunctionParameters(inputs: List[BeDefineVariable]): String =
    inputs.map(variable =>
      s"${entityName(variable.name)}: ${variable.variableType.formatTypeForDisplay.getInLanguage(Python)}"
    ).mkString("(", ", ", ")")

  override protected def repetitionLine(amount: String): String = s"for _ in range($amount):"

  override protected def namedRangeLine(varName: String, start: String, end: String, down: Boolean): String = {
    val minusOne = """^(.+)\s-\s1$""".r
    val plusOne = """^(.+)\s\+\s1$""".r
    if down then end match {
      case literal if literal.toIntOption.nonEmpty => s"for $varName in range($start, ${literal.toInt - 1}, -1):"
      case plusOne(stop) => s"for $varName in range($start, ${stop.trim}, -1):"
      case _ => s"for $varName in range($start, $end - 1, -1):"
    }
    else (start, end) match {
      case ("0", minusOne(stop)) => s"for $varName in range(${stop.trim}):"
      case ("0", digits) if digits.toIntOption.nonEmpty => s"for $varName in range(${digits.toInt + 1}):"
      case (_, last) if last.toIntOption.nonEmpty => s"for $varName in range($start, ${last.toInt + 1}):"
      case (_, minusOne(stop)) => s"for $varName in range($start, ${stop.trim}):"
      case _ => s"for $varName in range($start, $end + 1):"
    }
  }

  override protected def blockBody(rendered: String): String =
    if rendered.trim.isEmpty then "pass"
    else if rendered.linesIterator.map(_.trim).forall(line => line.isEmpty || line.startsWith("#")) then
      rendered.stripLineEnd + "\npass"
    else rendered

}

object BeExpressionToPythonString {
  /** Canonical turtle names that Python's standard `turtle` module spells differently. */
  private[vm] val standardTurtleNames: Map[String, String] = Map("pen_up" -> "penup", "pen_down" -> "pendown")

  /** How the printer spells a missing result type. */
  private val noResult: String = it.evadid.vm.types.BeDataType.Unit.formatTypeForDisplay.getInLanguage(Python)
}
