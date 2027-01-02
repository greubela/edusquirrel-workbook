package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.ClassHierarchy
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.diagnostics.{Diagnostic, UnsupportedReason}
import it.evadid.vm.BeProgram
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeErrorHandler, BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.defining.{BeDefineAttribute, BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeFunctionKind, BeFunctionSignature, BeFunctionWithBody, BeFunctionWithoutBody, BeIntrinsic, BeNamedFunction, BeVisibility}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.cfamily.CountingLoops
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.writing.{PartRole, WritingPattern, WrittenPart}
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout}
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{LayoutStyle}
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
    * Names are spelled by `names`. Also the changes written as Java writes them ([[JavaWritingPatterns]]), in writing order.
    */
  def program(program: BeExpression, names: JavaNames, humanLanguage: HumanLanguage, kind: SourceKind = SourceKind.JavaCompilationUnit,
      unusedCodeApart: Boolean = false): (Option[String], Vector[WrittenPart], Vector[Diagnostic]) = {
    val whole = program match {
      case start: BeStartProgram => start
      case sequence: BeSequence => BeStartProgram(Some(sequence))
      case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
    }
    val writer = new Writer(whole, names, humanLanguage, kind == SourceKind.JavaStatements)
    val (parts, reported) = writer.classes(whole, unusedCodeApart)
    (writer.imports(whole), parts, reported)
  }

  /** One statement or value as Java, e.g. for labels and messages. A whole program is its classes' texts. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage): String = expression match {
    case whole: BeStartProgram =>
      val (imports, parts, _) = program(whole, JavaNames(humanLanguage), humanLanguage)
      JavaWriter.module(imports, parts)
    case other =>
      val writer = new Writer(other, JavaNames(humanLanguage), humanLanguage, loose = false)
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
  private final class Writer(root: BeExpression, names: JavaNames, humanLanguage: HumanLanguage, loose: Boolean) {
    import names.*

    private val nodes = root.subtree
    private val hierarchy = ClassHierarchy.of(root)
    /** Counters of counting loops, which Java declares as `int`. */
    private val loopCounters: Set[BeDefineVariable] = nodes.collect { case loop: BeFor => loop.variable }.toSet
    private val usedNames: Set[String] = nodes.collect {
      case variable: BeDefineVariable => javaName(variable)
      case attribute: BeDefineAttribute => entityName(attribute.signature.name)
    }.toSet
    private val statements: Seq[BeExpression] = root match {
      case BeStartProgram(Some(body)) => body.body
      case body: BeSequence => body.body
      case definition: BeNamedFunction => List(definition)
      case _ => Nil
    }
    private val moduleFunctions: Set[String] = statements.collect {
      case definition: BeNamedFunction if definition.signature.owner.isEmpty => definition.signature.universalName
    }.toSet

    if statements.exists {
      case definition: BeDefineClass => definition.name.universalInterpretation() == "turtle"
      case _ => false
    } && nodes.exists {
      case call: BeFunctionCall => TurtleOperations.isTurtleMethod(call.signature)
      case _ => false
    } then throw ProgrammingConversionException.unsupported(UnsupportedReason.TurtleClassConflict)

    val initialScope: JavaScope = JavaScope(Set.empty, insideMain = false, None, Set.empty, 0, None)

    private val values = JavaValues(names, humanLanguage, if loose then Set.empty else moduleFunctions, loopCounters, node)

    import values.{assignedNumber, isJavaInt, operand, truthValue, value}

    // Programs

    /** Object classes, then `public class Main` (global code is public) with static fields and methods and the `main` entry point. */
    def classes(whole: BeStartProgram, unusedCodeApart: Boolean): (Vector[WrittenPart], Vector[Diagnostic]) = EntryFunction.entryClass(whole) match {
      case entry@Some(_) => classesOnly(whole, initialScope.copy(entryClass = entry), withEntryCall = false)
      case None => moduleClass(whole, unusedCodeApart)
    }

    /** The `java.util` imports of the lists, sets and dictionaries `whole` uses, sorted; a dictionary's keys and values are
      * written as new lists.
      */
    def imports(whole: BeStartProgram): Option[String] = {
      def uses(operation: BeFunctionSignature => Boolean, dataType: BeDataType => Boolean) = whole.subtree.exists {
        case call: BeFunctionCall => operation(call.signature)
        case variable: BeDefineVariable => dataType(variable.variableType)
        case attribute: BeDefineAttribute => dataType(attribute.signature.attributeType)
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
      case _ if loose => WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString(SourceNames.entryFunction), SourceNames.entryFunction, text)
      case _ => WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("Main"), "Main", text)
    }

    /** A program of classes only; `withEntryCall` keeps its last statement (which then is no start). Comments stay with
      * the class after them; comments after the last class stay with that class.
      */
    private def classesOnly(whole: BeStartProgram, scope: JavaScope, withEntryCall: Boolean): (Vector[WrittenPart], Vector[Diagnostic]) = {
      val body = whole.startSequence.toSeq.flatMap(_.body)
      val items = (if withEntryCall then body else body.dropRight(1)).map(item => node(item, scope) -> item)
      val (grouped, trailing) = items.foldLeft((Vector.empty[WrittenPart], Vector.empty[String])) {
        case ((done, comments), ((text, _), _: BeSingleLineComment)) => (done, comments :+ text)
        case ((done, comments), ((text, _), item)) => (done :+ part(Some(item), (comments :+ text).mkString("\n")), Vector.empty)
      }
      (if trailing.isEmpty || grouped.isEmpty then grouped
      else grouped.init :+ grouped.last.copy(text = (grouped.last.text +: trailing).mkString("\n")), items.flatMap(_._1._2.reported).toVector)
    }

    private def moduleClass(whole: BeStartProgram, unusedCodeApart: Boolean): (Vector[WrittenPart], Vector[Diagnostic]) = {
      // The entry function is Java's `main`: its body runs after startup's other statements, its variables stay locals.
      val (program, entryBody) = EntryFunction.split(whole)
      // Java's `main(String[] unusableArgs)` is the program's start; a function main that is not the entry function is
      // an overload of it. Two functions of one name and the same parameter types (Python redefining one) have no Java form.
      program.startSequence.toSeq.flatMap(_.body).collect { case definition: BeNamedFunction => definition }
        .groupBy(definition => entityName(definition.signature.name) -> definition.signature.inputs.map(_.variableType))
        .collectFirst { case ((name, _), definitions) if definitions.size > 1 => name }
        .foreach(name => throw ProgrammingConversionException.unsupported(UnsupportedReason.DuplicateJavaFunction(name)))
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
        } then throw ProgrammingConversionException.unsupported(UnsupportedReason.MainClassBesideModule)
        val scope = initialScope.copy(insideMain = true, declared = layout.module.collect {
          case BeAssignVariable(target, _) => javaName(target)
          case variable: BeDefineVariable => javaName(variable)
        }.toSet)
        final case class Parts(classes: Vector[WrittenPart] = Vector.empty, members: Vector[(Boolean, String)] = Vector.empty,
            unused: Vector[String] = Vector.empty, comments: Vector[String] = Vector.empty, reported: Vector[Diagnostic] = Vector.empty) {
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
          case (parts, definition: BeNamedFunction) if unusedCodeApart && BeProgram.isUnusedCode(definition) =>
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
        // Libraries (Turtle, WorkbookHelper, …) are dependencies, not classes of the program: the state lists them in its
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
      case dependency: BeDependency => dependency.delivered(Java).map(_.text.trim).mkString("\n\n") -> scope
      case function: BeNamedFunction => this.function(function, scope)
      case owner: BeDefineClass => defineClass(owner, scope)
      case variable: BeDefineVariable => variableLine(variable, scope) -> scope.declaring(javaName(variable))
      case BeAssignVariable(target, value) => assignment(target, value, scope)
      case BeReturn(value) => value.fold("return;")(result =>
        s"return ${if scope.returnType.contains(BeDataType.Int) && result.staticInformationExpression.staticType != BeDataType.Int then s"(int) ${operand(result, scope)}" else scope.returnType.filter(_ == BeDataType.Numeric).fold(values.value(result, scope))(assignedNumber(result, _, scope))};") -> scope
      case BeThrow(error) => s"throw ${value(error, scope)};" -> scope
      case BeTry(body, handlers) => attempt(body, handlers, scope)
      case call: BeFunctionCall if values.joinsPrinted(call) => value(call, scope) -> scope.reporting(JavaWritingPatterns.PrintedValuesJoined.joined(call.arguments.size))
      case other => value(other, scope) -> scope
    }

    /** A statement of a block: `node` with the semicolon Java needs. */
    private def statement(expression: BeExpression, scope: JavaScope): (String, JavaScope) = {
      val (text, after) = node(expression, scope)
      val terminated = expression match {
        case source: BeExpressionUnsupported if !text.trim.endsWith(";") && !text.contains("{") && !text.trim.endsWith("}") => text + ";"
        case _: BeSequence | _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeForEach | _: BeReturn | _: BeThrow | _: BeTry | _: BeDefineClass |
             _: BeDefineFunction | _: BeDependency | _: BeSingleLineComment | _: BeExpressionUnsupported | _: BeExpressionUnparsable | _: BeStartProgram => text
        case _ => text + ";"
      }
      terminated -> after
    }

    private def statements(body: Seq[BeExpression], scope: JavaScope): (Vector[String], JavaScope) =
      body.zipWithIndex.foldLeft((Vector.empty[String], scope)) { case ((lines, current), (item, index)) =>
        // Java ends a variable with the block that makes it: one needed outside the block is declared before the statement.
        // Java asks for its value on every way to a use, which a way without one has in no language.
        val (declarations, declared) = madeInside(item, body.drop(index + 1), current).foldLeft((Vector.empty[String], current)) {
          case ((done, known), variable) if always(item, javaName(variable)) && !needs(item, javaName(variable)) =>
            val (text, next) = statement(variable.copy(initValue = None), known)
            (done :+ text, next)
          case (_, variable) => throw ProgrammingConversionException.unsupported(UnsupportedReason.VariableOfBlock(javaName(variable)))
        }
        val (text, after) = statement(item, declared)
        ((lines ++ declarations) :+ text, after)
      }

    /** The undeclared variables the blocks of `statement` make that are needed outside the block that makes them: by
      * `later` statements, or by `statement` itself, in another block of it or in a loop's next pass.
      */
    private def madeInside(statement: BeExpression, later: Seq[BeExpression], scope: JavaScope): Seq[BeDefineVariable] = statement match {
      case _: BeDefineClass | _: BeDefineFunction => Nil
      case _ => setInside(statement).distinctBy(javaName).filter(variable => !scope.declared(javaName(variable)) &&
        (needs(statement, javaName(variable)) || needs(BeSequence.optionalBody(later.toList), javaName(variable))))
    }

    /** The variables the blocks of `statement` set, a loop's own too. */
    private def setInside(statement: BeExpression): Seq[BeDefineVariable] = statement.subtree.collect {
      case inner: BeSequence => inner.body.flatMap(assigned)
      case loop: BeFor => Seq(loop.variable)
      case loop: BeForEach => Seq(loop.variable)
    }.flatten.toSeq

    /** Whether every way through `expression` gives the variable `name` a value or leaves what stands around it. */
    private def always(expression: BeExpression, name: String): Boolean = expression match {
      case sequence: BeSequence => sequence.body.exists(always(_, name))
      case BeIfElse(_, thenBody, elseBody) => always(thenBody, name) && always(elseBody, name)
      case BeTry(body, handlers) => always(body, name) && handlers.forall(handler => always(handler.body, name))
      case _: BeReturn | _: BeThrow => true
      case BeDefineVariable(_, _, None) => false
      case other => assigned(other).exists(javaName(_) == name)
    }

    private def assigned(statement: BeExpression): Option[BeDefineVariable] = statement match {
      case BeAssignVariable(target, _) => Some(target)
      case defined: BeDefineVariable => Some(defined)
      case _ => None
    }

    /** Whether `expression` uses the variable `name` before giving it a value itself. */
    private def needs(expression: BeExpression, name: String): Boolean = expression match {
      case BeUseValue(BeUseValueReference(variable), _) => javaName(variable) == name
      case sequence: BeSequence => sequence.body.find(statement => needs(statement, name) || gives(statement, name)).exists(needs(_, name))
      case loop: BeFor if javaName(loop.variable) == name => needs(loop.start, name) || needs(loop.end, name)
      case loop: BeForEach if javaName(loop.variable) == name => needs(loop.collection, name)
      case BeTry(body, handlers) => needs(body, name) || handlers.exists(handler => !handler.variable.exists(javaName(_) == name) && needs(handler.body, name))
      case other => other.children.exists(needs(_, name))
    }

    /** Whether a statement after `statement` finds the variable `name` with a value, or made by `statement`; a loop's
      * variable is, as [[sequence]] makes it before the loop.
      */
    private def gives(statement: BeExpression, name: String): Boolean = always(statement, name) || (statement match {
      case loop: BeFor => javaName(loop.variable) == name
      case loop: BeForEach => javaName(loop.variable) == name
      case other => assigned(other).exists(javaName(_) == name)
    })

    /** A sequence, a block: what it declares ends with it. A loop whose variable later statements read, which Python keeps
      * after the loop, gets that variable declared before it with a default (Java requires a value), and the loop copies
      * into it ([[countingLoop]]).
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
      lines.filter(_.nonEmpty).mkString("\n") -> after.copy(declared = scope.declared)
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

    /** Java names every handler's error, one the program does not name `e` (`e2`, … where that is taken). */
    private def attempt(body: BeSequence, handlers: List[BeErrorHandler], scope: JavaScope): (String, JavaScope) =
      handlers.foldLeft(block("try {", body, scope)) { case ((text, current), handler) =>
        val name = handler.variable.fold(if usedNames("e") || current.declared("e") then freshName("e", current) else "e")(javaName)
        val (handled, after) = block(s"catch (${className(handler.caught.name)} $name) {", handler.body, current.declaring(name))
        s"$text $handled" -> after.copy(declared = current.declared)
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

    /** A loop's text with `body` as its block, in which the loop declares `variable`. */
    private def loopBlock(header: String, variable: String, body: BeSequence, scope: JavaScope): (String, JavaScope) = {
      val (text, after) = block(header, body, scope.declaring(variable))
      text -> after.copy(declared = scope.declared)
    }

    /** The counter keeps its type (`for (double d = 0; …)`; an untyped one counts as `double`). Java scopes a loop's own
      * counter to the loop, so a variable declared before it, which keeps its last value afterwards as in Python, is
      * counted with a fresh counter copied into it at the start of each pass; the reader reads that form back. So is one
      * the loop's body sets (an inner loop over it), which does not change how often the loop runs. Reported
      * as [[JavaWritingPatterns.LoopVariablesKept]].
      */
    private def countingLoop(loop: BeFor, scope: JavaScope): (String, JavaScope) = {
      val name = javaName(loop.variable)
      val start = value(loop.start, scope).replaceAll("\n", "").trim
      val down = CountingLoops.down(loop)

      def range(counterType: String, counter: String, body: BeSequence, inner: JavaScope): (String, JavaScope) = {
        val bound = CountingLoops.bound(loop, value(_, scope).replaceAll("\n", "").trim)
        loopBlock(s"for ($counterType $counter = $start; $counter $bound; $counter = $counter ${if down then "-" else "+"} 1) {", counter, body, inner)
      }

      if !scope.declared(name) && !setInside(loop.body).exists(javaName(_) == name) then {
        val counterType = loop.variable.variableType match {
          case BeDataType.Int => "int"
          case _ => "double"
        }
        range(counterType, name, loop.body, scope)
      } else {
        val counter = freshName(name, scope)
        val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(loop.variable.copy(name = BeEntityName.fromCodeString(counter),
          initValue = None)), None))
        range("int", counter, loop.body.copy(body = copy +: loop.body.body), scope.reporting(JavaWritingPatterns.LoopVariablesKept.counted(name, counter)))
      }
    }

    /** A name for a variable the writer adds beside `name` (a loop's own counter): `name2`, `name3`, … the first unused. */
    private def freshName(name: String, scope: JavaScope): String =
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
      if !scope.declared(name) then loopBlock(s"for (${javaType(loop.variable)} $name : $collection) {", name, loop.body, scope)
      else {
        val item = freshName(name, scope)
        val itemType = BeForEach.itemType(collectionType).getOrElse(loop.variable.variableType)
        val copy = BeAssignVariable(loop.variable, BeUseValue(BeUseValueReference(BeDefineVariable(BeEntityName.fromCodeString(item), itemType)), None))
        loopBlock(s"for (${typeName(itemType)} $item : $collection) {", item, loop.body.copy(body = copy +: loop.body.body),
          scope.reporting(JavaWritingPatterns.LoopVariablesKept.counted(name, item)))
      }
    }

    // Definitions

    private def variableLine(variable: BeDefineVariable, scope: JavaScope): String =
      variable.initValue.fold(typed(variable))(initial => s"${typed(variable)} = ${assignedNumber(initial, variable.variableType, scope)}")

    private def attributeLine(attribute: BeDefineAttribute, static: String, scope: JavaScope): String = {
      val signature = attribute.signature
      val declared = BeDefineVariable(signature.name, signature.attributeType, attribute.initValue)
      s"${modifier(signature.visibility)}$static${variableLine(declared, scope)};"
    }

    /** The function's text, with `scope` and what writing it reported. */
    private def function(function: BeNamedFunction, scope: JavaScope): (String, JavaScope) = {
      val signature = function.signature
      val inner = scope.copy(returnType = signature.output.map(_.variableType), declared = scope.declared ++ signature.inputs.map(javaName),
        localNames = (signature.inputs ++ function.subtree.collect { case variable: BeDefineVariable => variable } ++
          ModuleLayout.assigned(function)).map(javaName).toSet)
      val parameters = signature.inputs.map(input => variableLine(input, inner).replace("\n", "")).mkString("(", ", ", ")")
      val outputType = typeName(signature.output.map(_.variableType).getOrElse(BeDataType.Unit))
      // A class's members spell their visibility; the program's own functions are its module's.
      val access = if signature.owner.nonEmpty then modifier(signature.visibility) else ""

      val declared = s"$outputType ${entityName(signature.name)}$parameters"

      val header = signature.kind match {
        case BeFunctionKind.Constructor(owner) => s"$access${className(owner.name)}$parameters"
        case BeFunctionKind.StaticMethod(owner, name) if signature.inputs.isEmpty && EntryFunction.isMainName(name) &&
          scope.entryClass.exists(_.reference == owner) =>
          "public static void main(String[] unusableArgs)"
        case _: BeFunctionKind.StaticMethod => s"${access}static $declared"
        // The program's own functions are shared by all its languages without a visibility: `Main`'s public methods
        // (loose code, as JShell's, spells none).
        case _: BeFunctionKind.Function if scope.insideMain => (if loose then "" else "public ") + s"static $declared"
        case _ => access + declared
      }
      // Main's own arguments are none of the program's; every other untyped parameter and result is written as Object.
      val untyped = if header.startsWith("public static void main(") then Nil else
        signature.inputs.filter(_.variableType == BeDataType.AnyType).map(javaName) ++
          signature.output.filter(_.variableType == BeDataType.AnyType).map(_ => s"${entityName(signature.name)}()")
      val reported = untyped.foldLeft(inner)((current, name) => current.reporting(JavaWritingPatterns.UntypedAsObject.written(name)))
      function match {
        case BeFunctionWithBody(_, body) =>
          val (text, after) = block(s"$header {", body, reported)
          text -> scope.reportedIn(after)
        case _: BeFunctionWithoutBody => s"${access}abstract $declared;" -> scope.reportedIn(reported)
      }
    }

    /** The class's text, with `scope` and what writing its methods reported. */
    private def defineClass(owner: BeDefineClass, scope: JavaScope): (String, JavaScope) = {
      val inner = scope.copy(declared = owner.attributes.map(attribute => entityName(attribute.signature.name)).toSet, ownClass = Some(owner.reference))
      val fields = owner.staticAttributes.map(attributeLine(_, "static ", inner)) ++ owner.attributes.map(attributeLine(_, "", inner))
      // Java hands on no constructor: a class that is made as its superclass is, with values, has one passing them on.
      val passing = Option.when(owner.constructor.isEmpty && hierarchy.construction(owner).inputs.nonEmpty)(hierarchy.constructor(owner))
      val reported = passing.fold(inner)(_ => inner.reporting(JavaWritingPatterns.InheritedConstructorWritten.written(className(owner.name))))
      val (methods, after) = (passing.toList ++ owner.functions).foldLeft((Vector.empty[String], reported)) { case ((done, current), method) =>
        val (text, next) = function(method, current)
        (done :+ (if hierarchy.overrides(owner, method.signature) then s"@${JavaUnsupported.overrideAnnotation}\n$text" else text), next)
      }
      val superclass = owner.superclass.fold("")(superclass => s" extends ${className(superclass.name)}")
      val groups = Seq(fields.mkString("\n")).filter(_.nonEmpty) ++ methods
      val marked = if hierarchy.openMethods(owner).isEmpty then "" else "abstract "
      s"${modifier(owner.visibility)}${marked}class ${className(owner.name)}$superclass {${if groups.isEmpty then "" else "\n" + indent(groups.mkString("\n\n"))}\n}" ->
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
        val copy = SetFunctionality.from(call.receiver.get)
        val (copied, after) = assignment(target, copy, scope)
        val change = SetFunctionality.call(SetFunctionality.algebra(call.signature.intrinsic.get), BeUseValue(BeUseValueReference(target), Some(target)),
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
