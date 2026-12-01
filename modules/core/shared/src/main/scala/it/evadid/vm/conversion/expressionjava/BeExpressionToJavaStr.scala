package it.evadid.vm.conversion.expressionjava

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.parsing.source.SourceText.indent
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, JavaScript, ProgrammingLanguage}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.code.abstractions.{BeControlStructure, BeDefineStructure, BeExpression}
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeRepeatNr, BeSequence}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.errors.{BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.dependencies.{JavaTurtleLibrary, KnownDependencies}
import it.evadid.vm.conversion.printing.{EntryFunction, GenericJavaLikeStringPrinter, ModuleLayout}
import it.evadid.vm.conversion.printing.GenericJavaLikeStringPrinter.{JavaScriptSeparation, JavaSeparation}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.naming.NamingStyle.SnakeCase
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.vm.modules.{ListFunctionality, TextFunctionality}

/** Java prints a program as its object classes followed by `class Main`, whose static members hold the
  * module and whose `main` runs the main sequence ([[ModuleLayout]]). A program that only defines classes and starts
  * one's static `main` ([[EntryFunction.entryClass]]) prints just its classes, that `main` as `main(String[] args)`.
  * JavaScript keeps loose statements.
  */
case class BeExpressionToJavaStr(language: HumanLanguage, skipUnparsable: Boolean, targetLanguage: ProgrammingLanguage = Java)
  extends GenericJavaLikeStringPrinter(
    targetLanguage,
    language,
    if (targetLanguage == JavaScript) JavaScriptSeparation() else JavaSeparation(),
    skipUnparsable
  ) {

  // A printer owns one rendering. Declarations are tracked per function/class scope.
  private var declared = Set.empty[String]
  private var renderingDepth = 0
  private var moduleFunctions = Set.empty[String]
  private var insideMain = false
  private var usedNames = Set.empty[String]
  private var repeatDepth = 0
  /** Counters of counting loops, which Java declares as `int`. */
  private var loopCounters = Set.empty[BeDefineVariable]
  /** The class whose static `main` is the program's start, when the program is only classes. */
  private var entryClass = Option.empty[BeDefineClass]
  /** The class being printed, whose static members its code names without the class, and the names of the current
    * method's parameters and locals, which hide those members.
    */
  private var ownClass = Option.empty[BeEntityName]
  private var localNames = Set.empty[String]
  private def isOwnStatic(owner: BeEntityName, member: BeDefineVariable): Boolean = targetLanguage == Java &&
    ownClass.exists(_.universalInterpretation() == owner.universalInterpretation()) && !localNames(javaName(member))

  private def javaName(variable: BeDefineVariable): String = entityName(variable.name)
  private def javaType(variable: BeDefineVariable): String = variable.variableType.formatTypeForDisplay.getInLanguage(targetLanguage)
  override def forExpression(expression: BeExpression): String = {
    if renderingDepth == 0 then prepare(expression)
    renderingDepth += 1
    try expression match {
      case program: BeStartProgram if renderingDepth == 1 && targetLanguage == Java => module(program)
      case sequence: BeSequence if targetLanguage == Java && sequence.body.exists(node => node.isInstanceOf[BeFor] || node.isInstanceOf[BeForEach]) =>
        countersDeclared(sequence)
      case _ => super.forExpression(expression)
    } finally renderingDepth -= 1
  }

  private def prepare(expression: BeExpression): Unit = {
    declared = Set.empty
    insideMain = false
    entryClass = None
    repeatDepth = 0
    val statements = expression match {
      case BeStartProgram(Some(body)) => body.body
      case body: BeSequence => body.body
      case definition: BeDefineFunction => List(definition)
      case _ => Nil
    }
    val nodes = expression.subtree
    loopCounters = nodes.collect { case loop: it.evadid.vm.code.controlStructures.BeFor => loop.variable }.toSet
    if targetLanguage == Java && statements.exists {
        case definition: BeDefineClass => definition.name.universalInterpretation() == "turtle"
        case _ => false
      } && nodes.exists {
        case call: BeFunctionCall => TurtleCommand.isTurtleMethod(call.funcDef)
        case _ => false
      } then throw ProgrammingConversionException.unsupported(
        "A user class named Turtle conflicts with the Java turtle library. Rename the class before conversion.")
    usedNames = nodes.collect { case variable: BeDefineVariable => javaName(variable) }.toSet
    if targetLanguage == Java && statements.exists {
      case definition: BeDefineClass => className(definition.name) == "WorkbookMath"
      case _ => false
    } && KnownDependencies.requiredBy(expression).contains(KnownDependencies.modulo) then
      throw ProgrammingConversionException.unsupported("The class WorkbookMath conflicts with the Java arithmetic helper.")
    moduleFunctions = statements.collect { case definition: BeDefineFunction if definition.functionTypeInfo.isMethodInClass.isEmpty =>
      definition.functionTypeInfo.displayName.universalInterpretation()
    }.toSet
  }

  /** Object classes, then `class Main` with static fields and methods and the `main` entry point. */
  private def module(whole: BeStartProgram): String = {
    entryClass = EntryFunction.entryClass(whole)
    if entryClass.nonEmpty then classes(whole) else moduleClass(whole)
  }

  private def imports(whole: BeStartProgram): Option[String] = Option.when(whole.subtree.exists {
    case call: BeFunctionCall => ListFunctionality.isListOperation(call.funcDef)
    case variable: BeDefineVariable => variable.variableType.isInstanceOf[BeDataType.ListType]
    case _ => false
  })(BeExpressionToJavaStr.listImports)

  /** A program of classes only, started by one class's static `main`. */
  private def classes(whole: BeStartProgram, all: Boolean = false): String = {
    val body = whole.startSequence.toSeq.flatMap(_.body)
    val definitions = (if all then body else body.dropRight(1)).map(forExpression)
    (imports(whole).toVector ++ definitions).mkString("\n\n")
  }

  private def moduleClass(whole: BeStartProgram): String = {
    // The entry function is Java's `main`: its body runs after startup's other statements, its variables stay locals.
    val (program, entryBody) = EntryFunction.split(whole)
    // Java's `main(String[] unusableArgs)` is the program's start; a function main that is not the entry function (it
    // takes parameters, or is not what startup calls last, as Python's uncalled `def main()`) is an overload of it.
    // Two functions of one name and the same parameter types (Python redefining one) have no Java form.
    program.startSequence.toSeq.flatMap(_.body).collect { case definition: BeDefineFunction => definition }
      .groupBy(definition => entityName(definition.functionTypeInfo.displayName) -> definition.inputs.map(_.variableType))
      .collectFirst { case ((name, _), definitions) if definitions.size > 1 => name }
      .foreach(name => throw ProgrammingConversionException.unsupported(s"Java cannot define the function $name twice with the same parameters."))
    val layout = ModuleLayout.of(program)
    // Classes alone (and no start) need no module class: their text is the program.
    if entryBody.isEmpty && layout.main.isEmpty && layout.module.forall(EntryFunction.isClassLike) &&
      layout.module.exists(node => node.isInstanceOf[BeDefineClass] || EntryFunction.declaresType(node)) then return classes(whole, all = true)
    if layout.module.exists {
      case owner: BeDefineClass => className(owner.name) == "Main"
      case _ => false
    } then throw ProgrammingConversionException.unsupported("A class Main next to module code has no Java form: Java keeps the module in class Main.")
    declared = layout.module.collect {
      case BeAssignVariable(target, _) => javaName(target)
      case variable: BeDefineVariable => javaName(variable)
    }.toSet
    insideMain = true
    final case class Parts(classes: Vector[String] = Vector.empty, fields: Vector[String] = Vector.empty,
        methods: Vector[String] = Vector.empty, comments: Vector[String] = Vector.empty) {
      def withComments(text: String): String = (comments :+ text).mkString("\n")
    }
    // Comments stay with the item that follows them.
    val parts = layout.module.foldLeft(Parts()) {
      case (parts, comment: BeSingleLineComment) => parts.copy(comments = parts.comments :+ forExpression(comment))
      case (parts, declaration) if EntryFunction.declaresType(declaration) =>
        parts.copy(classes = parts.classes :+ parts.withComments(forExpression(declaration)), comments = Vector.empty)
      case (parts, definition: BeDefineClass) =>
        insideMain = false
        try parts.copy(classes = parts.classes :+ parts.withComments(forExpression(definition)), comments = Vector.empty)
        finally insideMain = true
      case (parts, BeAssignVariable(target, value)) =>
        parts.copy(fields = parts.fields :+ parts.withComments(s"static ${javaType(target)} ${javaName(target)} = ${forValue(value)};"), comments = Vector.empty)
      case (parts, variable: BeDefineVariable) =>
        parts.copy(fields = parts.fields :+ parts.withComments(s"static ${forDefinition(variable)};"), comments = Vector.empty)
      case (parts, other) =>
        parts.copy(methods = parts.methods :+ parts.withComments(forExpression(other)), comments = Vector.empty)
    }
    val body = forExpression(BeSequence.optionalBody((layout.main ++ entryBody).toList)).trim
    val main = s"public static void main(String[] unusableArgs) {\n${indent(body)}\n}"
    val groups = Seq(parts.fields.mkString("\n")).filter(_.nonEmpty) ++ parts.methods :+ main
    // Libraries (Turtle, WorkbookMath, …) are dependencies, not classes of the program: the state lists them in its
    // `availableDependencies`, and a project download adds their files (JavaProjectExport.libraryFiles).
    (imports(whole).toVector ++ parts.classes :+ s"class Main {\n${indent(groups.mkString("\n\n"))}\n}").mkString("\n\n")
  }

  override def forDefinition(definition: BeDefineStructure): String = definition match {
    case function: BeDefineFunction =>
      val (previous, previousLocals) = (declared, localNames)
      declared = previous ++ function.inputs.map(javaName)
      localNames = (function.inputs ++ function.body.subtree.collect { case variable: BeDefineVariable => variable } ++
        ModuleLayout.assigned(function.body)).map(javaName).toSet
      try super.forDefinition(function) finally { declared = previous; localNames = previousLocals }
    case variable: BeDefineVariable =>
      declared += javaName(variable)
      super.forDefinition(variable)
    case owner: BeDefineClass if targetLanguage == Java =>
      val (previous, previousClass) = (declared, ownClass)
      declared = owner.attributes.map(javaName).toSet
      ownClass = Some(owner.name)
      try {
        val fields = owner.staticAttributes.map(attribute => modifier(attribute.visibility) + "static " + forDefinition(attribute) + ";") ++
          owner.attributes.map(attribute => modifier(attribute.visibility) + forDefinition(attribute) + ";")
        val methods = owner.methods.map(forExpression)
        val groups = Seq(fields.mkString("\n")).filter(_.nonEmpty) ++ methods
        s"${modifier(owner.visibility)}class ${className(owner.name)} {\n${indent(groups.mkString("\n\n"))}\n}"
      } finally { declared = previous; ownClass = previousClass }
    case _ => super.forDefinition(definition)
  }

  override def forControlStructure(structure: BeControlStructure): String = structure match {
    case _: BeRepeatNr =>
      repeatDepth += 1
      try super.forControlStructure(structure) finally repeatDepth -= 1
    case _ => super.forControlStructure(structure)
  }

  override protected def callName(call: BeFunctionCall): String = call.funcDef.intrinsic match {
    case None if targetLanguage == Java && call.target.isInstanceOf[BeCallTarget.StaticMethod] && ownClass.exists(owner =>
        call.funcDef.functionTypeInfo.isMethodInClass.exists(_.name.universalInterpretation() == owner.universalInterpretation())) =>
      entityName(call.funcDef.functionTypeInfo.displayName)
    case Some(BeIntrinsic.Print) => "System.out.println"
    case Some(BeIntrinsic.PrintErr) => "System.err.println"
    case Some(BeIntrinsic.Turtle) => "Turtle." + JavaTurtleLibrary.methodName(call.funcDef)
    case Some(intrinsic) if KnownDependencies.javaCall(intrinsic).nonEmpty => KnownDependencies.javaCall(intrinsic).get
    case _ if call.target.isInstanceOf[BeCallTarget.Function] && !insideMain &&
        moduleFunctions(call.funcDef.functionTypeInfo.displayName.universalInterpretation()) =>
      "Main." + entityName(call.funcDef.functionTypeInfo.displayName)
    case _ => super.callName(call)
  }

  /** Java's access modifier of a class member: none for package-private ones, as for anything printed in other languages. */
  private def modifier(visibility: BeVisibility): String = if targetLanguage != Java then "" else visibility match {
    case BeVisibility.Public => "public "
    case BeVisibility.Protected => "protected "
    case BeVisibility.Private => "private "
    case BeVisibility.Package => ""
  }

  override protected def functionDeclaration(function: BeDefineFunction, parameters: String, outputType: String): String = {
    val member = if function.functionTypeInfo.isMethodInClass.nonEmpty then modifier(function.visibility) else ""
    function.functionTypeInfo.funcType match {
      case BeDefineFunction.Constructor =>
        val owner = function.functionTypeInfo.isMethodInClass.getOrElse(throw IllegalArgumentException("Constructor requires an owning class."))
        s"$member${className(owner.name)}$parameters {"
      case BeDefineFunction.StaticMethod if function.inputs.isEmpty && EntryFunction.isMainName(function.functionTypeInfo.displayName) &&
          entryClass.exists(owner => function.functionTypeInfo.isMethodInClass.exists(_.name == owner.name)) =>
        "public static void main(String[] unusableArgs) {"
      case BeDefineFunction.StaticMethod => member + "static " + super.functionDeclaration(function, parameters, outputType)
      case BeDefineFunction.Function if insideMain && targetLanguage == Java => "static " + super.functionDeclaration(function, parameters, outputType)
      case _ => member + super.functionDeclaration(function, parameters, outputType)
    }
  }

  override protected def defineFunctionLine(nameStr: String, parStr: String, outputTypeStr: String): String = {
    if (targetLanguage == JavaScript) s"function $nameStr$parStr {"
    else s"$outputTypeStr $nameStr$parStr {"
  }

  override protected def formatFunctionParameters(inputs: List[BeDefineVariable]): String =
    if (targetLanguage == JavaScript) inputs.map(_.name.getNameIn(language, SnakeCase)).mkString("(", ", ", ")")
    else super.formatFunctionParameters(inputs)

  /** Nested repeats need distinct counters that no program variable uses. */
  override protected def repetitionLine(amount: String): String = {
    val counter = (Iterator("i", "j", "k", "m", "n") ++ Iterator.from(1).map("i" + _)).filterNot(usedNames).drop(repeatDepth - 1).next()
    s"for (int $counter = 0; $counter < $amount; $counter++) {"
  }

  /** A sequence whose later statements read a loop's counter, which Python keeps after the loop: the counter is
    * declared before the loop with its type's default (Java requires a value), and the loop copies into it.
    */
  private def countersDeclared(sequence: BeSequence): String = {
    def usedLater(index: Int, loopVariable: BeDefineVariable) = !declared(javaName(loopVariable)) && sequence.body.drop(index + 1).exists(_.subtree.exists {
      case BeUseValue(BeUseValueReference(variable), _) => javaName(variable) == javaName(loopVariable)
      case BeAssignVariable(variable, _) => javaName(variable) == javaName(loopVariable)
      case _ => false
    })
    val lines = sequence.body.zipWithIndex.flatMap {
      case (loop: BeFor, index) if usedLater(index, loop.variable) =>
        Seq(forStatement(BeAssignVariable(loop.variable, BeUseValue(BeDataValueLiteral("0"), None))), forStatement(loop))
      case (loop: BeForEach, index) if usedLater(index, loop.variable) && defaultValue(loop.variable.variableType).nonEmpty =>
        Seq(forStatement(BeAssignVariable(loop.variable, BeUseValue(BeDataValueLiteral(defaultValue(loop.variable.variableType).get), None))),
          forStatement(loop))
      case (statement, _) => Seq(forStatement(statement))
    }
    it.evadid.core.util.CodeStringBuilderMutable().appendAllAsLines(lines).toString
  }

  /** The counter keeps its type (`for (double d = 0; …)`; an untyped one counts as `double`). Java scopes a loop's own
    * counter to the loop, so a variable declared before it, which keeps its last value afterwards as in Python, is
    * counted with a fresh counter copied into it at the start of each pass; the reader reads that form back.
    */
  override protected def countingLoop(loop: BeFor, start: String, end: String): String = {
    val name = javaName(loop.variable)
    val down = countsDown(start, end, loop.direction)
    if targetLanguage != Java then super.countingLoop(loop, start, end)
    else if !declared(name) then {
      val counterType = loop.variable.variableType match {
        case BeDataType.Int => "int"
        case BeDataType.Numeric => "double"
        case _ => "double"
      }
      typedRange(counterType, name, start, end, down, loop.body)
    } else {
      val counter = Iterator.from(2).map(index => s"$name$index").filterNot(candidate => usedNames(candidate) || declared(candidate)).next()
      val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(loop.variable.copy(name = BeEntityName.fromCodeString(counter),
        initValue = None)), None))
      typedRange("int", counter, start, end, down, loop.body.copy(body = copy +: loop.body.body))
    }
  }

  /** The value a variable is declared with before a loop sets it: Java needs one. */
  private def defaultValue(variableType: BeDataType): Option[String] = variableType match {
    case BeDataType.Int | BeDataType.Numeric => Some("0")
    case BeDataType.Boolean => Some("False")
    case BeDataType.String => Some("\"\"")
    case _ => None
  }

  /** Java's `for (T item : list)`, with the item type spelled in Java. As for counting loops, an item variable declared
    * before the loop, which keeps the last item afterwards as in Python, takes a fresh item copied into it.
    */
  override protected def forEachLoop(loop: BeForEach, list: String): String = {
    val name = javaName(loop.variable)
    val itemType = loop.variable.variableType.formatTypeForDisplay.getInLanguage(Java)
    if targetLanguage != Java then super.forEachLoop(loop, list)
    else if !declared(name) then indentedBlock(s"for ($itemType $name : $list) {", loop.body)
    else {
      val item = Iterator.from(2).map(index => s"$name$index").filterNot(candidate => usedNames(candidate) || declared(candidate)).next()
      val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(loop.variable.copy(name = BeEntityName.fromCodeString(item),
        initValue = None)), None))
      indentedBlock(s"for ($itemType $item : $list) {", loop.body.copy(body = copy +: loop.body.body))
    }
  }

  private def typedRange(counterType: String, counter: String, start: String, end: String, down: Boolean, body: BeExpression): String = {
    val header = if down then s"for ($counterType $counter = $start; $counter >= $end; $counter--) {"
      else s"for ($counterType $counter = $start; $counter <= $end; $counter++) {"
    indentedBlock(header, body)
  }

  override protected def assignToFunctionPar(parName: String, parType: String, parValue: BeExpression): String = {
    forValue(parValue)
  }

  override protected def assignToDefinedVar(varName: String, varType: String, varValue: BeExpression): String = {
    val first = !declared(varName)
    declared += varName
    val value = if targetLanguage == Java && varType == "int" && !isJavaInt(varValue) && isJavaInt(varValue, wholeRemainder = true) then
      s"(int) ${forOperand(varValue)}"
    else forValue(varValue)
    if targetLanguage == JavaScript || !first then s"$varName = $value"
    else s"$varType $varName = $value"
  }

  override protected def defineVariableLine(nameStr: String, variableTypeString: String, initValue: Option[BeExpression]): String = {
    if (targetLanguage == JavaScript && initValue.nonEmpty) s"$nameStr = ${forValue(initValue.get)}"
    else if (targetLanguage == JavaScript) nameStr
    else if (initValue.nonEmpty) variableTypeString + " " + nameStr + " = " + forValue(initValue.get)
    else variableTypeString + " " + nameStr
  }

  /** Java lists (also for arrays): `new ArrayList<>(List.of(a, b))`, `new ArrayList<>(Collections.nCopies(n, v))`,
    * `xs.get(i)`, `xs.set(i, v)`, `xs.add(v)` and `xs.size()`. Generic lists hold boxed items, which Java does not
    * widen or narrow, so values of another number type are cast to the item type.
    */
  private def listOperation(call: BeFunctionCall): String = {
    val element = call.funcDef.intrinsic match {
      case Some(BeIntrinsic.ListOf | BeIntrinsic.ListFilled) => call.funcDef.outputs.get.variableType match {
        case BeDataType.ListType(item) => item
        case _ => BeDataType.AnyType
      }
      case _ => ListFunctionality.elementOf(call.target.receiver.get)
    }
    def list = forOperand(call.target.receiver.get)
    def item(value: BeExpression) = asNumber(value, element)
    def index(value: BeExpression) = asNumber(value, BeDataType.Int)
    (call.funcDef.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.ListOf, Nil) => "new ArrayList<>()"
      case (BeIntrinsic.ListOf, items) => s"new ArrayList<>(List.of(${items.map(item).mkString(", ")}))"
      case (BeIntrinsic.ListFilled, Seq(length, value)) => s"new ArrayList<>(Collections.nCopies(${index(length)}, ${item(value)}))"
      case (BeIntrinsic.ListGet, Seq(position)) => s"$list.get(${index(position)})"
      case (BeIntrinsic.ListSet, Seq(position, value)) => s"$list.set(${index(position)}, ${item(value)})"
      case (BeIntrinsic.ListAppend, Seq(value)) => s"$list.add(${item(value)})"
      case (BeIntrinsic.ListLength, Nil) => s"$list.size()"
      case (BeIntrinsic.ListContains, Seq(value)) => s"$list.contains(${item(value)})"
      case (BeIntrinsic.ListIndexOf, Seq(value)) => s"$list.indexOf(${item(value)})"
      case (BeIntrinsic.ListRemoveAt, Seq(position)) => s"$list.remove(${index(position)})"
      case (BeIntrinsic.ListInsert, Seq(position, value)) => s"$list.add(${index(position)}, ${item(value)})"
      case (other, _) => throw IllegalArgumentException(s"$other is not a list operation")
    }
  }

  /** Java's text methods ([[TextFunctionality]]); a letter is a one-letter `String`, not a `char`. */
  private def textOperation(call: BeFunctionCall): String = {
    def text = forOperand(call.target.receiver.get)
    (call.funcDef.intrinsic.get, call.arguments) match {
      case (BeIntrinsic.TextLength, Nil) => s"$text.length()"
      case (BeIntrinsic.TextLetter, Seq(position)) => s"String.valueOf($text.charAt(${asNumber(position, BeDataType.Int)}))"
      case (BeIntrinsic.TextUpperCase, Nil) => s"$text.toUpperCase()"
      case (BeIntrinsic.TextLowerCase, Nil) => s"$text.toLowerCase()"
      case (BeIntrinsic.TextTrim, Nil) => s"$text.trim()"
      case (BeIntrinsic.TextContains, Seq(part)) => s"$text.contains(${forValue(part)})"
      case (BeIntrinsic.TextSplit, Seq(separator)) => s"WorkbookText.split(${forValue(call.target.receiver.get)}, ${forValue(separator)})"
      case (other, _) => throw IllegalArgumentException(s"$other is not a text operation")
    }
  }

  private def isToText(value: BeExpression): Boolean = value match {
    case call: BeFunctionCall => call.funcDef.intrinsic.contains(BeIntrinsic.ToText) && call.arguments.size == 1
    case _ => false
  }

  /** Whether Java computes `value` as an `int`: whole numbers, `int`s and loop counters, truncations and their sums,
    * differences and products.
    */
  private def isJavaInt(value: BeExpression, wholeRemainder: Boolean = false): Boolean = value match {
    case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim.matches("-?[0-9]+")
    case BeUseValue(it.evadid.vm.types.BeUseValueReference(variable), _) => loopCounters(variable) || variable.variableType == BeDataType.Int
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToInteger) => true
    case call: BeFunctionCall if call.isOperator =>
      val operator = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
      (Set("+", "-", "*")(operator) || wholeRemainder && operator == "fmod") &&
        call.arguments.nonEmpty && call.arguments.forall(isJavaInt(_, wholeRemainder))
    case other => other.staticInformationExpression.staticType == BeDataType.Int
  }

  /** `value` as a Java `int` or `double` where `wanted` is one; other values print unchanged. */
  private def asNumber(value: BeExpression, wanted: BeDataType): String = {
    val printed = forValue(value)
    val isWhole = printed.matches("-?[0-9]+")
    val isInt = isJavaInt(value)
    wanted match {
      case BeDataType.Int if !isInt && value.staticInformationExpression.staticType == BeDataType.Numeric => s"(int) ${forOperand(value)}"
      case BeDataType.Numeric if isWhole => printed + ".0"
      case BeDataType.Numeric if isInt => s"(double) ${forOperand(value)}"
      case _ => printed
    }
  }

  /** `int(a / b)` or `int(fmod(a, b))` of whole numbers: Java's `a / b` or `a % b`, with the operator and operands. */
  private def wholeTruncation(call: BeFunctionCall): Option[(String, BeExpression, BeExpression)] =
    Option.when(call.funcDef.intrinsic.contains(BeIntrinsic.ToInteger))(call.arguments).collect {
      case List(inner: BeFunctionCall) if inner.isOperator && inner.arguments.size == 2 &&
          inner.arguments.forall(_.staticInformationExpression.staticType == BeDataType.Int) &&
          Set("/", "fmod")(inner.funcDef.functionTypeInfo.displayName.universalInterpretation()) =>
        (if inner.funcDef.functionTypeInfo.displayName.universalInterpretation() == "/" then "/" else "%", inner.arguments.head, inner.arguments(1))
    }

  override protected def forOperand(expression: BeExpression): String = expression match {
    case call: BeFunctionCall if targetLanguage == Java && wholeTruncation(call).nonEmpty => s"(${forValue(call)})"
    case _ => super.forOperand(expression)
  }

  /** Like Python's `print(a, b)`, several values print on one line separated by spaces. */
  private def printCall(call: BeFunctionCall): String =
    s"${if call.funcDef.intrinsic.contains(BeIntrinsic.PrintErr) then "System.err.println" else "System.out.println"}(${call.arguments.map(forOperand).mkString(" + \" \" + ")});"

  override protected def conditionText(condition: BeSequence): String = condition.body match {
    case Seq(value) if targetLanguage == Java => JavaSpelling.truthValue(value, forValue(value))
    case _ => super.conditionText(condition)
  }

  override def forOther(other: BeExpression): String = other match {
    case BeMemberAccess(BeClassReference(owner), member) if isOwnStatic(owner, member) => javaName(member)
    case BeAssignMember(BeClassReference(owner), member, value) if isOwnStatic(owner, member) => s"${javaName(member)} = ${forValue(value)}"
    case call: BeFunctionCall if targetLanguage == Java && ListFunctionality.isListOperation(call.funcDef) => listOperation(call) + ";"
    case call: BeFunctionCall if targetLanguage == Java && TextFunctionality.isTextOperation(call.funcDef) => textOperation(call) + ";"
    case BeUseValue(BeDataValueLiteral(raw @ ("True" | "False")), _) => raw.toLowerCase
    // Java strings are double-quoted: Python's '…' literals keep their text.
    case BeUseValue(BeDataValueLiteral(raw), _) if targetLanguage == Java && raw.startsWith("'") && it.evadid.vm.types.StringLiteral.isQuoted(raw) =>
      it.evadid.vm.types.StringLiteral.quote(it.evadid.vm.types.StringLiteral.content(raw))
    case BeUseValue(BeDataValueUnit(), _) if targetLanguage == Java => "null"
    case call: BeFunctionCall if targetLanguage == Java && call.funcDef.intrinsic.exists(value => value == BeIntrinsic.Print || value == BeIntrinsic.PrintErr) && call.arguments.size != 1 =>
      printCall(call)
    // Java's own int division and remainder truncate: `int(a / b)` and `int(math.fmod(a, b))` of whole numbers.
    case call: BeFunctionCall if targetLanguage == Java && wholeTruncation(call).nonEmpty =>
      val (operator, left, right) = wholeTruncation(call).get
      s"${forOperand(left)} $operator ${forOperand(right)};"
    case call: BeFunctionCall if targetLanguage == Java && call.funcDef.intrinsic.exists(JavaSpelling.handles) =>
      val arguments = call.arguments
        .map(value => JavaSpelling.Argument(value, forValue(value), forOperand(value)))
      // Like other calls, the spelling ends the line; values strip that ending again.
      JavaSpelling.spell(call.funcDef.intrinsic.get, arguments) + ";"
    // A whole-number power as a decimal number is Java's own power.
    case call: BeFunctionCall if targetLanguage == Java && call.funcDef.intrinsic.contains(BeIntrinsic.ToNumber) && (call.arguments match {
          case List(power: BeFunctionCall) => power.isOperator && power.funcDef.functionTypeInfo.displayName.universalInterpretation() == "**"
          case _ => false
        }) =>
      val power = call.arguments.head.asInstanceOf[BeFunctionCall]
      s"Math.pow(${power.arguments.map(forValue).mkString(", ")})"
    case call: BeFunctionCall if call.isOperator && targetLanguage == Java =>
      val symbol = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
      val values = call.arguments
      // Java compares text by content with equals, and only booleans are truth values.
      def truth(value: BeExpression) = {
        val operand = forOperand(value)
        val text = JavaSpelling.truthValue(value, operand)
        if text != operand && symbol == "not" then s"($text)" else text
      }
      // Java's `+` converts a value it joins to text itself, so `String.valueOf` is left out where another operand is text.
      def joinedText(index: Int) = symbol == "+" && values.zipWithIndex.exists((other, at) => at != index && JavaSpelling.isText(other) && !isToText(other))
      val arguments = if Set("and", "or", "not")(symbol) then values.map(truth)
        else values.zipWithIndex.map {
          case (call: BeFunctionCall, index) if isToText(call) && joinedText(index) => forOperand(call.arguments.head)
          case (value, _) => forOperand(value)
        }
      def whole = values.forall(_.staticInformationExpression.staticType == it.evadid.vm.types.BeDataType.Int)
      (symbol, values) match {
        // Whole numbers: Java's own floor division and modulo round like Python's; a power of them is whole again.
        case ("//", Seq(_, _)) if whole => s"Math.floorDiv(${arguments.head}, ${arguments(1)})"
        case ("%", Seq(_, _)) if whole => s"Math.floorMod(${arguments.head}, ${arguments(1)})"
        case ("**", Seq(_, _)) if whole => s"(int) Math.pow(${arguments.head}, ${arguments(1)})"
        // Texts: repeated by `repeat`, ordered by `compareTo`.
        case ("*", Seq(left, right)) if JavaSpelling.isText(left) => s"${arguments.head}.repeat(${forValue(right)})"
        case ("*", Seq(left, right)) if JavaSpelling.isText(right) => s"${arguments(1)}.repeat(${forValue(left)})"
        case ("<" | "<=" | ">" | ">=", Seq(left, right)) if JavaSpelling.isText(left) && JavaSpelling.isText(right) =>
          s"${arguments.head}.compareTo(${forValue(right)}) $symbol 0"
        case (_, Seq(_, _)) if KnownDependencies.javaArithmeticMethod(call).nonEmpty =>
          s"WorkbookMath.${KnownDependencies.javaArithmeticMethod(call).get}(${arguments.mkString(", ")})"
        case ("quotient", Seq(_, _)) => s"(double) ${arguments.head} / ${arguments(1)}"
        case ("/", Seq(_, _)) =>
          val divisor = arguments(1)
          // Division is true division; with two whole-number operands Java would truncate.
          if arguments.head.matches("[0-9]+") then s"${arguments.head}.0 / $divisor"
          else if divisor.matches("[0-9]+") then s"${arguments.head} / $divisor.0"
          else if values.forall(_.staticInformationExpression.staticType == it.evadid.vm.types.BeDataType.Int) then s"(double) ${arguments.head} / $divisor"
          else s"${arguments.head} / $divisor"
        case ("**", Seq(_, _)) => s"Math.pow(${arguments.head}, ${arguments(1)})"
        // `null` compares by identity: `s == null`.
        case ("==" | "!=", Seq(left, right)) if Seq(left, right).exists {
            case BeUseValue(BeDataValueUnit(), _) => true
            case _ => false
          } => s"${arguments.head} $symbol ${arguments(1)}"
        case ("==" | "!=", Seq(left, right)) if JavaSpelling.isText(left) || JavaSpelling.isText(right) =>
          val (receiver, other) = if JavaSpelling.isText(left) then (arguments.head, arguments(1)) else (arguments(1), arguments.head)
          (if symbol == "!=" then "!" else "") + s"$receiver.equals($other)"
        case _ =>
          val operator = JavaSpelling.javaOperator(symbol)
          if (arguments.size == 1) s"$operator${arguments.head}" else arguments.mkString(s" $operator ")
      }
    case call: BeFunctionCall if call.isOperator =>
      val arguments = call.arguments.map(forOperand)
      val operator = JavaSpelling.javaOperator(call.funcDef.functionTypeInfo.displayName.universalInterpretation())
      if (arguments.size == 1) s"$operator${arguments.head}" else arguments.mkString(s" $operator ")
    case _ => super.forOther(other)
  }

}

object BeExpressionToJavaStr {
  /** Lists print as `java.util` lists. */
  val listImports: String = "import java.util.ArrayList;\nimport java.util.Collections;\nimport java.util.List;"
}
