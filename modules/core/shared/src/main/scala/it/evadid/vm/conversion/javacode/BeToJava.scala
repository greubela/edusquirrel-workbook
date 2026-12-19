package it.evadid.vm.conversion.javacode

import it.evadid.vm.BeProgram
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeVisibility, BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.writing.{PartRole, WritingPattern, WrittenPart}
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout}
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{LayoutStyle, PipelineDiagnostic}
import it.evadid.vm.conversion.layer.SourceText.indent
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.core.util.text.CodeStringBuilderMutable


/** The one writer of Java: a `BeExpression` as Java text in the normalized form the reading patterns produce (`i = i + 1`,
  * `x = x + y`; no `++` or `+=`). Choices that need types, bound calls or scopes are made here: casts or parsing,
  * `.equals` for text, truth values, true division, list item casts, `Main.f(…)`, declarations on first assignment.
  *
  * A program is its object classes followed by `public class Main`, whose static members hold the module and whose `main` runs
  * the main sequence ([[ModuleLayout]]); a program of classes started by one class's static `main`
  * ([[EntryFunction.entryClass]]) is just its classes. Each class is one part of the written program ([[JavaWriter]]);
  * the generated `Main` is its global code. Written apart, the unused code (the `unused_code` functions) is the class
  * `UnusedCode` of their static methods.
  */
private[vm] object BeToJava {
  /** `program`'s classes and `Main` as parts, names spelled in `humanLanguage`, with the imports they share; an
    * expression other than a program is a program of it. With `unusedCodeApart`, the `unused_code` functions are the
    * last part, the class `UnusedCode`, instead of members of `Main`.
    *
    * As loose code (`kind` [[SourceKind.JavaStatements]], JShell's `.jsh`), `Main`'s members stand outside any class,
    * followed by the body of its `main` as statements, and the unused code is its static methods alone: the reader
    * reads static fields and methods outside a class as module code and the other statements as `main`'s body.
    *
    * Also the changes written as Java writes them ([[JavaWritingPatterns]]), in writing order.
    */
  def program(program: BeExpression, humanLanguage: HumanLanguage, kind: SourceKind = SourceKind.JavaCompilationUnit,
      unusedCodeApart: Boolean = false): (Option[String], Vector[WrittenPart], Vector[PipelineDiagnostic]) = {
    val whole = program match {
      case start: BeStartProgram => start
      case sequence: BeSequence => BeStartProgram(Some(sequence))
      case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
    }
    val writer = new Writer(whole, humanLanguage, kind == SourceKind.JavaStatements)
    val (parts, reported) = writer.classes(whole, unusedCodeApart)
    (writer.imports(whole), parts, reported)
  }

  /** One statement or value as Java, e.g. for labels and messages. A whole program is its classes' texts. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage): String = expression match {
    case whole: BeStartProgram =>
      val (imports, parts, _) = program(whole, humanLanguage)
      JavaWriter.module(imports, parts)
    case other =>
      val writer = new Writer(other, humanLanguage, loose = false)
      writer.node(other, writer.initialScope)._1
  }

  /** Lists are written as `java.util` lists. */
  val listImports: String = "import java.util.ArrayList;\nimport java.util.Collections;\nimport java.util.List;"

  /** Sets are written as `LinkedHashSet`s made from `List.of`, which keep the insertion order of the shared runtime. */
  val setImports: String = "import java.util.LinkedHashSet;\nimport java.util.List;\nimport java.util.Set;"

  /** Dictionaries are written as `LinkedHashMap`s, which keep the insertion order of the shared runtime and Python. */
  val mapImports: String = "import java.util.LinkedHashMap;\nimport java.util.Map;"

  /** The program's layout and statements; values are [[JavaValues]]'. */

  /** With `loose`, the program's module is written as loose code (see [[program]]). */
  private final class Writer(root: BeExpression, humanLanguage: HumanLanguage, loose: Boolean) {
    private val names = JavaNames(humanLanguage)

    import names.*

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
      case definition: BeDefineFunction if definition.functionTypeInfo.isMethodInClass.isEmpty => definition.universalName
    }.toSet

    if statements.exists {
      case definition: BeDefineClass => definition.name.universalInterpretation() == "turtle"
      case _ => false
    } && nodes.exists {
      case call: BeFunctionCall => TurtleOperations.isTurtleMethod(call.funcDef)
      case _ => false
    } then throw ProgrammingConversionException.unsupported(
      "A user class named Turtle conflicts with the Java turtle library. Rename the class before conversion.")

    val initialScope: JavaScope = JavaScope(Set.empty, insideMain = false, None, Set.empty, 0, None)

    private val values = JavaValues(names, humanLanguage, if loose then Set.empty else moduleFunctions, loopCounters, node)

    import values.{assignedNumber, isJavaInt, operand, truthValue, value}

    // Programs

    /** Object classes, then `public class Main` (global code is public) with static fields and methods and the `main` entry point. */
    def classes(whole: BeStartProgram, unusedCodeApart: Boolean): (Vector[WrittenPart], Vector[PipelineDiagnostic]) = EntryFunction.entryClass(whole) match {
      case entry@Some(_) => classesOnly(whole, initialScope.copy(entryClass = entry), withEntryCall = false)
      case None => moduleClass(whole, unusedCodeApart)
    }

    /** The `java.util` imports of the lists, sets and dictionaries `whole` uses, sorted; a dictionary's keys and values are
      * written as new lists.
      */
    def imports(whole: BeStartProgram): Option[String] = {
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

    /** The part of a program item: a class keyed by its name in the program, anything else `Main`, the global code. */
    private def part(item: Option[BeExpression], text: String): WrittenPart = item match {
      case Some(BeExpressionUnsupported.OfClass(name)) => WrittenPart(PartRole.ClassDefinition(name), name, className(name), text)
      case Some(owner: BeDefineClass) =>
        WrittenPart(PartRole.ClassDefinition(owner.name), BeEntityName.fromCodeString(className(owner.name)), className(owner.name), text)
      case _ if loose => WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("main"), "main", text)
      case _ => WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("Main"), "Main", text)
    }

    /** A program of classes only; `withEntryCall` keeps its last statement (which then is no start). Comments stay with
      * the class after them; comments after the last class stay with that class.
      */
    private def classesOnly(whole: BeStartProgram, scope: JavaScope, withEntryCall: Boolean): (Vector[WrittenPart], Vector[PipelineDiagnostic]) = {
      val body = whole.startSequence.toSeq.flatMap(_.body)
      val items = (if withEntryCall then body else body.dropRight(1)).map(item => node(item, scope) -> item)
      val (grouped, trailing) = items.foldLeft((Vector.empty[WrittenPart], Vector.empty[String])) {
        case ((done, comments), ((text, _), _: BeSingleLineComment)) => (done, comments :+ text)
        case ((done, comments), ((text, _), item)) => (done :+ part(Some(item), (comments :+ text).mkString("\n")), Vector.empty)
      }
      (if trailing.isEmpty || grouped.isEmpty then grouped
      else grouped.init :+ grouped.last.copy(text = (grouped.last.text +: trailing).mkString("\n")), items.flatMap(_._1._2.reported).toVector)
    }

    private def moduleClass(whole: BeStartProgram, unusedCodeApart: Boolean): (Vector[WrittenPart], Vector[PipelineDiagnostic]) = {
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
        case BeExpressionUnsupported.OfClass(_) => true
        case _: BeDefineClass | _: BeSingleLineComment => true
        case _ => false
      } && layout.module.exists(ModuleLayout.isClass) then classesOnly(whole, initialScope, withEntryCall = true)
      else {
        if layout.module.exists {
          case owner: BeDefineClass => className(owner.name) == "Main"
          case _ => false
        } then throw ProgrammingConversionException.unsupported("A class Main next to module code has no Java form: Java keeps the module in class Main.")
        val scope = initialScope.copy(insideMain = true, declared = layout.module.collect {
          case BeAssignVariable(target, _) => javaName(target)
          case variable: BeDefineVariable => javaName(variable)
        }.toSet)
        final case class Parts(classes: Vector[WrittenPart] = Vector.empty, members: Vector[(Boolean, String)] = Vector.empty,
            unused: Vector[String] = Vector.empty, comments: Vector[String] = Vector.empty, reported: Vector[PipelineDiagnostic] = Vector.empty) {
          def withComments(text: String): String = (comments :+ text).mkString("\n")

          /** `item` written in `itemScope`, its reports added. */
          def written(item: BeExpression, itemScope: JavaScope): (String, Parts) = {
            val (text, after) = node(item, itemScope)
            text -> copy(reported = reported ++ after.reported)
          }
        }
        // Comments stay with the item that follows them.
        val parts = layout.module.foldLeft(Parts()) {
          case (parts, comment: BeSingleLineComment) => parts.copy(comments = parts.comments :+ node(comment, scope)._1)
          case (parts, source@BeExpressionUnsupported.OfClass(_)) =>
            parts.copy(classes = parts.classes :+ part(Some(source), parts.withComments(source.sourceFor(Java))), comments = Vector.empty)
          case (parts, definition: BeDefineClass) =>
            val (text, next) = parts.written(definition, scope.copy(insideMain = false))
            next.copy(classes = parts.classes :+ part(Some(definition), parts.withComments(text)), comments = Vector.empty)
          case (parts, definition: BeDefineFunction) if unusedCodeApart && BeProgram.isUnusedCode(definition) =>
            val (text, next) = parts.written(definition, scope)
            next.copy(unused = parts.unused :+ parts.withComments(text), comments = Vector.empty)
          case (parts, BeAssignVariable(target, value)) =>
            parts.copy(members = parts.members :+ (true -> parts.withComments(s"static ${typed(target)} = ${values.value(value, scope)};")),
              comments = Vector.empty)
          case (parts, variable: BeDefineVariable) =>
            parts.copy(members = parts.members :+ (true -> parts.withComments(s"static ${variableLine(variable, scope)};")), comments = Vector.empty)
          case (parts, other) =>
            val (text, next) = parts.written(other, scope)
            next.copy(members = parts.members :+ (false -> parts.withComments(text)), comments = Vector.empty)
        }
        val (mainText, afterMain) = node(BeSequence.optionalBody((layout.main ++ entryBody).toList), scope)
        val body = mainText.trim
        // Members in the module's order; consecutive fields form one group.
        val members = parts.members.foldLeft(Vector.empty[(Boolean, String)]) {
          case (done, (true, field)) if done.lastOption.exists(_._1) => done.init :+ (true -> (done.last._2 + "\n" + field))
          case (done, member) => done :+ member
        }.map(_._2)
        // Libraries (Turtle, WorkbookText, …) are dependencies, not classes of the program: the state lists them in its
        // `availableDependencies`, and a BlueJ project adds their files (ProjectLayout).
        val unusedCode = Option.when(parts.unused.nonEmpty) {
          val name = className(BeProgram.unusedCodeName(1))
          val methods = parts.unused.mkString("\n\n")
          WrittenPart(PartRole.UnusedCode, BeEntityName.fromCodeString(name), name, if loose then methods else s"class $name {\n${indent(methods)}\n}")
        }
        val global = if loose then (members ++ Option.when(body.nonEmpty)(body)).mkString("\n\n")
        else s"public class Main {\n${indent((members :+ s"public static void main(String[] unusableArgs) {\n${indent(body)}\n}").mkString("\n\n"))}\n}"
        ((parts.classes :+ part(None, global)) ++ unusedCode, parts.reported ++ afterMain.reported)
      }
    }

    // Statements

    /** `expression` as it stands, with the scope after it: values without a semicolon, statements as written. */
    def node(expression: BeExpression, scope: JavaScope): (String, JavaScope) = expression match {
      case BeStartProgram(sequence) => sequence.fold("" -> scope)(node(_, scope))
      case sequence: BeSequence => this.sequence(sequence, scope)
      case BeIfElse(condition, thenBody, elseBody) => ifElse(condition, thenBody, elseBody, scope)
      case BeWhile(condition, body) =>
        val (text, after) = block(s"while (${conditionText(condition, scope)}) {", body, scope)
        text -> after
      case BeRepeatNr(amount, body) =>
        val inner = scope.copy(repeatDepth = scope.repeatDepth + 1)
        val counter = (Iterator("i", "j", "k", "m", "n") ++ Iterator.from(1).map("i" + _)).filterNot(usedNames).drop(inner.repeatDepth - 1).next()
        val (text, after) = block(s"for (int $counter = 0; $counter < ${value(amount, scope)}; $counter = $counter + 1) {", body, inner)
        text -> after.copy(repeatDepth = scope.repeatDepth)
      case loop: BeFor => countingLoop(loop, scope)
      case loop: BeForEach => forEach(loop, scope)
      case dependency: BeDependency => dependency.definition(Java).getOrElse("") -> scope
      case function: BeDefineFunction => this.function(function, scope)
      case owner: BeDefineClass => defineClass(owner, scope)
      case variable: BeDefineVariable => variableLine(variable, scope) -> scope.declaring(javaName(variable))
      case BeAssignVariable(target, value) => assignment(target, value, scope)
      case BeReturn(value) => value.fold("return;")(result =>
        s"return ${if scope.returnType.contains(BeDataType.Int) && result.staticInformationExpression.staticType != BeDataType.Int then s"(int) ${operand(result, scope)}" else scope.returnType.filter(_ == BeDataType.Numeric).fold(values.value(result, scope))(assignedNumber(result, _, scope))};") -> scope
      case call: BeFunctionCall if values.joinsPrinted(call) => value(call, scope) -> scope.reporting(JavaWritingPatterns.PrintedValuesJoined.joined(call.arguments.size))
      case other => value(other, scope) -> scope
    }

    /** A statement of a block: `node` with the semicolon Java needs. */
    private def statement(expression: BeExpression, scope: JavaScope): (String, JavaScope) = {
      val (text, after) = node(expression, scope)
      val terminated = expression match {
        case source: BeExpressionUnsupported if !text.trim.endsWith(";") && !text.contains("{") && !text.trim.endsWith("}") => text + ";"
        case _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeReturn | _: BeDefineClass |
             _: BeDefineFunction | _: BeDependency | _: BeSingleLineComment | _: BeExpressionUnsupported | _: BeExpressionUnparsable | _: BeStartProgram => text
        case _ => text + ";"
      }
      terminated -> after
    }

    private def statements(body: Seq[BeExpression], scope: JavaScope): (Vector[String], JavaScope) =
      body.foldLeft((Vector.empty[String], scope)) { case ((lines, current), item) =>
        val (text, after) = statement(item, current)
        (lines :+ text, after)
      }

    /** A sequence; a loop whose variable later statements read, which Python keeps after the loop, gets that variable
      * declared before it with a default (Java requires a value), and the loop copies into it ([[countingLoop]]).
      */
    private def sequence(sequence: BeSequence, scope: JavaScope): (String, JavaScope) = {
      def usedAfter(loopVariable: BeDefineVariable, index: Int) = {
        val name = javaName(loopVariable)
        !scope.declared(name) && !sequence.body.take(index).exists {
          case BeAssignVariable(assigned, _) => javaName(assigned) == name
          case defined: BeDefineVariable => javaName(defined) == name
          case _ => false
        } && sequence.body.drop(index + 1).exists(WritingPattern.mentions(_, name, javaName))
      }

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
    private def block(header: String, body: BeSequence, scope: JavaScope): (String, JavaScope) = {
      val (text, after) = node(body, scope)
      s"$header${indentBody(text)}\n}" -> after
    }

    /** The lines of a block body after its opening brace, each indented; a line continuing a multi-line literal keeps
      * its text, an empty body has no line.
      */
    private def indentBody(text: String): String = {
      val lines = text.split("\n").toIndexedSeq
      val continued = CodeStringBuilderMutable.continuesLiteral(lines)
      if text.isEmpty then ""
      else lines.indices.map(index => "\n" + (if continued(index) || lines(index).isEmpty then lines(index)
      else " " * LayoutStyle.java.indent + lines(index))).mkString
    }

    private def ifElse(condition: BeSequence, thenBody: BeSequence, elseBody: BeSequence, scope: JavaScope): (String, JavaScope) = {
      val (thenText, afterThen) = node(thenBody, scope)
      val header = s"if (${conditionText(condition, scope)}) {${indentBody(thenText)}"

      // An else branch holding only another if is written as an else-if chain.
      def branches(otherwise: BeSequence, current: JavaScope): (String, JavaScope) = otherwise.body match {
        case Seq(BeIfElse(nextCondition, nextThen, nextElse)) =>
          val (text, after) = node(nextThen, current)
          val (rest, end) = branches(nextElse, after)
          s"\n} else if (${conditionText(nextCondition, current)}) {${indentBody(text)}$rest" -> end
        case Seq() => "\n}" -> current
        case _ =>
          val (text, after) = node(otherwise, current)
          s"\n} else {${indentBody(text)}\n}" -> after
      }

      val (rest, after) = branches(elseBody, afterThen)
      (header + rest) -> after
    }

    /** Java conditions must be booleans: numbers compare with zero and text with the empty string. */
    private def conditionText(condition: BeSequence, scope: JavaScope): String = condition.body match {
      case Seq(single) => truthValue(single, value(single, scope))
      case _ => node(condition, scope)._1.replaceAll("\n", "").stripSuffix(";")
    }

    /** The bound one `step` past the last value `end`, written, where Java writes it ([[JavaCountingLoops.writtenExclusive]]):
      * after a whole number, or after a whole-number expression with a whole number added (`n - 1` past by 1 is `n`).
      */
    private def boundPast(end: BeExpression, step: Int, scope: JavaScope): String = JavaCountingLoops.endShape(end) match {
      case JavaCountingLoops.EndShape.Whole(value) => (value + step).toString
      case JavaCountingLoops.EndShape.Offset(base, amount) =>
        val written = value(base, scope).replaceAll("\n", "").trim
        val past = amount + step
        if past == 0 then written else if past > 0 then s"$written + $past" else s"$written - ${-past}"
      case JavaCountingLoops.EndShape.Other => value(end, scope)
    }

    /** The counter keeps its type (`for (double d = 0; …)`; an untyped one counts as `double`). Java scopes a loop's own
      * counter to the loop, so a variable declared before it, which keeps its last value afterwards as in Python, is
      * counted with a fresh counter copied into it at the start of each pass; the reader reads that form back. Reported
      * as [[JavaWritingPatterns.LoopVariablesKept]].
      */
    private def countingLoop(loop: BeFor, scope: JavaScope): (String, JavaScope) = {
      val name = javaName(loop.variable)
      val start = value(loop.start, scope).replaceAll("\n", "").trim
      val end = value(loop.end, scope).replaceAll("\n", "").trim
      val down = JavaCountingLoops.down(loop)
      val step = if down then -1 else 1

      def range(counterType: String, counter: String, body: BeSequence, inner: JavaScope): (String, JavaScope) = {
        val bound = if JavaCountingLoops.writtenExclusive(loop) then (if down then s"> ${boundPast(loop.end, step, scope)}" else s"< ${boundPast(loop.end, step, scope)}")
        else if down then s">= $end" else s"<= $end"
        block(s"for ($counterType $counter = $start; $counter $bound; $counter = $counter ${if down then "-" else "+"} 1) {", body, inner)
      }

      if !scope.declared(name) then {
        val counterType = loop.variable.variableType match {
          case BeDataType.Int => "int"
          case _ => "double"
        }
        range(counterType, name, loop.body, scope)
      } else {
        val counter = freshCounter(name, scope)
        val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(loop.variable.copy(name = BeEntityName.fromCodeString(counter),
          initValue = None)), None))
        range("int", counter, loop.body.copy(body = copy +: loop.body.body), scope.reporting(JavaWritingPatterns.LoopVariablesKept.counted(name, counter)))
      }
    }

    /** The fresh counter of a loop over the variable `name` declared before it: `name2`, `name3`, … the first unused. */
    private def freshCounter(name: String, scope: JavaScope): String =
      Iterator.from(2).map(index => s"$name$index").filterNot(candidate => usedNames(candidate) || scope.declared(candidate)).next()

    /** `for (T x : c)` over a list or set, `for (K k : d.keySet())` over a dictionary's keys. As for counting loops, a
      * variable declared before the loop is set from a fresh one at the start of each pass.
      */
    private def forEach(loop: BeForEach, scope: JavaScope): (String, JavaScope) = {
      val name = javaName(loop.variable)
      val collectionType = loop.collection.staticInformationExpression.staticType
      val collection = collectionType match {
        case _: BeDataType.DictType => s"${operand(loop.collection, scope)}.keySet()"
        case _ => value(loop.collection, scope)
      }
      if !scope.declared(name) then block(s"for (${javaType(loop.variable)} $name : $collection) {", loop.body, scope)
      else {
        val item = freshCounter(name, scope)
        val itemType = BeForEach.itemType(collectionType).getOrElse(loop.variable.variableType)
        val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(BeDefineVariable(BeEntityName.fromCodeString(item), itemType)), None))
        block(s"for (${typeName(itemType)} $item : $collection) {", loop.body.copy(body = copy +: loop.body.body),
          scope.reporting(JavaWritingPatterns.LoopVariablesKept.counted(name, item)))
      }
    }

    // Definitions

    private def variableLine(variable: BeDefineVariable, scope: JavaScope): String =
      variable.initValue.fold(typed(variable))(initial => s"${typed(variable)} = ${assignedNumber(initial, variable.variableType, scope)}")

    /** The function's text, with `scope` and what writing it reported. */
    private def function(function: BeDefineFunction, scope: JavaScope): (String, JavaScope) = {
      val info = function.functionTypeInfo
      if info.isNamed.isEmpty && info.funcType != BeDefineFunction.Constructor then
        throw UnsupportedOperationException("Anonymous function declarations have no Java form.")
      val inner = scope.copy(returnType = function.outputs.headOption.map(_.variableType), declared = scope.declared ++ function.inputs.map(javaName),
        localNames = (function.inputs ++ function.body.subtree.collect { case variable: BeDefineVariable => variable } ++
          ModuleLayout.assigned(function.body)).map(javaName).toSet)
      val parameters = function.inputs.map(input => variableLine(input, inner).replace("\n", "")).mkString("(", ", ", ")")
      val outputType = typeName(function.outputs.map(_.variableType).getOrElse(BeDataType.Unit))
      // A class's members spell their visibility; the program's own functions are its module's.
      val access = if info.isMethodInClass.nonEmpty then modifier(function.visibility) else ""

      def plain = s"$access$outputType ${entityName(info.displayName)}$parameters {"

      val header = info.funcType match {
        case BeDefineFunction.Constructor =>
          val owner = info.isMethodInClass.getOrElse(throw IllegalArgumentException("Constructor requires an owning class."))
          s"$access${className(owner.name)}$parameters {"
        case BeDefineFunction.StaticMethod if function.inputs.isEmpty && EntryFunction.isMainName(info.displayName) &&
          scope.entryClass.exists(owner => info.isMethodInClass.exists(_.name == owner.name)) =>
          "public static void main(String[] unusableArgs) {"
        case BeDefineFunction.StaticMethod => access + "static " + plain.stripPrefix(access)
        // The program's own functions are shared by all its languages without a visibility: `Main`'s public methods
        // (loose code, as JShell's, spells none).
        case BeDefineFunction.Function if scope.insideMain => (if loose then "" else "public ") + "static " + plain
        case _ => plain
      }
      // Main's own arguments are none of the program's; every other untyped parameter and result is written as Object.
      val untyped = if header.startsWith("public static void main(") then Nil else
        function.inputs.filter(_.variableType == BeDataType.AnyType).map(javaName) ++
          function.outputs.filter(_.variableType == BeDataType.AnyType).map(_ => s"${entityName(info.displayName)}()")
      val reported = untyped.foldLeft(inner)((current, name) => current.reporting(JavaWritingPatterns.UntypedAsObject.written(name)))
      val (text, after) = block(header, function.body, reported)
      text -> scope.reportedIn(after)
    }

    /** The class's text, with `scope` and what writing its methods reported. */
    private def defineClass(owner: BeDefineClass, scope: JavaScope): (String, JavaScope) = {
      val inner = scope.copy(declared = owner.attributes.map(javaName).toSet, ownClass = Some(owner.name))
      val fields = owner.staticAttributes.map(attribute => modifier(attribute.visibility) + "static " + variableLine(attribute, inner) + ";") ++
        owner.attributes.map(attribute => modifier(attribute.visibility) + variableLine(attribute, inner) + ";")
      val (methods, after) = owner.methods.foldLeft((Vector.empty[String], inner)) { case ((done, current), method) =>
        val (text, next) = function(method, current)
        (done :+ text, next)
      }
      val groups = Seq(fields.mkString("\n")).filter(_.nonEmpty) ++ methods
      s"${modifier(owner.visibility)}class ${className(owner.name)} {${if groups.isEmpty then "" else "\n" + indent(groups.mkString("\n\n"))}\n}" ->
        scope.reportedIn(after)
    }

    /** Java's access modifier, with its space; package-private has none. */
    private def modifier(visibility: BeVisibility): String = visibility match {
      case BeVisibility.Public => "public "
      case BeVisibility.Protected => "protected "
      case BeVisibility.Private => "private "
      case BeVisibility.Package => ""
    }

    /** Set algebra, which Java has no expression for, as a copy of the receiver and the in-place operation on it
      * (`c = new LinkedHashSet<>(a);` and `c.addAll(b)`), which the reader joins again.
      */
    private def assignment(target: BeDefineVariable, assigned: BeExpression, scope: JavaScope): (String, JavaScope) = assigned match {
      case call: BeFunctionCall if SetFunctionality.isAlgebra(call) && SetFunctionality.placed(target, call) =>
        val copy = SetFunctionality.from(call.target.receiver.get)
        val (copied, after) = assignment(target, copy, scope)
        val change = SetFunctionality.call(SetFunctionality.algebra(call.funcDef.intrinsic.get), BeUseValue(BeUseValueReference(target), Some(target)),
          call.arguments)
        s"$copied;\n${value(change, after)}" -> after
      case _ => plainAssignment(target, assigned, scope)
    }

    private def plainAssignment(target: BeDefineVariable, assigned: BeExpression, scope: JavaScope): (String, JavaScope) = {
      val name = javaName(target)
      val targetType = javaType(target)
      val written = if targetType == "int" && !isJavaInt(assigned) && isJavaInt(assigned, wholeRemainder = true) then s"(int) ${operand(assigned, scope)}"
      else assignedNumber(assigned, target.variableType, scope)
      (if scope.declared(name) then s"$name = $written" else s"$targetType $name = $written") -> scope.declaring(name)
    }
  }
}
