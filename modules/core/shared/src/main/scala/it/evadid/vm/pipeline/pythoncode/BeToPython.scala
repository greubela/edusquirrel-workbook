package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.core.util.CodeStringBuilderMutable
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout, SourceNames}
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport.pythonNameOf
import it.evadid.vm.modules.{BeModules, DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.pipeline.intrinsics.IntrinsicSpellings
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}

import scala.collection.immutable.VectorMap

/** The one writer of Python: a `BeExpression` as Python text in the normalized form the reading patterns produce
  * (`x = x + y`, `len(xs) - n`; no `+=` or negative indices). Choices that need types, bound calls or scopes are made
  * here: `str()` in text `+`, `global` declarations, `ClassVar` statics, annotations on first assignment.
  *
  * A program's startup runs as `def main():` called at the end of the module ([[entryPoint]]); its leading imports
  * (libraries, type names) and helpers (`ieee_divide`) come first. States hold each top-level class apart from the rest
  * of the module ([[program]]); execution runs the module as one text ([[script]]).
  */
object BeToPython {
  /** `program` as Python's state holds it: its classes by name and the rest of the module, names spelled in
    * `humanLanguage`; startup runs in `def main()`.
    */
  def program(program: BeExpression, humanLanguage: HumanLanguage): (VectorMap[BeEntityName, String], String) = {
    val module = asProgram(program) match {
      case start: BeStartProgram => entryPoint(start)
    }
    val writer = Writer(module, humanLanguage, withoutUnparsable = false)
    val (classes, rest) = module.startSequence.toSeq.flatMap(_.body).partition { case _: BeDefineClass => true; case source: BeExpressionUnsupported => source.definition.exists(_.kind == it.evadid.vm.code.errors.BeSourceDefinitionKind.Class); case _ => false }
    val scope = writer.initialScope
    val written = VectorMap.from(classes.collect {
      case source: BeExpressionUnsupported if source.definition.exists(_.kind == it.evadid.vm.code.errors.BeSourceDefinitionKind.Class) => source.definition.get.name -> source.sourceFor(Python)
      case owner: BeDefineClass =>
      BeEntityName.fromCodeString(writer.className(owner.name)) -> writer.node(owner, scope)._1
    })
    val (lines, _) = writer.statements(rest, scope)
    val body = lines.filter(_.nonEmpty).mkString("\n")
    (written, writer.withPreamble(body, (written.values.toSeq :+ body).mkString("\n")))
  }

  /** `expression` as one Python module, as execution runs it: startup as it is, without `def main()`. */
  def script(expression: BeExpression, humanLanguage: HumanLanguage): String = {
    val writer = Writer(expression, humanLanguage, withoutUnparsable = false)
    val body = writer.node(expression, writer.initialScope)._1
    writer.withPreamble(body, body)
  }

  /** One statement or value as Python, e.g. for labels and messages; `withoutUnparsable` leaves unreadable source out. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage, withoutUnparsable: Boolean = false): String = {
    val writer = Writer(expression, humanLanguage, withoutUnparsable)
    writer.node(expression, writer.initialScope)._1
  }

  /** A turtle command as Python's standard `turtle` module spells it (`turtle.penup`), from the intrinsic table. */
  def turtleCall(definition: BeDefineFunction): String =
    IntrinsicSpellings.spelling(Python, Seq("turtle", definition.functionTypeInfo.displayName.universalInterpretation()), definition.inputs.size)
      .getOrElse(Seq("turtle", definition.functionTypeInfo.displayName.universalInterpretation())).mkString(".")

  private def asProgram(expression: BeExpression): BeExpression = expression match {
    case start: BeStartProgram => start
    case sequence: BeSequence => BeStartProgram(Some(sequence))
    case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
  }

  private val mainName = BeEntityName.fromCodeString("main")

  /** Python's entry point: the program as `def main():`, called at the end of the module, laid out as Java's `Main` is
    * ([[ModuleLayout]]): the entry function's body runs after startup's other statements, whose module variables `main`
    * declares `global`. A program with an entry function ([[EntryFunction]]) keeps it. A program that defines a function
    * or class named `main` that is no entry function (names are compared by their parts, so a class `Main` counts) keeps
    * its startup at module level, so the entry point cannot replace or shadow it. Classes started by one class's static
    * `main` ([[EntryFunction.entryClass]]) stay as they are: `Main.main()`.
    */
  def entryPoint(program: BeStartProgram): BeStartProgram = {
    val (rest, entryBody) = EntryFunction.split(program)
    if EntryFunction.entryClass(program).nonEmpty then program
    else if rest.startSequence.exists(_.body.exists {
      case definition: BeDefineFunction => definition.functionTypeInfo.displayName.universalInterpretation() == mainName.universalInterpretation()
      case definition: BeDefineClass => definition.name.universalInterpretation() == mainName.universalInterpretation()
      case _ => false
    }) then program
    else {
      val layout = ModuleLayout.of(rest)
      val entry = BeDefineFunction(Nil, None, BeSequence.optionalBody((layout.main ++ entryBody).toList), BeDefineFunction.functionInfo(mainName))
      BeStartProgram(Some(BeSequence.optionalBody((layout.module :+ entry :+ BeFunctionCall.fromDefinition(entry, Map.empty)).toList)))
    }
  }

  /** What the writer knows where it writes: the names annotated so far in the current scope (a variable's type hint is
    * written once) and the static attributes of the class being written (annotated `ClassVar[T]`).
    */
  private final case class Scope(declared: Set[String], classVariables: Set[BeDefineVariable], returnType: Option[BeDataType] = None) {
    def declaring(name: String): Scope = copy(declared = declared + name)
  }

  private final case class Writer(root: BeExpression, humanLanguage: HumanLanguage, withoutUnparsable: Boolean) {
    val initialScope: Scope = Scope(Set.empty, Set.empty)

    /** Variables declared or assigned by module-level statements of the program being written. */
    private val moduleVariables: Set[String] = root match {
      case BeStartProgram(Some(body)) => body.body.flatMap {
        case variable: BeDefineVariable => Some(variable)
        case BeAssignVariable(target, _) => Some(target)
        case _ => None
      }.map(variable => entityName(variable.name)).toSet
      case _ => Set.empty
    }

    // Names

    private def entityName(name: BeEntityName): String = SourceNames.identifier(name.getNameIn(humanLanguage, NamingStyle.SnakeCase), Python)
    private def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(Python)
    def className(name: BeEntityName): String = typeName(BeDataType.ClassType(name))

    // The module

    /** `body` with its leading imports (libraries and the type names the annotations of `program`, the whole written
      * module, use) and helpers.
      */
    def withPreamble(body: String, program: String): String = {
      val variableAnnotation = """^\s*[A-Za-z_][A-Za-z0-9_]*\s*:\s*.*$""".r
      val annotations = program.linesIterator
        .filter(line => line.trim.startsWith("def ") || variableAnnotation.matches(line))
        .map(_.takeWhile(_ != '='))
        .mkString("\n")
      // Single-line dependency definitions are imports and lead the module; helpers follow them.
      val (dependencyImports, helpers) = KnownDependencies.definitionsFor(root, Python).partition(!_.contains('\n'))
      if helpers.contains(KnownDependencies.ieeeDivide.definition(Python).get) && root.subtree.exists {
        case function: BeDefineFunction => pythonNameOf(function) == "ieee_divide"
        case variable: BeDefineVariable => variable.name == KnownDependencies.ieeeDivide.structureName
        case _ => false
      } then throw ProgrammingConversionException.unsupported("The name ieee_divide conflicts with the floating-point division helper.")
      val imports = dependencyImports ++ List(
        "Any" -> "from typing import Any",
        "ClassVar" -> "from typing import ClassVar",
        "date" -> "from datetime import date"
      ).collect { case (typeName, importLine) if s"(?:[:|]|->)\\s*$typeName\\b".r.findFirstIn(annotations).nonEmpty => importLine }
      Seq(imports.mkString("\n"), helpers.mkString("\n\n")).filter(_.nonEmpty).map(_ + "\n\n").mkString + body
    }

    // Statements

    /** `expression` as it stands, with the scope after it. */
    def node(expression: BeExpression, scope: Scope): (String, Scope) = expression match {
      case BeStartProgram(sequence) => sequence.fold("" -> scope)(node(_, scope))
      case BeSequence(body, _) =>
        val (lines, after) = statements(body, scope)
        lines.filter(_.nonEmpty).mkString("\n") -> after
      case BeIfElse(condition, thenBody, elseBody) => ifElse(condition, thenBody, elseBody, scope)
      case BeWhile(condition, body) => block(s"while ${conditionText(condition, scope)}:", body, scope)
      case BeRepeatNr(amount, body) => block(s"for _ in range(${value(amount, scope)}):", body, scope)
      case loop: BeFor => countingLoop(loop, scope)
      // A dictionary iterates its keys: `for k in d:`.
      case BeForEach(variable, collection, body) =>
        val name = entityName(variable.name)
        block(s"for $name in ${value(collection, scope).replaceAll("\n", "").trim}:", body, scope.declaring(name))
      case dependency: BeDependency => dependency.definition(Python).getOrElse("") -> scope
      case function: BeDefineFunction => this.function(function, scope) -> scope
      case owner: BeDefineClass => defineClass(owner, scope) -> scope
      case variable: BeDefineVariable =>
        // A static attribute is annotated ClassVar[T], so it reads back as the class's own, not an instance default.
        val typeText = typeName(variable.variableType)
        val annotation = if scope.classVariables(variable) then s"ClassVar[$typeText]" else typeText
        val name = entityName(variable.name)
        variable.initValue.fold(s"$name: $annotation")(initial => s"$name: $annotation = ${typedValue(initial, variable.variableType, scope)}") -> scope.declaring(name)
      case BeAssignVariable(target, assigned) =>
        val name = entityName(target.name)
        val written = typedValue(assigned, target.variableType, scope)
        (if written.trim.startsWith("lambda ") || scope.declared(name) then s"$name = $written"
          else s"$name: ${typeName(target.variableType)} = $written") -> scope.declaring(name)
      case BeReturn(result) => result.fold("return")(returned =>
        s"return ${scope.returnType.fold(value(returned, scope))(typedValue(returned, _, scope))}") -> scope
      case other => value(other, scope) -> scope
    }

    def statements(body: Seq[BeExpression], scope: Scope): (Vector[String], Scope) =
      body.foldLeft((Vector.empty[String], scope)) { case ((lines, current), item) =>
        val (text, after) = node(item, current)
        (lines :+ text, after)
      }

    /** A block's body: `pass` where it has no statement. */
    private def blockBody(text: String): String =
      if text.trim.isEmpty then "pass"
      else if text.linesIterator.map(_.trim).forall(line => line.isEmpty || line.startsWith("#")) then text.stripLineEnd + "\npass"
      else text

    /** Indents each line of a block body; a line continuing a multi-line literal keeps its text. */
    private def indented(text: String): String = {
      val lines = text.split("\n").toIndexedSeq
      val continued = CodeStringBuilderMutable.continuesLiteral(lines)
      lines.indices.map(index => if continued(index) || lines(index).isEmpty then lines(index) else "    " + lines(index)).mkString("\n")
    }

    private def block(header: String, body: BeExpression, scope: Scope): (String, Scope) = {
      val (text, after) = node(body, scope)
      s"$header\n${indented(blockBody(text))}" -> after
    }

    private def ifElse(condition: BeSequence, thenBody: BeSequence, elseBody: BeSequence, scope: Scope): (String, Scope) = {
      val (thenText, afterThen) = node(thenBody, scope)
      // An else branch holding only another if is written as an elif chain.
      def branches(otherwise: BeSequence, current: Scope): (String, Scope) = otherwise.body match {
        case Seq(BeIfElse(nextCondition, nextThen, nextElse)) =>
          val (text, after) = node(nextThen, current)
          val (rest, end) = branches(nextElse, after)
          s"\nelif ${conditionText(nextCondition, current)}:\n${indented(blockBody(text))}$rest" -> end
        case Seq() => "" -> current
        case _ =>
          val (text, after) = node(otherwise, current)
          s"\nelse:\n${indented(blockBody(text))}" -> after
      }
      val (rest, after) = branches(elseBody, afterThen)
      s"if ${conditionText(condition, scope)}:\n${indented(blockBody(thenText))}$rest" -> after
    }

    private def conditionText(condition: BeSequence, scope: Scope): String = node(condition, scope)._1.replaceAll("\n", "")

    /** Python cannot annotate a loop counter and its `range` counts with `int`s, so a `float` counter (Java's
      * `for (double d = 0; …)`) is declared just before the loop, which the reader reads as the counter's type.
      */
    private def countingLoop(loop: BeFor, scope: Scope): (String, Scope) = {
      val name = entityName(loop.variable.name)
      val start = value(loop.start, scope).replaceAll("\n", "").trim
      val end = value(loop.end, scope).replaceAll("\n", "").trim
      val annotation = Option.when(!scope.declared(name) && loop.variable.variableType == BeDataType.Numeric)(s"$name: ${typeName(BeDataType.Numeric)}\n")
      val down = loop.direction match {
        case BeFor.Direction.Up => false
        case BeFor.Direction.Down => true
        case BeFor.Direction.Either => start.toIntOption.zip(end.toIntOption).exists(_ > _)
      }
      val minusOne = """^(.+)\s-\s1$""".r
      val plusOne = """^(.+)\s\+\s1$""".r
      val header = if down then end match {
        case literal if literal.toIntOption.nonEmpty => s"for $name in range($start, ${literal.toInt - 1}, -1):"
        case plusOne(stop) => s"for $name in range($start, ${stop.trim}, -1):"
        case _ => s"for $name in range($start, $end - 1, -1):"
      } else (start, end) match {
        case ("0", minusOne(stop)) => s"for $name in range(${stop.trim}):"
        case ("0", digits) if digits.toIntOption.nonEmpty => s"for $name in range(${digits.toInt + 1}):"
        case (_, last) if last.toIntOption.nonEmpty => s"for $name in range($start, ${last.toInt + 1}):"
        case (_, minusOne(stop)) => s"for $name in range($start, ${stop.trim}):"
        case _ => s"for $name in range($start, $end + 1):"
      }
      val (text, after) = block(header, loop.body, scope.declaring(name))
      (annotation.getOrElse("") + text) -> after
    }

    // Definitions

    private def function(function: BeDefineFunction, scope: Scope): String = {
      val info = function.functionTypeInfo
      if info.isNamed.isEmpty && info.funcType != BeDefineFunction.Constructor then
        throw UnsupportedOperationException("Anonymous function declarations have no Python form.")
      val parameters = function.inputs.map(input => entityName(input.name)).toSet
      // A function assigns module variables (as in the shared tree); Python needs `global` for that.
      val globals = ModuleLayout.assigned(function.body).map(variable => entityName(variable.name)).distinct
        .filter(name => moduleVariables(name) && !parameters(name))
      // Parameters are annotated in the signature; names declared `global` cannot be annotated.
      val inner = Scope(parameters ++ globals, scope.classVariables, function.outputs.headOption.map(_.variableType))
      val explicit = function.inputs.map(input => s"${entityName(input.name)}: ${typeName(input.variableType)}")
      val withSelf = if info.funcType == BeDefineFunction.Method || info.funcType == BeDefineFunction.Constructor then "self" +: explicit else explicit
      val parameterList = withSelf.mkString("(", ", ", ")")
      val outputType = typeName(function.outputs.map(_.variableType).getOrElse(BeDataType.Unit))
      val plain = if outputType == typeName(BeDataType.Unit) then s"def ${entityName(info.displayName)}$parameterList:"
        else s"def ${entityName(info.displayName)}$parameterList -> $outputType:"
      val header = info.funcType match {
        case BeDefineFunction.Constructor => s"def __init__$parameterList:"
        case BeDefineFunction.StaticMethod => "@staticmethod\n" + plain
        case _ => plain
      }
      val (body, _) = node(function.body, inner)
      val withGlobals = if globals.isEmpty then body else s"global ${globals.mkString(", ")}" + (if body.trim.isEmpty then "" else "\n" + body)
      s"$header\n${indented(blockBody(withGlobals))}"
    }

    /** A class: its static attributes (`ClassVar`), its instance attributes, then its methods. The class body runs before
      * the class exists, so its static attributes read earlier ones by their plain names. A value that calls a method of
      * the class may need the class itself (the method reads `Main.seed`): from the first such attribute on, attributes
      * are declared in the class and assigned right after it, in Java's order.
      */
    private def defineClass(owner: BeDefineClass, scope: Scope): String = {
      val own = owner.name.universalInterpretation()
      val (inBody, after) = owner.staticAttributes.span(attribute => !attribute.initValue.exists(_.subtree.exists {
        case call: BeFunctionCall => call.funcDef.functionTypeInfo.isMethodInClass.exists(_.name.universalInterpretation() == own)
        case _ => false
      }))
      val plain = inBody.map(attribute => attribute.copy(initValue = attribute.initValue.map(initial =>
        BeExpression.rewritten(initial) {
          case BeMemberAccess(BeClassReference(name), member) if name.universalInterpretation() == own =>
            BeUseValue(BeUseValueReference(member), Some(member))
        }))) ++ after.map(_.copy(initValue = None))
      val inner = Scope(Set.empty, plain.toSet)
      val (attributes, _) = statements(plain ++ owner.attributes, inner)
      val methods = owner.methods.map(function(_, inner))
      val body = if attributes.isEmpty && methods.isEmpty then "pass"
        else (attributes ++ Option.when(attributes.nonEmpty && methods.nonEmpty)("") ++ methods).mkString("\n")
      val definition = s"class ${className(owner.name)}:\n${indented(body)}"
      val assignments = after.flatMap(attribute => attribute.initValue.map(initial =>
        value(BeAssignMember(BeClassReference(owner.name), attribute.copy(initValue = None), initial), scope)))
      (definition +: assignments).mkString("\n")
    }

    // Values

    /** An operand: operator calls in parentheses. */
    /** Membership (`x in c`) binds looser than arithmetic, so as an operand it is parenthesized like an operator. */
    private def typedValue(expression: BeExpression, wanted: BeDataType, scope: Scope): String = {
      val raw = value(expression, scope)
      (wanted, expression.staticInformationExpression.staticType) match {
        case (BeDataType.Numeric, BeDataType.Int) if raw.matches("-?[0-9]+") => raw + ".0"
        case (BeDataType.Numeric, BeDataType.Int) => s"float($raw)"
        case (BeDataType.Int, BeDataType.Numeric) => s"int($raw)"
        case _ => raw
      }
    }

    private def operand(expression: BeExpression, scope: Scope): String = {
      val written = value(expression, scope)
      expression match {
        case _: BeExpressionUnsupported | _: BeExpressionUnparsable => s"($written)"
        case call: BeFunctionCall if call.isOperator => s"($written)"
        case call: BeFunctionCall if call.funcDef.intrinsic.exists(Set(BeIntrinsic.ListContains, BeIntrinsic.SetContains, BeIntrinsic.DictContainsKey)) =>
          s"($written)"
        case _ => written
      }
    }

    def value(expression: BeExpression, scope: Scope): String = expression match {
      case source: BeExpressionUnparsable => if withoutUnparsable then "" else source.sourceFor(Python)
      case source: BeExpressionUnsupported => source.sourceFor(Python)
      case BeSingleLineComment(text) => s"# ${text.getInLanguage(humanLanguage)}"
      case BeCurrentInstance(_) => "self"
      case BeClassReference(name) => className(name)
      case BeMemberAccess(receiver, member) => s"${operand(receiver, scope)}.${entityName(member.name)}"
      case BeAssignMember(receiver, member, assigned) => s"${operand(receiver, scope)}.${entityName(member.name)} = ${value(assigned, scope)}"
      case BeUseValue(BeDataValueUnit(), _) => "None"
      case BeUseValue(BeUseValueReference(variable), _) => entityName(variable.name)
      // Strings are written double-quoted whatever their source spelling, so '…' and "…" convert alike.
      case BeUseValue(BeDataValueLiteral(raw), _) if StringLiteral.isQuoted(raw) => StringLiteral.quote(StringLiteral.content(raw))
      case BeUseValue(BeDataValueLiteral(raw), _) => raw
      case call: BeFunctionCall => this.call(call, scope)
      case BeStartProgram(_) | _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeDefineFunction |
           _: BeDefineClass | _: BeDefineVariable | _: BeAssignVariable | _: BeReturn | _: BeDependency => node(expression, scope)._1
      case other => throw UnsupportedOperationException(s"${other.getClass.getSimpleName} has no Python form.")
    }

    private def call(call: BeFunctionCall, scope: Scope): String = {
      val definition = call.funcDef
      if it.evadid.vm.pipeline.intrinsics.TextIntrinsics.intrinsics.exists(definition.intrinsic.contains) then textOperation(call, scope)
      else if definition.intrinsic.contains(BeIntrinsic.Pi) then "math.pi"
      else if definition.intrinsic.contains(BeIntrinsic.RoundHalfUp) then s"math.floor(${value(call.arguments.head, scope)} + 0.5)"
      else if definition.intrinsic.contains(BeIntrinsic.ToBoolean) && Set(BeDataType.Int, BeDataType.Numeric)(call.arguments.head.staticInformationExpression.staticType) then s"${operand(call.arguments.head, scope)} != 0"
      else if definition.intrinsic.contains(BeIntrinsic.RandomInteger) then s"randint(${call.arguments.map(value(_, scope)).mkString(", ")})"
      else if ListFunctionality.isListOperation(definition) then listOperation(call, scope)
      else if SetFunctionality.isSetOperation(definition) || DictFunctionality.isDictOperation(definition) then setOrDictOperation(call, scope)
      else if definition.intrinsic.contains(BeIntrinsic.Print) && call.arguments.isEmpty then "print(\"\")"
      else if definition.intrinsic.contains(BeIntrinsic.PrintErr) then
        s"print(${(call.arguments.map(value(_, scope)) :+ "file=sys.stderr").mkString(", ")})"
      else if call.isOperator then operator(call, scope)
      else {
        if definition.functionTypeInfo.isNamed.isEmpty && !call.target.isInstanceOf[BeCallTarget.Constructor] then
          throw UnsupportedOperationException("Anonymous function calls have no Python form.")
        // Positional arguments, as Java's: Snap slot literals stay in place when read again.
        s"${callName(call, scope)}(${definition.inputs.map(input => if definition.intrinsic.nonEmpty then value(call.parameterValueMap(input), scope) else typedValue(call.parameterValueMap(input), input.variableType, scope)).mkString(", ")})"
      }
    }

    private def textOperation(call: BeFunctionCall, scope: Scope): String = {
      val receiver = operand(call.arguments.head, scope)
      val arguments = call.arguments.tail.map(value(_, scope))
      call.funcDef.intrinsic.get match {
        case BeIntrinsic.TextLength => s"len(${value(call.arguments.head, scope)})"
        case BeIntrinsic.TextLetter => s"$receiver[${arguments.head}]"
        case BeIntrinsic.TextUpper => s"$receiver.upper()"
        case BeIntrinsic.TextLower => s"$receiver.lower()"
        case BeIntrinsic.TextTrim => s"$receiver.strip()"
        case BeIntrinsic.TextContains => s"${operand(call.arguments(1), scope)} in $receiver"
        case BeIntrinsic.TextSplit => s"$receiver.split(${arguments.head})"
        case other => throw IllegalArgumentException(s"$other is not a text operation")
      }
    }

    private def callName(call: BeFunctionCall, scope: Scope): String = {
      val definition = call.funcDef
      val name = entityName(definition.functionTypeInfo.displayName)
      def owner = definition.functionTypeInfo.isMethodInClass.getOrElse(throw IllegalArgumentException("Method or constructor has no owning class."))
      if definition.intrinsic.contains(BeIntrinsic.Print) then "print"
      else if TurtleCommand.isTurtleMethod(definition) then turtleCall(definition)
      else if BeModules.qualifiedName(definition).nonEmpty then BeModules.qualifiedName(definition).get + "." + name
      else call.target match {
        case BeCallTarget.Function(_) => name
        case BeCallTarget.InstanceMethod(receiver, _) => operand(receiver, scope) + "." + name
        case BeCallTarget.StaticMethod(_) => className(owner.name) + "." + name
        case BeCallTarget.Constructor(_) => className(owner.name)
      }
    }

    /** Python lists: `[a, b]`, `[v] * n`, `xs[i]`, `xs[i] = v`, `xs.append(v)`, `len(xs)`, `x in xs` and `list(c)`. */
    private def listOperation(call: BeFunctionCall, scope: Scope): String = {
      val arguments = call.funcDef.inputs.map(input => typedValue(call.parameterValueMap(input), input.variableType, scope))
      def list = operand(call.target.receiver.get, scope)
      call.funcDef.intrinsic.get match {
        case BeIntrinsic.ListOf => arguments.mkString("[", ", ", "]")
        case BeIntrinsic.ListFilled => s"[${arguments(1)}] * ${operand(call.arguments.head, scope)}"
        case BeIntrinsic.ListGet => s"$list[${arguments.head}]"
        case BeIntrinsic.ListSet => s"$list[${arguments.head}] = ${arguments(1)}"
        case BeIntrinsic.ListAppend => s"$list.append(${arguments.head})"
        case BeIntrinsic.ListIndexOf => s"index_of($list, ${arguments.head})"
        case BeIntrinsic.ListRemoveAt => s"$list.pop(${arguments.head})"
        case BeIntrinsic.ListInsert => s"$list.insert(${arguments.mkString(", ")})"
        case BeIntrinsic.ListLength => s"len($list)"
        case BeIntrinsic.ListContains => s"${operand(call.arguments.head, scope)} in $list"
        case BeIntrinsic.ListFrom => s"list(${arguments.head})"
        case other => throw IllegalArgumentException(s"$other is not a list operation")
      }
    }

    /** Python sets and dictionaries ([[SetFunctionality]], [[DictFunctionality]]): `{a, b}`, `set()`, `s.add(x)`,
      * `s.discard(x)`, `x in s`, `len(s)`; `{k: v}`, `d[k]`, `d.get(k, v)`, `d[k] = v`, `k in d`, `d.pop(k, None)`,
      * `len(d)`, `list(d.keys())`, `list(d.values())`; copies `set(c)`, `dict(d)`.
      */
    private def setOrDictOperation(call: BeFunctionCall, scope: Scope): String = {
      val arguments = call.arguments.map(value(_, scope))
      def receiver = operand(call.target.receiver.get, scope)
      call.funcDef.intrinsic.get match {
        case BeIntrinsic.SetOf if arguments.isEmpty => "set()"
        case BeIntrinsic.SetOf => arguments.mkString("{", ", ", "}")
        case BeIntrinsic.SetFrom => s"set(${arguments.head})"
        case BeIntrinsic.DictFrom => s"dict(${arguments.head})"
        case BeIntrinsic.SetAdd => s"$receiver.add(${arguments.head})"
        case BeIntrinsic.SetRemove => s"$receiver.discard(${arguments.head})"
        case BeIntrinsic.SetContains | BeIntrinsic.DictContainsKey => s"${operand(call.arguments.head, scope)} in $receiver"
        case BeIntrinsic.SetSize | BeIntrinsic.DictSize => s"len($receiver)"
        case BeIntrinsic.DictOf =>
          DictFunctionality.entries(call).map((key, entry) => s"${value(key, scope)}: ${value(entry, scope)}").mkString("{", ", ", "}")
        case BeIntrinsic.DictGet => s"$receiver[${arguments.head}]"
        case BeIntrinsic.DictGetOrDefault => s"$receiver.get(${arguments.head}, ${arguments(1)})"
        case BeIntrinsic.DictPut => s"$receiver[${arguments.head}] = ${arguments(1)}"
        case BeIntrinsic.DictRemove => s"$receiver.pop(${arguments.head}, None)"
        case BeIntrinsic.DictKeys => s"list($receiver.keys())"
        case BeIntrinsic.DictValues => s"list($receiver.values())"
        case other => throw IllegalArgumentException(s"$other is not a set or dictionary operation")
      }
    }

    private def operator(call: BeFunctionCall, scope: Scope): String = {
      val declaredSymbol = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
      val symbol = if Set("==", "!=")(declaredSymbol) && call.arguments.exists(_.staticInformationExpression.staticType == BeDataType.Unit) then
        (if declaredSymbol == "==" then "is" else "is not") else declaredSymbol
      def isText(expression: BeExpression) = expression.staticInformationExpression.staticType == BeDataType.String
      // Python joins text only with text, so other values in a text `+` are converted with str().
      val joinsText = symbol == "+" && call.arguments.exists(isText)
      val arguments = call.arguments.map(argument => if joinsText && !isText(argument) then s"str(${value(argument, scope)})" else operand(argument, scope))
      symbol match {
        case "quotient" => s"ieee_divide(${arguments.mkString(", ")})"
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
}
