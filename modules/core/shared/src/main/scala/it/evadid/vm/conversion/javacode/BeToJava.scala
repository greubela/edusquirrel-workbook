package it.evadid.vm.conversion.javacode

import it.evadid.vm.BeProgram
import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeVisibility, BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeIntrinsic}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.intrinsics.{IntrinsicSpellings, OperatorIntrinsics}
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.writing.{PartRole, WrittenPart}
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout, SourceNames}
import it.evadid.vm.modules.{BeModules, DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.conversion.layer.SourceText.indent
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference, StringLiteral}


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
    */
  def program(program: BeExpression, humanLanguage: HumanLanguage, kind: SourceKind = SourceKind.JavaCompilationUnit,
      unusedCodeApart: Boolean = false): (Option[String], Vector[WrittenPart]) = {
    val whole = program match {
      case start: BeStartProgram => start
      case sequence: BeSequence => BeStartProgram(Some(sequence))
      case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
    }
    val writer = new Writer(whole, humanLanguage, kind == SourceKind.JavaStatements)
    (writer.imports(whole), writer.classes(whole, unusedCodeApart))
  }

  /** One statement or value as Java, e.g. for labels and messages. A whole program is its classes' texts. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage): String = expression match {
    case whole: BeStartProgram =>
      val (imports, parts) = program(whole, humanLanguage)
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

    val initialScope: JavaScope = JavaScope(Set.empty, insideMain = false, None, Set.empty, 0, None)

    private val values = JavaValues(names, humanLanguage, if loose then Set.empty else moduleFunctions, loopCounters, node)
    import values.{asNumber, assignedNumber, isJavaInt, operand, truthValue, value}

    // Programs

    /** Object classes, then `public class Main` (global code is public) with static fields and methods and the `main` entry point. */
    def classes(whole: BeStartProgram, unusedCodeApart: Boolean): Vector[WrittenPart] = EntryFunction.entryClass(whole) match {
      case entry @ Some(_) => classesOnly(whole, initialScope.copy(entryClass = entry), withEntryCall = false)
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
    private def classesOnly(whole: BeStartProgram, scope: JavaScope, withEntryCall: Boolean): Vector[WrittenPart] = {
      val body = whole.startSequence.toSeq.flatMap(_.body)
      val items = (if withEntryCall then body else body.dropRight(1)).map(item => node(item, scope)._1 -> item)
      val (grouped, trailing) = items.foldLeft((Vector.empty[WrittenPart], Vector.empty[String])) {
        case ((done, comments), (text, _: BeSingleLineComment)) => (done, comments :+ text)
        case ((done, comments), (text, item)) => (done :+ part(Some(item), (comments :+ text).mkString("\n")), Vector.empty)
      }
      if trailing.isEmpty || grouped.isEmpty then grouped
      else grouped.init :+ grouped.last.copy(text = (grouped.last.text +: trailing).mkString("\n"))
    }

    private def moduleClass(whole: BeStartProgram, unusedCodeApart: Boolean): Vector[WrittenPart] = {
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
            unused: Vector[String] = Vector.empty, comments: Vector[String] = Vector.empty) {
          def withComments(text: String): String = (comments :+ text).mkString("\n")
        }
        // Comments stay with the item that follows them.
        val parts = layout.module.foldLeft(Parts()) {
          case (parts, comment: BeSingleLineComment) => parts.copy(comments = parts.comments :+ node(comment, scope)._1)
          case (parts, source @ BeExpressionUnsupported.OfClass(_)) =>
            parts.copy(classes = parts.classes :+ part(Some(source), parts.withComments(source.sourceFor(Java))), comments = Vector.empty)
          case (parts, definition: BeDefineClass) =>
            parts.copy(classes = parts.classes :+ part(Some(definition),
              parts.withComments(node(definition, scope.copy(insideMain = false))._1)), comments = Vector.empty)
          case (parts, definition: BeDefineFunction) if unusedCodeApart && BeProgram.isUnusedCode(definition) =>
            parts.copy(unused = parts.unused :+ parts.withComments(node(definition, scope)._1), comments = Vector.empty)
          case (parts, BeAssignVariable(target, value)) =>
            parts.copy(members = parts.members :+ (true -> parts.withComments(s"static ${javaType(target)} ${javaName(target)} = ${values.value(value, scope)};")),
              comments = Vector.empty)
          case (parts, variable: BeDefineVariable) =>
            parts.copy(members = parts.members :+ (true -> parts.withComments(s"static ${variableLine(variable, scope)};")), comments = Vector.empty)
          case (parts, other) =>
            parts.copy(members = parts.members :+ (false -> parts.withComments(node(other, scope)._1)), comments = Vector.empty)
        }
        val body = node(BeSequence.optionalBody((layout.main ++ entryBody).toList), scope)._1.trim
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
        (parts.classes :+ part(None, global)) ++ unusedCode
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
      case function: BeDefineFunction => this.function(function, scope) -> scope
      case owner: BeDefineClass => defineClass(owner, scope) -> scope
      case variable: BeDefineVariable => variableLine(variable, scope) -> scope.declaring(javaName(variable))
      case BeAssignVariable(target, value) => assignment(target, value, scope)
      case BeReturn(value) => value.fold("return;")(result =>
        s"return ${if scope.returnType.contains(BeDataType.Int) && result.staticInformationExpression.staticType != BeDataType.Int then s"(int) ${operand(result, scope)}" else scope.returnType.filter(_ == BeDataType.Numeric).fold(values.value(result, scope))(assignedNumber(result, _, scope))};") -> scope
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
      * declared before it with a default (Java requires a value), and the loop copies into it. Reported by
      * [[JavaWritingPatterns.LoopVariablesKept]], which follows the names declared here.
      */
    private def sequence(sequence: BeSequence, scope: JavaScope): (String, JavaScope) = {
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
    private def block(header: String, body: BeSequence, scope: JavaScope): (String, JavaScope) = {
      val (text, after) = node(body, scope)
      s"$header\n${indentBody(text)}\n}" -> after
    }

    /** Indents each line of a block body; a line continuing a multi-line literal keeps its text. */
    private def indentBody(text: String): String = {
      val lines = text.split("\n").toIndexedSeq
      val continued = it.evadid.core.util.CodeStringBuilderMutable.continuesLiteral(lines)
      lines.indices.map(index => if continued(index) then lines(index) else "    " + lines(index)).mkString("\n")
    }

    private def ifElse(condition: BeSequence, thenBody: BeSequence, elseBody: BeSequence, scope: JavaScope): (String, JavaScope) = {
      val (thenText, afterThen) = node(thenBody, scope)
      val header = s"if (${conditionText(condition, scope)}) {\n${indentBody(thenText)}"
      // An else branch holding only another if is written as an else-if chain.
      def branches(otherwise: BeSequence, current: JavaScope): (String, JavaScope) = otherwise.body match {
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
    private def conditionText(condition: BeSequence, scope: JavaScope): String = condition.body match {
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

    /** The shape of a loop's last value `end` (written `endText`) and the bound one `step` past it, written: a whole
      * number, or a whole-number expression with a whole number added, moved as the shared tree folds it
      * ([[JavaCountingLoops.EndShape.moved]]; `n - 1` past by 1 is `n`).
      */
    private def boundPast(end: BeExpression, endText: String, step: Int, scope: JavaScope): (JavaCountingLoops.EndShape, String) =
      (endText.toIntOption, end) match {
        case (Some(value), _) => JavaCountingLoops.EndShape.Whole(value) -> (value + step).toString
        case (_, call: BeFunctionCall) if call.isOperator && call.arguments.size == 2 &&
            call.arguments.head.staticInformationExpression.staticType == BeDataType.Int =>
          val added = (call.funcDef.functionTypeInfo.displayName.universalInterpretation(), call.arguments(1)) match {
            case ("+", BeUseValue(BeDataValueLiteral(raw), _)) => raw.toIntOption
            case ("-", BeUseValue(BeDataValueLiteral(raw), _)) => raw.toIntOption.map(-_)
            case _ => None
          }
          added.fold(JavaCountingLoops.EndShape.Other -> "") { amount =>
            val base = value(call.arguments.head, scope).replaceAll("\n", "").trim
            val past = amount + step
            JavaCountingLoops.EndShape.Offset(amount) -> (if past == 0 then base else if past > 0 then s"$base + $past" else s"$base - ${-past}")
          }
        case _ => JavaCountingLoops.EndShape.Other -> ""
      }

    /** The counter keeps its type (`for (double d = 0; …)`; an untyped one counts as `double`). Java scopes a loop's own
      * counter to the loop, so a variable declared before it, which keeps its last value afterwards as in Python, is
      * counted with a fresh counter copied into it at the start of each pass; the reader reads that form back. Reported by
      * [[JavaWritingPatterns.LoopVariablesKept]], which follows the names declared here (`JavaScope.declared`).
      */
    private def countingLoop(loop: BeFor, scope: JavaScope): (String, JavaScope) = {
      val name = javaName(loop.variable)
      val start = value(loop.start, scope).replaceAll("\n", "").trim
      val end = value(loop.end, scope).replaceAll("\n", "").trim
      val down = countsDown(start, end, loop.direction)
      val step = if down then -1 else 1
      def range(counterType: String, counter: String, body: BeSequence): (String, JavaScope) = {
        val (shape, past) = boundPast(loop.end, end, step, scope)
        val bound = if JavaCountingLoops.exclusive(shape, !down, start == "0", counterType == "int") then (if down then s"> $past" else s"< $past")
          else if down then s">= $end" else s"<= $end"
        block(s"for ($counterType $counter = $start; $counter $bound; $counter = $counter ${if down then "-" else "+"} 1) {", body, scope)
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
      * variable declared before the loop is set from a fresh one at the start of each pass (reported by
      * [[JavaWritingPatterns.LoopVariablesKept]]).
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
        val item = Iterator.from(2).map(index => s"$name$index").filterNot(candidate => usedNames(candidate) || scope.declared(candidate)).next()
        val itemType = BeForEach.itemType(collectionType).getOrElse(loop.variable.variableType)
        val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(BeDefineVariable(BeEntityName.fromCodeString(item), itemType)), None))
        block(s"for (${typeName(itemType)} $item : $collection) {", loop.body.copy(body = copy +: loop.body.body), scope)
      }
    }

    // Definitions

    private def variableLine(variable: BeDefineVariable, scope: JavaScope): String =
      variable.initValue.fold(s"${javaType(variable)} ${javaName(variable)}")(initial => s"${javaType(variable)} ${javaName(variable)} = ${assignedNumber(initial, variable.variableType, scope)}")

    private def function(function: BeDefineFunction, scope: JavaScope): String = {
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
        case BeDefineFunction.Function if scope.insideMain => "static " + plain
        case _ => plain
      }
      block(header, function.body, inner)._1
    }

    private def defineClass(owner: BeDefineClass, scope: JavaScope): String = {
      val inner = scope.copy(declared = owner.attributes.map(javaName).toSet, ownClass = Some(owner.name))
      val fields = owner.staticAttributes.map(attribute => modifier(attribute.visibility) + "static " + variableLine(attribute, inner) + ";") ++
        owner.attributes.map(attribute => modifier(attribute.visibility) + variableLine(attribute, inner) + ";")
      val methods = owner.methods.map(function(_, inner))
      val groups = Seq(fields.mkString("\n")).filter(_.nonEmpty) ++ methods
      s"${modifier(owner.visibility)}class ${className(owner.name)} {\n${indent(groups.mkString("\n\n"))}\n}"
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
