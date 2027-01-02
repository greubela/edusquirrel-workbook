package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.BeProgram
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.core.util.text.CodeStringBuilderMutable
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeErrorHandler, BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.defining.{BeAttributeSignature, BeDefineAttribute, BeDefineClass, BeDefineVariable, BeDependency, BeFunctionKind, BeFunctionSignature, BeFunctionWithBody, BeFunctionWithoutBody, BeIntrinsic, BeNamedFunction}
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeClassReference, BeFunctionCall, BeMemberAccess, BeObjectCreation, BeUseValue}
import it.evadid.vm.conversion.ClassHierarchy
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.LayoutStyle
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout}
import it.evadid.vm.conversion.writing.{PartRole, WrittenPart}
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.types.{BeDataType, BeUseValueReference}


/** The one writer of Python: a `BeExpression` as Python text in the normalized form the reading patterns produce
  * (`x = x + y`, `len(xs) - n`; no `+=` or negative indices). Choices that need types, bound calls or scopes are made
  * here: `str()` in text `+`, `global` declarations, `ClassVar` statics, annotations on first assignment.
  *
  * A program's startup runs as `def main():` called at the end of the module ([[entryPoint]]); its leading imports
  * (libraries, type names) and helpers come first. States hold each top-level class apart from the rest
  * of the module ([[program]]); execution runs the module as one text ([[script]]).
  */
object BeToPython {
  /** `program` as Python's state holds it: its classes as parts, the rest of the module and, by each class's spelled
    * name, where in that rest the class is written (offsets: the module keeps [[ModuleLayout]]'s order); names spelled in
    * `humanLanguage`; startup runs in `def main()` ([[PythonWriter]]). With `unusedCodeApart`, the `unused_code`
    * functions are left out of the module and returned as a text of their own; the module's imports are the whole
    * program's.
    */
  def program(program: BeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean = false, recorded: Option[String] = None)
  : (Vector[WrittenPart], String, Map[BeEntityName, Int], Option[String]) = {
    val module = asProgram(program) match {
      case start: BeStartProgram => entryPoint(start)
    }
    val writer = Writer(module, humanLanguage, withoutUnparsable = false, recorded)
    val scope = writer.initialScope
    // Each class written apart, the other statements in order: the classes each statement follows.
    val (statements, unusedCode) = module.startSequence.toSeq.flatMap(_.body).partition {
      case definition: BeNamedFunction => !unusedCodeApart || !BeProgram.isUnusedCode(definition)
      case _ => true
    }
    val (classes, lines, placed, _) = statements.foldLeft(
      (Vector.empty[WrittenPart], Vector.empty[String], Vector.empty[Int], scope)) {
      case ((classes, lines, before, current), source@BeExpressionUnsupported.OfClass(name)) =>
        (classes :+ WrittenPart(PartRole.ClassDefinition(name), name, writer.names.className(name), source.sourceFor(Python)), lines,
          before :+ lines.size, current.defining(name))
      case ((classes, lines, before, current), owner: BeDefineClass) =>
        val spelled = writer.names.className(owner.name)
        (classes :+ WrittenPart(PartRole.ClassDefinition(owner.name), BeEntityName.fromCodeString(spelled), spelled, writer.node(owner, current)._1),
          lines, before :+ lines.size, current.defining(owner.name))
      case ((classes, lines, before, current), statement) =>
        val (text, after) = writer.node(statement, current)
        (classes, lines :+ text, before, after)
    }
    // A class defined again replaces the earlier definition, as in Python.
    val (written, before) = classes.zip(placed).zipWithIndex
      .collect { case ((part, at), index) if !classes.drop(index + 1).exists(_.spelled == part.spelled) => part -> at }.unzip
    val kept = lines.zipWithIndex.filter(_._1.nonEmpty)
    val body = kept.map(_._1).mkString("\n")
    val unused = Option.when(unusedCode.nonEmpty)(unusedCode.map(writer.node(_, scope)._1).mkString("\n"))
    val script = writer.withPreamble(body, ((written.map(_.text) :+ body) ++ unused).mkString("\n"))
    val preamble = script.length - body.length
    // A class is written before the first nonempty line of the statements after it.
    val offsets = kept.map(_._2).zip(kept.map(_._1.length + 1).scanLeft(0)(_ + _))
    val at = written.zip(before).map((part, index) => part.spelled -> (preamble + offsets.find(_._1 >= index).fold(body.length)(_._2))).toMap
    (written, script, at, unused)
  }

  /** `expression` as one Python module, as execution runs it: startup as it is, without `def main()`; each object has
    * its own attribute values ([[PythonWritingPatterns.AttributeValuesInConstructor]]).
    */
  def script(expression: BeExpression, humanLanguage: HumanLanguage, recorded: Option[String] = None): String = {
    val module = PythonWritingPatterns.AttributeValuesInConstructor.rewrite(expression, humanLanguage).expression
    val writer = Writer(module, humanLanguage, withoutUnparsable = false, recorded)
    val body = writer.node(module, writer.initialScope)._1
    writer.withPreamble(body, body)
  }

  /** One statement or value as Python, e.g. for labels and messages; `withoutUnparsable` leaves unreadable source out. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage, withoutUnparsable: Boolean = false): String = {
    val writer = Writer(expression, humanLanguage, withoutUnparsable)
    writer.node(expression, writer.initialScope)._1
  }

  private def asProgram(expression: BeExpression): BeExpression = expression match {
    case start: BeStartProgram => start
    case sequence: BeSequence => BeStartProgram(Some(sequence))
    case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
  }

  private val mainName = BeEntityName.fromCodeString(SourceNames.entryFunction)

  /** Python's entry point: the program as `def main():`, called at the end of the module, laid out as Java's `Main` is
    * ([[ModuleLayout]]): the entry function's body runs after startup's other statements, whose module variables `main`
    * declares `global`. A program with an entry function ([[EntryFunction]]) keeps it. A program that defines a function
    * or class named `main` that is no entry function (names are compared by their parts, so a class `Main` counts) keeps
    * its startup at module level, so the entry point cannot replace or shadow it. Classes started by one class's static
    * `main` ([[EntryFunction.entryClass]]) stay as they are: `Main.main()`. Definitions without any statement to run
    * get no entry point; an empty program is `def main(): pass` and `main()`.
    */
  def entryPoint(program: BeStartProgram): BeStartProgram = startup(program).fold(program) { (layout, started) =>
    val entry = BeFunctionSignature.function(mainName, Nil, None).defined(BeSequence.optionalBody(started.toList))
    // Definitions alone (a module of classes) run nothing: no empty `def main(): pass` is added to them.
    if started.isEmpty && layout.module.nonEmpty then BeStartProgram(Some(BeSequence.optionalBody(layout.module.toList)))
    else BeStartProgram(Some(BeSequence.optionalBody((layout.module :+ entry :+ BeFunctionCall(entry.signature, Nil)).toList)))
  }

  /** How [[entryPoint]] lays out `program`: the module's layout and the statements `def main()` runs (startup's other
    * statements, then the entry function's body), unless the program keeps its startup as it is.
    */

  /** The statements of `expression`'s startup itself (not of an entry function it has already) [[entryPoint]] moves into
    * `def main()`, and the module variables they assign that it declares above it.
    */
  private[pythoncode] def movedIntoMain(expression: BeExpression): (Seq[BeExpression], Seq[BeDefineVariable]) = asProgram(expression) match {
    case program: BeStartProgram => startup(program).fold((Seq.empty[BeExpression], Seq.empty[BeDefineVariable])) { (layout, _) =>
      val own = EntryFunction.split(program)._1.startSequence.toSeq.flatMap(_.body)
      (own.filter(statement => !statement.isInstanceOf[BeSingleLineComment] && !layout.module.exists(_ eq statement)),
        layout.module.collect { case variable@BeDefineVariable(_, _, None) if !own.exists(_ eq variable) => variable })
    }
    case _ => (Nil, Nil)
  }

  private def startup(program: BeStartProgram): Option[(ModuleLayout.Layout, Seq[BeExpression])] = {
    val (rest, entryBody) = EntryFunction.split(program)
    val namesMain = rest.startSequence.exists(_.body.exists {
      case definition: BeNamedFunction => definition.signature.universalName == mainName.universalInterpretation()
      case definition: BeDefineClass => definition.name.universalInterpretation() == mainName.universalInterpretation()
      case _ => false
    })
    Option.when(EntryFunction.entryClass(program).isEmpty && !namesMain) {
      val layout = ModuleLayout.of(rest)
      layout -> (layout.main ++ entryBody)
    }
  }

  /** The module's layout, statements and definitions; values are [[PythonValues]]'. */
  private final case class Writer(root: BeExpression, humanLanguage: HumanLanguage, withoutUnparsable: Boolean,
      recorded: Option[String] = None) {
    val names: PythonNames = PythonNames(humanLanguage,
      root.subtree.collect { case BeExpressionUnsupported.OfClass(name) => name.universalInterpretation() }.toSet,
      root.subtree.collect { case function: BeNamedFunction if !function.signature.isConstructor => function.signature.universalName }.toSet,
      recorded)

    import names.*

    val initialScope: PythonScope = PythonScope(Set.empty, Set.empty, later = root.subtree.collect {
      case owner: BeDefineClass => owner.name.universalInterpretation()
      case BeExpressionUnsupported.OfClass(name) => name.universalInterpretation()
    }.toSet)
    private val hierarchy = ClassHierarchy.of(root)
    private val values = PythonValues(names, humanLanguage, withoutUnparsable, node)

    import values.{typedValue, value}

    /** Variables declared or assigned by module-level statements of the program being written. */
    private val moduleVariables: Set[String] = root match {
      case BeStartProgram(Some(body)) => body.body.flatMap {
        case variable: BeDefineVariable => Some(variable)
        case BeAssignVariable(target, _) => Some(target)
        case _ => None
      }.map(variable => entityName(variable.name)).toSet
      case _ => Set.empty
    }

    // The module

    /** `body` with its leading imports (libraries and the type names the annotations of `program`, the whole written
      * module, use) and helpers.
      */
    def withPreamble(body: String, program: String): String = {
      def variableAnnotation(line: String) = {
        val name = line.trim.takeWhile(SourceNames.namePart)
        SourceNames.isName(name) && line.trim.drop(name.length).trim.startsWith(":")
      }

      val annotations = program.linesIterator
        .filter(line => line.trim.startsWith("def ") || variableAnnotation(line))
        .map(_.takeWhile(_ != '='))
        .mkString("\n")
      // Single-line dependency definitions are imports and lead the module; helpers follow them.
      val (dependencyImports, helpers) = KnownDependencies.definitionsFor(root, Python).partition(!_.contains('\n'))
      val abstractNames = Option.when(root.subtree.exists { case owner: BeDefineClass => startsAbstract(owner); case _ => false })(PythonUnsupported.abstractBase) ++
        Option.when(root.subtree.exists { case BeFunctionWithoutBody(signature) => signature.intrinsic.isEmpty; case _ => false })(PythonUnsupported.abstractDecorator)
      val imports = dependencyImports ++ Option.when(abstractNames.nonEmpty)(s"from ${PythonUnsupported.abstractModule} import ${abstractNames.mkString(", ")}") ++ List(
        "Any" -> "from typing import Any",
        "ClassVar" -> "from typing import ClassVar",
        "date" -> "from datetime import date"
      ).collect { case (typeName, importLine) if s"(?:[:|]|->)\\s*$typeName\\b".r.findFirstIn(annotations).nonEmpty => importLine }
      Seq(imports.mkString("\n"), helpers.mkString("\n\n")).filter(_.nonEmpty).map(_ + "\n\n").mkString + body
    }

    // Statements

    /** `expression` as it stands, with the scope after it. */
    def node(expression: BeExpression, scope: PythonScope): (String, PythonScope) = expression match {
      case BeStartProgram(sequence) => sequence.fold("" -> scope)(node(_, scope))
      case BeSequence(body, _) =>
        val (lines, after) = statements(body, scope)
        lines.filter(_.nonEmpty).mkString("\n") -> after
      case BeIfElse(condition, thenBody, elseBody) => ifElse(condition, thenBody, elseBody, scope)
      case BeWhile(condition, body) => block(s"while ${conditionText(condition, scope)}:", body, scope)
      case BeRepeatNr(amount, body) => block(s"for _ in range(${value(amount, scope)}):", body, scope)
      case loop: BeFor => countingLoop(loop, scope)
      // A dictionary iterates its keys, a text its characters: `for k in d:`, `for c in text:`.
      case BeForEach(variable, collection, body) =>
        val name = entityName(variable.name)
        val iterated = collection match {
          case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.TextCharacters) => call.arguments.head
          case _ => collection
        }
        block(s"for $name in ${value(iterated, scope).replaceAll("\n", "").trim}:", body, scope.declaring(name))
      case dependency: BeDependency => dependency.definition(Python).getOrElse("") -> scope
      case function: BeNamedFunction => this.function(function, scope) -> scope
      case owner: BeDefineClass => defineClass(owner, scope) -> scope.defining(owner.name)
      case source@BeExpressionUnsupported.OfClass(name) => value(source, scope) -> scope.defining(name)
      case attribute: BeDefineAttribute =>
        // A static attribute is annotated ClassVar[T], so it reads back as the class's own, not an instance default.
        val BeAttributeSignature(_, name, attributeType, visibility) = attribute.signature
        val typeText = hint(attributeType, scope)
        declaration(memberName(name, visibility), if scope.classVariables(attribute) then s"ClassVar[$typeText]" else typeText, attributeType,
          attribute.initValue, scope)
      case variable: BeDefineVariable =>
        declaration(entityName(variable.name), hint(variable.variableType, scope), variable.variableType, variable.initValue, scope)
      case BeAssignVariable(target, assigned) =>
        val name = entityName(target.name)
        val written = typedValue(assigned, target.variableType, scope)
        (if written.trim.startsWith("lambda ") || scope.declared(name) then s"$name = $written"
        else s"$name: ${hint(target.variableType, scope)} = $written") -> scope.declaring(name)
      case BeReturn(result) => result.fold("return")(returned =>
        s"return ${scope.returnType.fold(value(returned, scope))(typedValue(returned, _, scope))}") -> scope
      case BeThrow(error) => s"raise ${value(error, scope)}" -> scope
      case BeTry(body, handlers) => attempt(body, handlers, scope)
      case other => value(other, scope) -> scope
    }

    private def declaration(name: String, annotation: String, dataType: BeDataType, initValue: Option[BeExpression], scope: PythonScope)
    : (String, PythonScope) =
      (s"$name: $annotation" + initValue.fold("")(initial => s" = ${typedValue(initial, dataType, scope)}")) -> scope.declaring(name)

    def statements(body: Seq[BeExpression], scope: PythonScope): (Vector[String], PythonScope) =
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
      lines.indices.map(index => if continued(index) || lines(index).isEmpty then lines(index) else " " * LayoutStyle.python.indent + lines(index)).mkString("\n")
    }

    private def block(header: String, body: BeExpression, scope: PythonScope): (String, PythonScope) = {
      val (text, after) = node(body, scope)
      s"$header\n${indented(blockBody(text))}" -> after
    }

    /** A handler's variable ends with it, so what it was declared as before stands again after it. */
    private def attempt(body: BeSequence, handlers: List[BeErrorHandler], scope: PythonScope): (String, PythonScope) =
      handlers.foldLeft(block("try:", body, scope)) { case ((text, current), handler) =>
        val name = handler.variable.map(variable => entityName(variable.name))
        val (handled, after) = block(s"except ${className(handler.caught.name)}${name.fold("")(" as " + _)}:", handler.body, name.fold(current)(current.declaring))
        s"$text\n$handled" -> name.filterNot(current.declared).fold(after)(name => after.copy(declared = after.declared - name))
      }

    private def ifElse(condition: BeSequence, thenBody: BeSequence, elseBody: BeSequence, scope: PythonScope): (String, PythonScope) = {
      val (thenText, afterThen) = node(thenBody, scope)

      // An else branch holding only another if is written as an elif chain.
      def branches(otherwise: BeSequence, current: PythonScope): (String, PythonScope) = otherwise.body match {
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

    private def conditionText(condition: BeSequence, scope: PythonScope): String = node(condition, scope)._1.replaceAll("\n", "")

    /** Python cannot annotate a loop counter and its `range` counts with `int`s, so a `float` counter (Java's
      * `for (double d = 0; …)`) is declared just before the loop, which the reader reads as the counter's type.
      */
    private def countingLoop(loop: BeFor, scope: PythonScope): (String, PythonScope) = {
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

    private def function(function: BeNamedFunction, scope: PythonScope): String = {
      val signature = function.signature
      val parameters = signature.inputs.map(input => entityName(input.name)).toSet
      // A function assigns module variables (as in the shared tree); Python needs `global` for that.
      val globals = ModuleLayout.assigned(function).map(variable => entityName(variable.name)).distinct
        .filter(name => moduleVariables(name) && !parameters(name))
      // Parameters are annotated in the signature; names declared `global` cannot be annotated.
      val inner = PythonScope(parameters ++ globals, scope.classVariables, signature.output.map(_.variableType))
      val explicit = signature.inputs.map(typed(_, scope))
      val withSelf = signature.kind match {
        case _: BeFunctionKind.Method | _: BeFunctionKind.Constructor => "self" +: explicit
        case _ => explicit
      }
      val parameterList = withSelf.mkString("(", ", ", ")")
      val outputType = hint(signature.output.map(_.variableType).getOrElse(BeDataType.Unit), scope)
      val defined = memberName(signature.name, signature.visibility)
      val plain = if outputType == typeName(BeDataType.Unit) then s"def $defined$parameterList:"
      else s"def $defined$parameterList -> $outputType:"
      val header = signature.kind match {
        case _: BeFunctionKind.Constructor => s"def __init__$parameterList:"
        case _: BeFunctionKind.StaticMethod => "@staticmethod\n" + plain
        case _ => plain
      }
      function match {
        case BeFunctionWithBody(_, statements) =>
          val (body, _) = node(statements, inner)
          val withGlobals = if globals.isEmpty then body else s"global ${globals.mkString(", ")}" + (if body.trim.isEmpty then "" else "\n" + body)
          s"$header\n${indented(blockBody(withGlobals))}"
        case _: BeFunctionWithoutBody => s"@${PythonUnsupported.abstractDecorator}\n$header\n${indented(blockBody(""))}"
      }
    }

    /** Whether `owner` is abstract and derives from no abstract class: Python marks it as one (`ABC`), and the classes
      * deriving from it may leave methods open without a mark of their own.
      */
    private def startsAbstract(owner: BeDefineClass): Boolean =
      hierarchy.openMethods(owner).nonEmpty && !hierarchy.lineage(owner).tail.exists(hierarchy.openMethods(_).nonEmpty)

    /** A class: its static attributes (`ClassVar`), its instance attributes, then its methods. The class body runs before
      * the class exists, so its static attributes read earlier ones by their plain names. A value that calls a method of
      * the class may need the class itself (the method reads `Main.seed`): from the first such attribute on, attributes
      * are declared in the class and assigned right after it, in Java's order.
      */
    private def defineClass(owner: BeDefineClass, scope: PythonScope): String = {
      val (inBody, after) = owner.staticAttributes.span(attribute => !attribute.initValue.exists(_.subtree.exists {
        case call: BeFunctionCall => call.signature.owner.contains(owner.reference)
        case creation: BeObjectCreation => creation.owner == owner.reference
        case _ => false
      }))
      val plain = inBody.map(attribute => attribute.copy(initValue = attribute.initValue.map(initial =>
        BeExpression.rewritten(initial) {
          case BeMemberAccess(BeClassReference(read), attribute) if read == owner.reference =>
            val plain = BeDefineVariable(BeEntityName.fromLiteral(memberName(attribute.name, attribute.visibility)), attribute.attributeType)
            BeUseValue(BeUseValueReference(plain), Some(plain))
        }))) ++ after.map(_.copy(initValue = None))
      val inner = PythonScope(Set.empty, plain.toSet, later = scope.later)
      val (attributes, _) = statements(plain ++ owner.attributes, inner)
      val methods = owner.functions.map(function(_, inner))
      val body = if attributes.isEmpty && methods.isEmpty then "pass"
      else (attributes ++ Option.when(attributes.nonEmpty && methods.nonEmpty)("") ++ methods).mkString("\n")
      val bases = owner.superclass.map(superclass => className(superclass.name)) ++ Option.when(startsAbstract(owner))(PythonUnsupported.abstractBase)
      val definition = s"class ${className(owner.name)}${if bases.isEmpty then "" else bases.mkString("(", ", ", ")")}:\n${indented(body)}"
      val assignments = after.flatMap(attribute => attribute.initValue.map(initial =>
        value(BeAssignMember(BeClassReference(owner.reference), attribute.signature, initial), scope)))
      (definition +: assignments).mkString("\n")
    }
  }
}
