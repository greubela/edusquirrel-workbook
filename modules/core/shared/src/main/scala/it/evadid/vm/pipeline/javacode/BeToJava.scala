package it.evadid.vm.pipeline.javacode

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.pipeline.intrinsics.{IntrinsicSpellings, OperatorIntrinsics}
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout, SourceNames}
import it.evadid.vm.modules.{BeModules, DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.parsing.source.SourceText.indent
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}

import scala.collection.immutable.VectorMap

/** The one writer of Java: a `BeExpression` as Java text in the normalized form the reading patterns produce (`i = i + 1`,
  * `x = x + y`; no `++` or `+=`). Choices that need types, bound calls or scopes are made here: casts or parsing,
  * `.equals` for text, truth values, true division, list item casts, `Main.f(…)`, declarations on first assignment.
  *
  * A program is its object classes followed by `class Main`, whose static members hold the module and whose `main` runs
  * the main sequence ([[ModuleLayout]]); a program of classes started by one class's static `main`
  * ([[EntryFunction.entryClass]]) is just its classes. Each class is one module of the [[RawProgram]], keyed by its name.
  */
object BeToJava {
  /** `program`'s classes by name, as Java states hold them, names spelled in `humanLanguage`; an expression other than a
    * program is a program of it.
    */
  def classes(program: BeExpression, humanLanguage: HumanLanguage): VectorMap[BeEntityName, String] = {
    val whole = program match {
      case start: BeStartProgram => start
      case sequence: BeSequence => BeStartProgram(Some(sequence))
      case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
    }
    new Writer(whole, humanLanguage).classes(whole)
  }

  /** One statement or value as Java, e.g. for labels and messages. A whole program is its classes' texts. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage): String = expression match {
    case whole: BeStartProgram => classes(whole, humanLanguage).values.mkString("\n\n")
    case other =>
      val writer = new Writer(other, humanLanguage)
      writer.node(other, writer.initialScope)._1
  }

  /** Lists are written as `java.util` lists. */
  val listImports: String = "import java.util.ArrayList;\nimport java.util.Collections;\nimport java.util.List;"

  /** Sets are written as `LinkedHashSet`s made from `List.of`, which keep the insertion order of the shared runtime. */
  val setImports: String = "import java.util.LinkedHashSet;\nimport java.util.List;\nimport java.util.Set;"

  /** Dictionaries are written as `LinkedHashMap`s, which keep the insertion order of the shared runtime and Python. */
  val mapImports: String = "import java.util.LinkedHashMap;\nimport java.util.Map;"

  /** What the writer knows where it writes: names declared so far, whether it writes `Main`'s members, the class being
    * written (whose static members its code names without the class) and the current method's parameters and locals
    * (which hide those members), and how deeply repetitions nest.
    */
  private final case class Scope(declared: Set[String], insideMain: Boolean, ownClass: Option[BeEntityName], localNames: Set[String],
      repeatDepth: Int, entryClass: Option[BeDefineClass], returnType: Option[BeDataType] = None) {
    def declaring(name: String): Scope = copy(declared = declared + name)
  }

  private final class Writer(root: BeExpression, humanLanguage: HumanLanguage) {
    private val nodes = root.subtree
    /** Counters of counting loops, which Java declares as `int`. */
    private val loopCounters: Set[BeDefineVariable] = nodes.collect { case loop: BeFor => loop.variable }.toSet
    private val usedNames: Set[String] = nodes.collect { case variable: BeDefineVariable => javaName(variable) }.toSet
    private val statements: Seq[BeExpression] = root match {
      case BeStartProgram(Some(body)) => body.body
      case body: BeSequence => body.body
      case definition: BeDefineFunction => List(definition)
      case _ => Nil
    }
    private val moduleFunctions: Set[String] = statements.collect {
      case definition: BeDefineFunction if definition.functionTypeInfo.isMethodInClass.isEmpty => definition.functionTypeInfo.displayName.universalInterpretation()
    }.toSet

    if statements.exists {
        case definition: BeDefineClass => definition.name.universalInterpretation() == "turtle"
        case _ => false
      } && nodes.exists {
        case call: BeFunctionCall => TurtleFunctionality.isTurtleMethod(call.funcDef)
        case _ => false
      } then throw ProgrammingConversionException.unsupported(
      "A user class named Turtle conflicts with the Java turtle library. Rename the class before conversion.")
    if statements.exists {
        case definition: BeDefineClass => className(definition.name) == OperatorIntrinsics.javaArithmeticClass
        case _ => false
      } && KnownDependencies.requiredBy(root).contains(KnownDependencies.modulo) then
      throw ProgrammingConversionException.unsupported("The class WorkbookMath conflicts with the Java arithmetic helper.")

    val initialScope: Scope = Scope(Set.empty, insideMain = false, None, Set.empty, 0, None)

    // Names

    private def entityName(name: BeEntityName): String = SourceNames.identifier(name.getNameIn(humanLanguage, NamingStyle.CamelCase), Java)
    private def javaName(variable: BeDefineVariable): String = entityName(variable.name)
    private def typeName(dataType: BeDataType): String = dataType.formatTypeForDisplay.getInLanguage(Java)
    private def javaType(variable: BeDefineVariable): String = if variable.variableType == BeDataType.Unit then "Void" else typeName(variable.variableType)
    private def className(name: BeEntityName): String = typeName(BeDataType.ClassType(name))

    private def isOwnStatic(scope: Scope, owner: BeEntityName, member: BeDefineVariable): Boolean =
      scope.ownClass.exists(_.universalInterpretation() == owner.universalInterpretation()) && !scope.localNames(javaName(member))

    // Programs

    /** Object classes, then `class Main` with static fields and methods and the `main` entry point. */
    def classes(whole: BeStartProgram): VectorMap[BeEntityName, String] = EntryFunction.entryClass(whole) match {
      case entry @ Some(_) => classesOnly(whole, initialScope.copy(entryClass = entry), withEntryCall = false)
      case None => moduleClass(whole)
    }

    /** The `java.util` imports of the lists, sets and dictionaries `whole` uses, sorted; a dictionary's keys and values are
      * written as new lists.
      */
    private def imports(whole: BeStartProgram): Option[String] = {
      def uses(operation: BeDefineFunction => Boolean, dataType: BeDataType => Boolean) = whole.subtree.exists {
        case call: BeFunctionCall => operation(call.funcDef)
        case variable: BeDefineVariable => dataType(variable.variableType)
        case _ => false
      }
      val lists = uses(definition => ListFunctionality.isListOperation(definition) ||
        definition.intrinsic.exists(Set(BeIntrinsic.DictKeys, BeIntrinsic.DictValues)), _.isInstanceOf[BeDataType.ListType])
      val lines = Option.when(lists)(listImports).toSeq ++
        Option.when(uses(SetFunctionality.isSetOperation, _.isInstanceOf[BeDataType.SetType]))(setImports) ++
        Option.when(uses(DictFunctionality.isDictOperation, _.isInstanceOf[BeDataType.DictType]))(mapImports)
      Option.when(lines.nonEmpty)(lines.flatMap(_.linesIterator).distinct.sorted.mkString("\n"))
    }

    /** Each class with the comments before it, keyed by its name; the imports lead the first module. */
    private def modules(whole: BeStartProgram, classes: Seq[(BeEntityName, String)]): VectorMap[BeEntityName, String] = {
      val imports = this.imports(whole)
      VectorMap.from(classes.zipWithIndex.map { case ((name, text), index) =>
        name -> (if index == 0 then imports.fold(text)(_ + "\n" + text) else text)
      })
    }

    /** A program of classes only; `withEntryCall` keeps its last statement (which then is no start). Comments stay with
      * the class after them; comments after the last class stay with that class.
      */
    private def classesOnly(whole: BeStartProgram, scope: Scope, withEntryCall: Boolean): VectorMap[BeEntityName, String] = {
      val body = whole.startSequence.toSeq.flatMap(_.body)
      val items = (if withEntryCall then body else body.dropRight(1)).map(item => node(item, scope)._1 -> item)
      val (grouped, trailing) = items.foldLeft((Vector.empty[(BeEntityName, String)], Vector.empty[String])) {
        case ((done, comments), (text, _: BeSingleLineComment)) => (done, comments :+ text)
        case ((done, comments), (text, item)) =>
          val name = item match {
            case source: BeExpressionUnsupported if source.definition.exists(_.kind == it.evadid.vm.code.errors.BeSourceDefinitionKind.Class) => source.definition.get.name
            case owner: BeDefineClass => BeEntityName.fromCodeString(className(owner.name))
            case _ => BeEntityName.fromCodeString("Main")
          }
          (done :+ (name -> (comments :+ text).mkString("\n")), Vector.empty)
      }
      val classes = if trailing.isEmpty || grouped.isEmpty then grouped
        else grouped.init :+ (grouped.last._1 -> (grouped.last._2 +: trailing).mkString("\n"))
      modules(whole, classes)
    }

    private def moduleClass(whole: BeStartProgram): VectorMap[BeEntityName, String] = {
      // The entry function is Java's `main`: its body runs after startup's other statements, its variables stay locals.
      val (program, entryBody) = EntryFunction.split(whole)
      // Java's `main(String[] unusableArgs)` is the program's start; a function main that is not the entry function is
      // an overload of it. Two functions of one name and the same parameter types (Python redefining one) have no Java form.
      program.startSequence.toSeq.flatMap(_.body).collect { case definition: BeDefineFunction => definition }
        .groupBy(definition => entityName(definition.functionTypeInfo.displayName) -> definition.inputs.map(_.variableType))
        .collectFirst { case ((name, _), definitions) if definitions.size > 1 => name }
        .foreach(name => throw ProgrammingConversionException.unsupported(s"Java cannot define the function $name twice with the same parameters."))
      val layout = ModuleLayout.of(program)
      // Classes alone (and no start) need no module class: their text is the program.
      if entryBody.isEmpty && layout.main.isEmpty && layout.module.forall {
        case source: BeExpressionUnsupported if source.definition.exists(_.kind == it.evadid.vm.code.errors.BeSourceDefinitionKind.Class) => true
        case _: BeDefineClass | _: BeSingleLineComment => true
        case _ => false
      } && layout.module.exists { case _: BeDefineClass => true; case source: BeExpressionUnsupported => source.definition.exists(_.kind == it.evadid.vm.code.errors.BeSourceDefinitionKind.Class); case _ => false } then classesOnly(whole, initialScope, withEntryCall = true)
      else {
        if layout.module.exists {
          case owner: BeDefineClass => className(owner.name) == "Main"
          case _ => false
        } then throw ProgrammingConversionException.unsupported("A class Main next to module code has no Java form: Java keeps the module in class Main.")
        val scope = initialScope.copy(insideMain = true, declared = layout.module.collect {
          case BeAssignVariable(target, _) => javaName(target)
          case variable: BeDefineVariable => javaName(variable)
        }.toSet)
        final case class Parts(classes: Vector[(BeEntityName, String)] = Vector.empty, fields: Vector[String] = Vector.empty,
            methods: Vector[String] = Vector.empty, comments: Vector[String] = Vector.empty) {
          def withComments(text: String): String = (comments :+ text).mkString("\n")
        }
        // Comments stay with the item that follows them.
        val parts = layout.module.foldLeft(Parts()) {
          case (parts, comment: BeSingleLineComment) => parts.copy(comments = parts.comments :+ node(comment, scope)._1)
          case (parts, source: BeExpressionUnsupported) if source.definition.exists(_.kind == it.evadid.vm.code.errors.BeSourceDefinitionKind.Class) =>
            parts.copy(classes = parts.classes :+ (source.definition.get.name -> parts.withComments(source.sourceFor(Java))), comments = Vector.empty)
          case (parts, definition: BeDefineClass) =>
            parts.copy(classes = parts.classes :+ (BeEntityName.fromCodeString(className(definition.name)) ->
              parts.withComments(node(definition, scope.copy(insideMain = false))._1)), comments = Vector.empty)
          case (parts, BeAssignVariable(target, value)) =>
            parts.copy(fields = parts.fields :+ parts.withComments(s"static ${javaType(target)} ${javaName(target)} = ${this.value(value, scope)};"),
              comments = Vector.empty)
          case (parts, variable: BeDefineVariable) =>
            parts.copy(fields = parts.fields :+ parts.withComments(s"static ${variableLine(variable, scope)};"), comments = Vector.empty)
          case (parts, other) =>
            parts.copy(methods = parts.methods :+ parts.withComments(node(other, scope)._1), comments = Vector.empty)
        }
        val body = node(BeSequence.optionalBody((layout.main ++ entryBody).toList), scope)._1.trim
        val main = s"public static void main(String[] unusableArgs) {\n${indent(body)}\n}"
        val groups = Seq(parts.fields.mkString("\n")).filter(_.nonEmpty) ++ parts.methods :+ main
        // Libraries (Turtle, WorkbookMath, …) are dependencies, not classes of the program: the state lists them in its
        // `availableDependencies`, and a project download adds their files (JavaProjectExport.libraryFiles).
        modules(whole, parts.classes :+ (BeEntityName.fromCodeString("Main") -> s"class Main {\n${indent(groups.mkString("\n\n"))}\n}"))
      }
    }

    // Statements

    /** `expression` as it stands, with the scope after it: values without a semicolon, statements as written. */
    def node(expression: BeExpression, scope: Scope): (String, Scope) = expression match {
      case BeStartProgram(sequence) => sequence.fold("" -> scope)(node(_, scope))
      case sequence: BeSequence => this.sequence(sequence, scope)
      case BeIfElse(condition, thenBody, elseBody) => ifElse(condition, thenBody, elseBody, scope)
      case BeWhile(condition, body) =>
        val (text, after) = block(s"while (${conditionText(condition, scope)}) {", body, scope)
        text -> after
      case BeRepeatNr(amount, body) =>
        val inner = scope.copy(repeatDepth = scope.repeatDepth + 1)
        val counter = (Iterator("i", "j", "k", "m", "n") ++ Iterator.from(1).map("i" + _)).filterNot(usedNames).drop(inner.repeatDepth - 1).next()
        val (text, after) = block(s"for (int $counter = 0; $counter < ${value(amount, scope)}; $counter++) {", body, inner)
        text -> after.copy(repeatDepth = scope.repeatDepth)
      case loop: BeFor => countingLoop(loop, scope)
      case loop: BeForEach => forEach(loop, scope)
      case dependency: BeDependency => dependency.definition(Java).getOrElse("") -> scope
      case function: BeDefineFunction => this.function(function, scope) -> scope
      case owner: BeDefineClass => defineClass(owner, scope) -> scope
      case variable: BeDefineVariable => variableLine(variable, scope) -> scope.declaring(javaName(variable))
      case BeAssignVariable(target, value) => assignment(target, value, scope)
      case BeReturn(value) => value.fold("return;")(result =>
        s"return ${if scope.returnType.contains(BeDataType.Int) && result.staticInformationExpression.staticType != BeDataType.Int then s"(int) ${operand(result, scope)}" else scope.returnType.filter(_ == BeDataType.Numeric).fold(this.value(result, scope))(asNumber(result, _, scope))};") -> scope
      case other => value(other, scope) -> scope
    }

    /** A statement of a block: `node` with the semicolon Java needs. */
    private def statement(expression: BeExpression, scope: Scope): (String, Scope) = {
      val (text, after) = node(expression, scope)
      val terminated = expression match {
        case source: BeExpressionUnsupported if !text.trim.endsWith(";") && !text.contains("{") && !text.trim.endsWith("}") => text + ";"
        case _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeReturn | _: BeDefineClass |
             _: BeDefineFunction | _: BeDependency | _: BeSingleLineComment | _: BeExpressionUnsupported | _: BeExpressionUnparsable | _: BeStartProgram => text
        case _ => text + ";"
      }
      terminated -> after
    }

    private def statements(body: Seq[BeExpression], scope: Scope): (Vector[String], Scope) =
      body.foldLeft((Vector.empty[String], scope)) { case ((lines, current), item) =>
        val (text, after) = statement(item, current)
        (lines :+ text, after)
      }

    /** A sequence; a loop whose variable later statements read, which Python keeps after the loop, gets that variable
      * declared before it with a default (Java requires a value), and the loop copies into it.
      */
    private def sequence(sequence: BeSequence, scope: Scope): (String, Scope) = {
      def usedAfter(loopVariable: BeDefineVariable, index: Int) = !scope.declared(javaName(loopVariable)) &&
        !sequence.body.take(index).exists {
          case BeAssignVariable(variable, _) => javaName(variable) == javaName(loopVariable)
          case variable: BeDefineVariable => javaName(variable) == javaName(loopVariable)
          case _ => false
        } &&
        sequence.body.drop(index + 1).exists(_.subtree.exists {
          case BeUseValue(BeUseValueReference(variable), _) => javaName(variable) == javaName(loopVariable)
          case BeAssignVariable(variable, _) => javaName(variable) == javaName(loopVariable)
          case _ => false
        })
      val body = sequence.body.zipWithIndex.flatMap {
        case (loop: BeFor, index) if usedAfter(loop.variable, index) => Seq(BeAssignVariable(loop.variable, BeUseValue(BeDataValueLiteral("0"), None)), loop)
        case (loop: BeForEach, index) if usedAfter(loop.variable, index) =>
          val default = ListFunctionality.defaultItem(loop.variable.variableType).fold(BeUseValue(BeDataValueUnit(), None))(raw =>
            BeUseValue(BeDataValueLiteral(raw), None))
          Seq(BeAssignVariable(loop.variable, default), loop)
        case (statement, _) => Seq(statement)
      }
      val (lines, after) = statements(body, scope)
      lines.filter(_.nonEmpty).mkString("\n") -> after
    }

    /** A header, the indented body and the closing brace. */
    private def block(header: String, body: BeSequence, scope: Scope): (String, Scope) = {
      val (text, after) = node(body, scope)
      s"$header\n${indentBody(text)}\n}" -> after
    }

    /** Indents each line of a block body; a line continuing a multi-line literal keeps its text. */
    private def indentBody(text: String): String = {
      val lines = text.split("\n").toIndexedSeq
      val continued = it.evadid.core.util.CodeStringBuilderMutable.continuesLiteral(lines)
      lines.indices.map(index => if continued(index) then lines(index) else "    " + lines(index)).mkString("\n")
    }

    private def ifElse(condition: BeSequence, thenBody: BeSequence, elseBody: BeSequence, scope: Scope): (String, Scope) = {
      val (thenText, afterThen) = node(thenBody, scope)
      val header = s"if (${conditionText(condition, scope)}) {\n${indentBody(thenText)}"
      // An else branch holding only another if is written as an else-if chain.
      def branches(otherwise: BeSequence, current: Scope): (String, Scope) = otherwise.body match {
        case Seq(BeIfElse(nextCondition, nextThen, nextElse)) =>
          val (text, after) = node(nextThen, current)
          val (rest, end) = branches(nextElse, after)
          s"\n} else if (${conditionText(nextCondition, current)}) {\n${indentBody(text)}$rest" -> end
        case Seq() => "\n}" -> current
        case _ =>
          val (text, after) = node(otherwise, current)
          s"\n} else {\n${indentBody(text)}\n}" -> after
      }
      val (rest, after) = branches(elseBody, afterThen)
      (header + rest) -> after
    }

    /** Java conditions must be booleans: numbers compare with zero and text with the empty string. */
    private def conditionText(condition: BeSequence, scope: Scope): String = condition.body match {
      case Seq(single) => truthValue(single, value(single, scope))
      case _ => node(condition, scope)._1.replaceAll("\n", "").stripSuffix(";")
    }

    /** Whether a counting loop counts down. Snap's two-way `for` can only be decided for literal bounds; with computed
      * bounds it counts up.
      */
    private def countsDown(start: String, end: String, direction: BeFor.Direction): Boolean = direction match {
      case BeFor.Direction.Up => false
      case BeFor.Direction.Down => true
      case BeFor.Direction.Either => start.toIntOption.zip(end.toIntOption).exists(_ > _)
    }

    /** The counter keeps its type (`for (double d = 0; …)`; an untyped one counts as `double`). Java scopes a loop's own
      * counter to the loop, so a variable declared before it, which keeps its last value afterwards as in Python, is
      * counted with a fresh counter copied into it at the start of each pass; the reader reads that form back.
      */
    private def countingLoop(loop: BeFor, scope: Scope): (String, Scope) = {
      val name = javaName(loop.variable)
      val start = value(loop.start, scope).replaceAll("\n", "").trim
      val end = value(loop.end, scope).replaceAll("\n", "").trim
      val down = countsDown(start, end, loop.direction)
      def range(counterType: String, counter: String, body: BeSequence): (String, Scope) = {
        val header = if down then s"for ($counterType $counter = $start; $counter >= $end; $counter--) {"
          else s"for ($counterType $counter = $start; $counter <= $end; $counter++) {"
        block(header, body, scope)
      }
      if !scope.declared(name) then {
        val counterType = loop.variable.variableType match {
          case BeDataType.Int => "int"
          case _ => "double"
        }
        range(counterType, name, loop.body)
      } else {
        val counter = Iterator.from(2).map(index => s"$name$index").filterNot(candidate => usedNames(candidate) || scope.declared(candidate)).next()
        val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(loop.variable.copy(name = BeEntityName.fromCodeString(counter),
          initValue = None)), None))
        range("int", counter, loop.body.copy(body = copy +: loop.body.body))
      }
    }

    /** `for (T x : c)` over a list or set, `for (K k : d.keySet())` over a dictionary's keys. As for counting loops, a
      * variable declared before the loop is set from a fresh one at the start of each pass.
      */
    private def forEach(loop: BeForEach, scope: Scope): (String, Scope) = {
      val name = javaName(loop.variable)
      val collectionType = loop.collection.staticInformationExpression.staticType
      val collection = collectionType match {
        case _: BeDataType.DictType => s"${operand(loop.collection, scope)}.keySet()"
        case _ => value(loop.collection, scope)
      }
      if !scope.declared(name) then block(s"for (${javaType(loop.variable)} $name : $collection) {", loop.body, scope)
      else {
        val item = Iterator.from(2).map(index => s"$name$index").filterNot(candidate => usedNames(candidate) || scope.declared(candidate)).next()
        val itemType = BeForEach.itemType(collectionType).getOrElse(loop.variable.variableType)
        val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(BeDefineVariable(BeEntityName.fromCodeString(item), itemType)), None))
        block(s"for (${typeName(itemType)} $item : $collection) {", loop.body.copy(body = copy +: loop.body.body), scope)
      }
    }

    // Definitions

    private def variableLine(variable: BeDefineVariable, scope: Scope): String =
      variable.initValue.fold(s"${javaType(variable)} ${javaName(variable)}")(initial => s"${javaType(variable)} ${javaName(variable)} = ${asNumber(initial, variable.variableType, scope)}")

    private def function(function: BeDefineFunction, scope: Scope): String = {
      val info = function.functionTypeInfo
      if info.isNamed.isEmpty && info.funcType != BeDefineFunction.Constructor then
        throw UnsupportedOperationException("Anonymous function declarations have no Java form.")
      val inner = scope.copy(returnType = function.outputs.headOption.map(_.variableType), declared = scope.declared ++ function.inputs.map(javaName),
        localNames = (function.inputs ++ function.body.subtree.collect { case variable: BeDefineVariable => variable } ++
          ModuleLayout.assigned(function.body)).map(javaName).toSet)
      val parameters = function.inputs.map(input => variableLine(input, inner).replace("\n", "")).mkString("(", ", ", ")")
      val outputType = typeName(function.outputs.map(_.variableType).getOrElse(BeDataType.Unit))
      def plain = s"$outputType ${entityName(info.displayName)}$parameters {"
      val header = info.funcType match {
        case BeDefineFunction.Constructor =>
          val owner = info.isMethodInClass.getOrElse(throw IllegalArgumentException("Constructor requires an owning class."))
          s"${className(owner.name)}$parameters {"
        case BeDefineFunction.StaticMethod if function.inputs.isEmpty && EntryFunction.isMainName(info.displayName) &&
            scope.entryClass.exists(owner => info.isMethodInClass.exists(_.name == owner.name)) =>
          "public static void main(String[] unusableArgs) {"
        case BeDefineFunction.StaticMethod => "static " + plain
        case BeDefineFunction.Function if scope.insideMain => "static " + plain
        case _ => plain
      }
      block(header, function.body, inner)._1
    }

    private def defineClass(owner: BeDefineClass, scope: Scope): String = {
      val inner = scope.copy(declared = owner.attributes.map(javaName).toSet, ownClass = Some(owner.name))
      val fields = owner.staticAttributes.map(attribute => "static " + variableLine(attribute, inner) + ";") ++
        owner.attributes.map(attribute => variableLine(attribute, inner) + ";")
      val methods = owner.methods.map(function(_, inner))
      val groups = Seq(fields.mkString("\n")).filter(_.nonEmpty) ++ methods
      s"class ${className(owner.name)} {\n${indent(groups.mkString("\n\n"))}\n}"
    }

    private def assignment(target: BeDefineVariable, assigned: BeExpression, scope: Scope): (String, Scope) = {
      val name = javaName(target)
      val targetType = javaType(target)
      val written = if targetType == "int" && !isJavaInt(assigned) && isJavaInt(assigned, wholeRemainder = true) then s"(int) ${operand(assigned, scope)}"
        else asNumber(assigned, target.variableType, scope)
      (if scope.declared(name) then s"$name = $written" else s"$targetType $name = $written") -> scope.declaring(name)
    }

    // Values

    /** An operand: operator calls in parentheses. */
    private def operand(expression: BeExpression, scope: Scope): String = {
      val written = value(expression, scope)
      expression match {
        case call: BeFunctionCall if call.isOperator => s"($written)"
        case _ => written
      }
    }

    def value(expression: BeExpression, scope: Scope): String = expression match {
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
      case BeUseValue(BeDataValueLiteral(raw @ ("True" | "False")), _) => raw.toLowerCase
      // Java strings are double-quoted: Python's '…' literals keep their text.
      case BeUseValue(BeDataValueLiteral(raw), _) if StringLiteral.isQuoted(raw) => StringLiteral.quote(StringLiteral.content(raw))
      case BeUseValue(BeDataValueLiteral(raw), _) => raw
      case call: BeFunctionCall => this.call(call, scope)
      case BeStartProgram(_) | _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeDefineFunction |
           _: BeDefineClass | _: BeDefineVariable | _: BeAssignVariable | _: BeReturn | _: BeDependency => node(expression, scope)._1
      case other => throw UnsupportedOperationException(s"${other.getClass.getSimpleName} has no Java form.")
    }

    private def call(call: BeFunctionCall, scope: Scope): String = call.funcDef.intrinsic match {
      case Some(intrinsic) if it.evadid.vm.pipeline.intrinsics.TextIntrinsics.intrinsics(intrinsic) => textOperation(call, scope)
      case Some(BeIntrinsic.Pi) => "Math.PI"
      case Some(BeIntrinsic.RoundHalfUp) => s"(int) Math.round(${value(call.arguments.head, scope)})"
      case Some(BeIntrinsic.RandomInteger) => s"WorkbookRandom.between(${call.arguments.map(asNumber(_, BeDataType.Int, scope)).mkString(", ")})"
      case _ if ListFunctionality.isListOperation(call.funcDef) => listOperation(call, scope)
      case _ if SetFunctionality.isSetOperation(call.funcDef) || DictFunctionality.isDictOperation(call.funcDef) => setOrDictOperation(call, scope)
      case Some(BeIntrinsic.Print | BeIntrinsic.PrintErr) if call.arguments.isEmpty => s"${printer(call)}(\"\")"
      case Some(BeIntrinsic.Print | BeIntrinsic.PrintErr) if call.arguments.size > 1 =>
        // Joining is left-associative, just like the shared text + operator read from this source.
        val terms = call.arguments.map(operand(_, scope)).flatMap(argument => Seq("\" \"", argument)).drop(1)
        val joined = terms.reduceLeft((left, right) => s"($left + $right)")
        s"${printer(call)}(${joined.drop(1).dropRight(1)})"
      case Some(intrinsic) if builtins(intrinsic) => builtin(call, scope)
      case _ if call.isOperator => operator(call, scope)
      case _ =>
        if call.funcDef.functionTypeInfo.isNamed.isEmpty && !call.target.isInstanceOf[BeCallTarget.Constructor] then
          throw UnsupportedOperationException("Anonymous function calls have no Java form.")
        s"${callName(call, scope)}(${call.funcDef.inputs.map(input => value(call.parameterValueMap(input), scope)).mkString(", ")})"
    }

    private def textOperation(call: BeFunctionCall, scope: Scope): String = {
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
        case other => throw IllegalArgumentException(s"$other is not a text operation")
      }
    }

    private def isText(expression: BeExpression): Boolean = expression.staticInformationExpression.staticType == BeDataType.String

    /** Java conditions and logical operands must be booleans: numbers compare with zero and text with the empty string,
      * as Python and Snap treat them as truth values. `written` is the operand form.
      */
    private def truthValue(expression: BeExpression, written: String): String = expression.staticInformationExpression.staticType match {
      case BeDataType.Int | BeDataType.Numeric => s"$written != 0"
      case BeDataType.String => s"!$written.isEmpty()"
      case _ => written
    }

    private val builtins: Set[BeIntrinsic] = Set(BeIntrinsic.ToInteger, BeIntrinsic.ToNumber, BeIntrinsic.ToText, BeIntrinsic.ToBoolean,
      BeIntrinsic.Absolute, BeIntrinsic.Maximum, BeIntrinsic.Minimum, BeIntrinsic.SquareRoot, BeIntrinsic.Random)

    /** A built-in call: numbers are cast and text is parsed (by the argument's static type), `bool` of a number compares
      * with zero; every other built-in is written as the intrinsic table spells its shared name ([[IntrinsicSpellings]]).
      */
    private def builtin(call: BeFunctionCall, scope: Scope): String = {
      val arguments = call.arguments
      def spelled = {
        val name = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
        val path = IntrinsicSpellings.spelling(Java, Seq(name), arguments.size)
          .getOrElse(throw ProgrammingConversionException.unsupported(s"$name takes a different number of values in Java."))
        s"${path.mkString(".")}(${arguments.map(value(_, scope)).mkString(", ")})"
      }
      (call.funcDef.intrinsic.get, arguments) match {
        case (BeIntrinsic.ToInteger, Seq(argument)) if !isText(argument) => s"(int) ${operand(argument, scope)}"
        case (BeIntrinsic.ToNumber, Seq(argument)) if !isText(argument) => s"(double) ${operand(argument, scope)}"
        case (BeIntrinsic.ToBoolean, Seq(argument)) => argument.staticInformationExpression.staticType match {
          case BeDataType.Boolean => value(argument, scope)
          case BeDataType.Int | BeDataType.Numeric => s"${operand(argument, scope)} != 0"
          case _ => throw ProgrammingConversionException.unsupported(
            "Java has no truth value for this bool(...) argument. Compare it explicitly, for example with != 0.")
        }
        case _ => spelled
      }
    }

    /** `System.out.println` or `System.err.println`, as the intrinsic table spells console output. */
    private def printer(call: BeFunctionCall): String =
      spelled(Seq(if call.funcDef.intrinsic.contains(BeIntrinsic.PrintErr) then "print_to_err" else "print"), 1)

    /** The Java path of the shared function `path`, from the intrinsic table. */
    private def spelled(path: Seq[String], arity: Int): String = IntrinsicSpellings.spelling(Java, path, arity).map(_.mkString("."))
      .getOrElse(throw ProgrammingConversionException.unsupported(s"${path.mkString(".")} has no Java form."))

    private def callName(call: BeFunctionCall, scope: Scope): String = {
      val definition = call.funcDef
      val name = entityName(definition.functionTypeInfo.displayName)
      def owner = definition.functionTypeInfo.isMethodInClass.getOrElse(throw IllegalArgumentException("Method or constructor has no owning class."))
      definition.intrinsic match {
        case None if call.target.isInstanceOf[BeCallTarget.StaticMethod] && scope.ownClass.exists(own =>
            definition.functionTypeInfo.isMethodInClass.exists(_.name.universalInterpretation() == own.universalInterpretation())) => name
        case Some(BeIntrinsic.Print | BeIntrinsic.PrintErr) => printer(call)
        case Some(BeIntrinsic.Turtle) => spelled(Seq("turtle", definition.functionTypeInfo.displayName.universalInterpretation()), call.arguments.size)
        case Some(intrinsic) if KnownDependencies.javaCall(intrinsic).nonEmpty => KnownDependencies.javaCall(intrinsic).get
        case _ if call.target.isInstanceOf[BeCallTarget.Function] && !scope.insideMain &&
            moduleFunctions(definition.functionTypeInfo.displayName.universalInterpretation()) => "Main." + name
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

    private def operator(call: BeFunctionCall, scope: Scope): String = {
      val symbol = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
      val values = call.arguments
      // Java compares text by content with equals, and only booleans are truth values.
      def truth(expression: BeExpression) = {
        val written = operand(expression, scope)
        val text = truthValue(expression, written)
        if text != written && symbol == "not" then s"($text)" else text
      }
      // Java's `+` converts a value it joins to text itself, so `String.valueOf` is left out where another operand is text.
      def joinedText(index: Int) = symbol == "+" && values.zipWithIndex.exists((other, at) => at != index && isText(other) && !isToText(other))
      val arguments = if Set("and", "or", "not")(symbol) then values.map(truth)
        else values.zipWithIndex.map {
          case (call: BeFunctionCall, index) if isToText(call) && joinedText(index) => operand(call.arguments.head, scope)
          case (expression, _) => operand(expression, scope)
        }
      (symbol, values) match {
        case ("fmod", Seq(_, _)) if values.forall(isJavaInt(_, wholeRemainder = true)) => s"${arguments.head} % ${arguments(1)}"
        case ("==" | "!=", Seq(_, _)) if values.exists {
          case BeUseValue(BeDataValueUnit(), _) => true
          case _ => false
        } => arguments.mkString(s" $symbol ")
        case ("//", Seq(_, _)) if call.staticInformationExpression.staticType == BeDataType.Int =>
          s"Math.floorDiv(${arguments.mkString(", ")})"
        case ("%", Seq(_, _)) if call.staticInformationExpression.staticType == BeDataType.Int =>
          s"Math.floorMod(${arguments.mkString(", ")})"
        case (_, Seq(_, _)) if OperatorIntrinsics.javaArithmeticHelper(call).nonEmpty =>
          s"${OperatorIntrinsics.javaArithmeticClass}.${OperatorIntrinsics.javaArithmeticHelper(call).get}(${arguments.mkString(", ")})"
        case ("quotient", Seq(_, _)) => s"(double) ${arguments.head} / ${arguments(1)}"
        case ("/", Seq(_, _)) =>
          val divisor = arguments(1)
          // Division is true division; with two whole-number operands Java would truncate.
          if arguments.head.matches("[0-9]+") then s"${arguments.head}.0 / $divisor"
          else if divisor.matches("[0-9]+") then s"${arguments.head} / $divisor.0"
          else if values.forall(_.staticInformationExpression.staticType == BeDataType.Int) then s"(double) ${arguments.head} / $divisor"
          else s"${arguments.head} / $divisor"
        case ("*", Seq(left, right)) if isText(left) => s"${operand(left, scope)}.repeat(Math.max(0, ${asNumber(right, BeDataType.Int, scope)}))"
        case ("*", Seq(left, right)) if isText(right) => s"${operand(right, scope)}.repeat(Math.max(0, ${asNumber(left, BeDataType.Int, scope)}))"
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
    private def listOperation(call: BeFunctionCall, scope: Scope): String = {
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
        case (other, _) => throw IllegalArgumentException(s"$other is not a list operation")
      }
    }

    /** Java sets and maps ([[SetFunctionality]], [[DictFunctionality]]), mutable and in insertion order like the shared
      * runtime's: `new LinkedHashSet<>()`, `new LinkedHashSet<>(List.of(a, b))` (`List.of`, as `Set.of` rejects
      * duplicates), `s.add(x)`, `s.remove(x)`, `s.contains(x)`, `s.size()`; `new LinkedHashMap<>()`,
      * `new LinkedHashMap<>(Map.of(k, v, …))` (more than ten entries with
      * `Map.ofEntries(Map.entry(k, v), …)`), `d.get(k)`, `d.getOrDefault(k, v)`, `d.put(k, v)`, `d.containsKey(k)`,
      * `d.remove(k)`, `d.size()`, `new ArrayList<>(d.keySet())`, `new ArrayList<>(d.values())`; copies
      * `new LinkedHashSet<>(c)`, `new LinkedHashMap<>(d)`. Items, keys and values are cast to the boxed type like list items.
      */
    private def setOrDictOperation(call: BeFunctionCall, scope: Scope): String = {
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
    private def isJavaInt(expression: BeExpression, wholeRemainder: Boolean = false): Boolean = expression match {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim.matches("-?[0-9]+")
      case BeUseValue(BeUseValueReference(variable), _) => loopCounters(variable) || variable.variableType == BeDataType.Int
      case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToInteger) => true
      case call: BeFunctionCall if call.isOperator =>
        val operator = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
        (Set("+", "-", "*")(operator) || wholeRemainder && operator == "fmod") &&
          call.arguments.nonEmpty && call.arguments.forall(isJavaInt(_, wholeRemainder))
      case other => other.staticInformationExpression.staticType == BeDataType.Int
    }

    /** `expression` as a Java `int` or `double` where `wanted` is one; other values are written unchanged. */
    private def asNumber(expression: BeExpression, wanted: BeDataType, scope: Scope): String = {
      val written = value(expression, scope)
      wanted match {
        case BeDataType.Int if !isJavaInt(expression) && expression.staticInformationExpression.staticType == BeDataType.Numeric => s"(int) ${operand(expression, scope)}"
        case BeDataType.Numeric if written.matches("-?[0-9]+") => written + ".0"
        case BeDataType.Numeric if isJavaInt(expression) => s"(double) ${operand(expression, scope)}"
        case _ => written
      }
    }
  }
}
