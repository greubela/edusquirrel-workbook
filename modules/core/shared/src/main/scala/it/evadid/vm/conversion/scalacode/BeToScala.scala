package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Scala}
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeErrorHandler, BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeTry, BeWhile}
import it.evadid.vm.code.defining.{BeDefineAttribute, BeDefineClass, BeDefineFunction, BeDefineVariable, BeDependency, BeFunctionKind, BeReference, BeVisibility}
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSingleLineComment, ProgrammingConversionException}
import it.evadid.vm.code.others.{BeReturn, BeStartProgram, BeThrow}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.{ClassHierarchy, Reassignments}
import it.evadid.vm.conversion.cfamily.CountingLoops
import it.evadid.vm.conversion.layer.SourceText.indent
import it.evadid.vm.conversion.printing.{BlockVariables, BraceBlocks, EntryFunction, ModuleLayout, UsedCollections}
import it.evadid.vm.conversion.writing.{PartRole, WrittenPart}
import it.evadid.vm.diagnostics.{Diagnostic, UnsupportedReason}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.modules.{ListFunctionality, SystemFunctionality}
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference}

/** The one writer of Scala: a `BeExpression` as Scala 3 with braces, in the form reading leaves as it is.
  *
  * A program is its classes, its variables and its functions, then `@main def main(): Unit`, which runs the main sequence
  * ([[ModuleLayout]]); definitions alone have no `main`. A class's static members are its companion object's. Each class
  * with its companion is one part of the written program ([[ScalaWriter]]), everything else its global code. Types are
  * always written; `val` is what gets no other value ([[Reassignments]]), and a function's last value is its result.
  */
private[vm] object BeToScala {
  /** `program`'s classes and global code as parts, names spelled in `humanLanguage`, with the imports they share; with
    * `unusedCodeApart`, the `unused_code` functions are the last part. Also the changes written as Scala writes them
    * ([[ScalaWritingPatterns]]), in writing order.
    */
  def program(program: BeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean = false): (Option[String], Vector[WrittenPart], Vector[Diagnostic]) = {
    val whole = program match {
      case start: BeStartProgram => start
      case sequence: BeSequence => BeStartProgram(Some(sequence))
      case other => BeStartProgram(Some(BeSequence.optionalBody(List(other))))
    }
    val (parts, reported) = new Writer(whole, humanLanguage).parts(whole, unusedCodeApart)
    (imports(whole, parts), parts, reported)
  }

  /** One statement or value as Scala, e.g. for labels and messages. A whole program is its parts' texts. */
  def fragment(expression: BeExpression, humanLanguage: HumanLanguage): String = expression match {
    case whole: BeStartProgram =>
      val (imports, parts, _) = program(whole, humanLanguage)
      ScalaWriter.module(imports, parts)
    case other => new Writer(other, humanLanguage).node(other, ScalaScope())._1
  }

  /** The value of a variable that has none yet. */
  private val uninitialized = "uninitialized"

  /** Lists are `ArrayBuffer`s; the mutable sets and dictionaries are named through their package; the value of
    * a variable without one is the compiler's.
    */
  private def imports(whole: BeStartProgram, parts: Vector[WrittenPart]): Option[String] = {
    val used = UsedCollections.of(whole)
    val isUninitialized = parts.exists(_.text.linesIterator.exists(_.endsWith(s" = $uninitialized")))
    val lines = Seq(isUninitialized -> "scala.compiletime.uninitialized", (used.sets || used.dicts) -> "scala.collection.mutable",
      used.lists -> "scala.collection.mutable.ArrayBuffer").collect { case (true, path) => s"import $path" }
    Option.when(lines.nonEmpty)(lines.mkString("\n"))
  }

  /** What the writer knows where it writes: the variables declared so far, the current function's result, whether the
    * statement is that function's last, whose value is the result, and the changes reported so far.
    */
  private final case class ScalaScope(declared: Set[String] = Set.empty, result: Option[BeDataType] = None, isLast: Boolean = false,
      reported: Vector[Diagnostic] = Vector.empty) {
    def declaring(name: String): ScalaScope = copy(declared = declared + name)

    def reporting(change: Diagnostic): ScalaScope = copy(reported = reported :+ change)

    /** This scope with what `written`, a scope written from it, reported since. */
    def reportedIn(written: ScalaScope): ScalaScope = copy(reported = written.reported)
  }

  private final class Writer(root: BeExpression, humanLanguage: HumanLanguage) {
    private val names = ScalaNames(humanLanguage)
    private val blocks = BlockVariables(names.variable)
    private val hierarchy = ClassHierarchy.of(root)
    private val reassignments = Reassignments(root)
    private val nodes = root.subtree
    private val usedNames: Set[String] = nodes.collect {
      case variable: BeDefineVariable => names.variable(variable)
      case attribute: BeDefineAttribute => names.entity(attribute.signature.name)
      case function: BeDefineFunction => names.entity(function.signature.name)
    }.toSet
    private val values = ScalaValues(names, humanLanguage, node(_, ScalaScope())._1)

    import values.{as, operand, truthValue, value}

    if TurtleOperations.conflictsWith(root) then throw ProgrammingConversionException.unsupported(UnsupportedReason.TurtleClassConflict)

    // Programs

    /** What the parts are made of, in the program's order; `comments` stay with the item that follows them, and consecutive
      * variables (`true`) form one group.
      */
    private final case class Parts(classes: Vector[WrittenPart] = Vector.empty, members: Vector[(Boolean, String)] = Vector.empty,
        unused: Vector[String] = Vector.empty, comments: Vector[String] = Vector.empty, reported: Vector[Diagnostic] = Vector.empty) {
      def commented(text: String): String = (comments :+ text).mkString("\n")

      def member(isVariable: Boolean, text: String): Parts = copy(comments = Vector.empty, members = members.lastOption match {
        case Some((true, before)) if isVariable => members.init :+ (true -> s"$before\n${commented(text)}")
        case _ => members :+ (isVariable -> commented(text))
      })
    }

    def parts(whole: BeStartProgram, unusedCodeApart: Boolean): (Vector[WrittenPart], Vector[Diagnostic]) = {
      val (program, entryBody) = EntryFunction.split(whole)
      val layout = ModuleLayout.of(program)
      val started = layout.main ++ entryBody
      // Definitions alone start nothing; comments after them stay there.
      val starts = EntryFunction.of(whole).nonEmpty || layout.module.isEmpty || started.exists(!_.isInstanceOf[BeSingleLineComment])
      val functions = layout.module.collect { case definition: BeDefineFunction => definition }
      functions.groupBy(function => names.entity(function.signature.name) -> function.signature.inputs.map(_.variableType))
        .collectFirst { case ((name, _), definitions) if definitions.size > 1 => name }
        .foreach(name => throw ProgrammingConversionException.unsupported(UnsupportedReason.DuplicateFunction(Scala.name, name)))
      val scope = ScalaScope(declared = layout.module.flatMap(blocks.assigned).map(names.variable).toSet)

      def isSet(name: String, item: BeExpression) = Reassignments.assign((layout.module.filterNot(_ eq item) ++ started), name, names.variable)

      val written = layout.module.foldLeft(Parts()) { (parts, item) =>
        lazy val (text, after) = node(item, scope)

        def reporting = parts.copy(reported = parts.reported ++ after.reported)

        item match {
          case _: BeSingleLineComment => parts.copy(comments = parts.comments :+ text)
          case BeExpressionUnsupported.OfClass(name) =>
            reporting.copy(classes = parts.classes :+ classPart(name, parts.commented(text)), comments = Vector.empty)
          case owner: BeDefineClass => reporting.copy(classes = parts.classes :+ classPart(owner.name, parts.commented(text)), comments = Vector.empty)
          case definition: BeDefineFunction if unusedCodeApart && BeProgram.isUnusedCode(definition) =>
            reporting.copy(unused = parts.unused :+ parts.commented(text), comments = Vector.empty)
          case BeAssignVariable(target, assigned) => parts.member(true, variableLine(isSet(names.variable(target), item), target, as(assigned, target.variableType)))
          case variable: BeDefineVariable =>
            parts.member(true, declaration(variable, isSet(names.variable(variable), item)))
          case _ => reporting.member(false, text)
        }
      }
      val (mainText, afterMain) = if starts then node(BeSequence.optionalBody(started.toList), scope) else started.map(value).mkString("\n") -> scope
      val mainName = if functions.exists(function => names.entity(function.signature.name) == SourceNames.entryFunction)
      then ScalaWritingPatterns.fresh(SourceNames.entryFunction, usedNames) else SourceNames.entryFunction
      val end = if starts then Some(BraceBlocks.block(s"@main def $mainName(): Unit = {", mainText)) else Option.when(mainText.nonEmpty)(mainText)
      val global = written.members.map(_._2) ++ end
      val unusedName = BeProgram.unusedCodeName(1)
      (written.classes ++ Option.when(global.nonEmpty)(WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString(SourceNames.entryFunction), "Main", global.mkString("\n\n"))) ++
        Option.when(written.unused.nonEmpty)(WrittenPart(PartRole.UnusedCode, unusedName, names.className(unusedName), written.unused.mkString("\n\n"))),
        written.reported ++ afterMain.reported)
    }

    private def classPart(name: BeEntityName, text: String): WrittenPart =
      WrittenPart(PartRole.ClassDefinition(name), BeEntityName.fromCodeString(names.className(name)), names.className(name), text)

    // Statements

    /** `expression` as it stands, with the scope after it. */
    def node(expression: BeExpression, scope: ScalaScope): (String, ScalaScope) = expression match {
      case BeStartProgram(sequence) => sequence.fold("" -> scope)(node(_, scope))
      case sequence: BeSequence => this.sequence(sequence, scope)
      case BeIfElse(condition, thenBody, elseBody) => ifElse(condition, thenBody, elseBody, scope)
      case BeWhile(condition, body) => block(s"while (${conditionText(condition)}) {", body, scope.copy(isLast = false))
      case BeRepeatNr(amount, body) => block(s"for (_ <- 0 until ${as(amount, BeDataType.Int)}) {", body, scope.copy(isLast = false))
      case loop: BeFor => countingLoop(loop, scope.copy(isLast = false))
      case loop: BeForEach => forEach(loop, scope.copy(isLast = false))
      case dependency: BeDependency => dependency.definition(Scala).getOrElse("") -> scope
      case function: BeDefineFunction => this.function(function, scope)
      case owner: BeDefineClass => defineClass(owner, scope)
      case variable: BeDefineVariable => declaration(variable, isReassigned = true) -> scope.declaring(names.variable(variable))
      case assignment: BeAssignVariable => assign(assignment, Nil, scope)
      case BeReturn(None) => "return" -> scope
      case BeReturn(Some(result)) => s"${if scope.isLast then "" else "return "}${scope.result.fold(value(result))(as(result, _))}" -> scope
      case BeThrow(error) => s"throw ${value(error)}" -> scope
      case BeTry(body, handlers) => attempt(body, handlers, scope)
      case call: BeFunctionCall if call.signature.intrinsic.exists(SystemFunctionality.intrinsics) && call.arguments.size > 1 =>
        value(call) -> scope.reporting(ScalaWritingPatterns.PrintedValuesJoined.joined(call.arguments.size))
      case other => value(other) -> scope
    }

    /** A variable's first value declares it: `val`, or `var` where one of the statements `after` it in its block gives it another. */
    private def assign(assignment: BeAssignVariable, after: Seq[BeExpression], scope: ScalaScope): (String, ScalaScope) = {
      val name = names.variable(assignment.target)
      val written = as(assignment.value, assignment.target.variableType)
      (if scope.declared(name) then s"$name = $written" else variableLine(Reassignments.assign(after, name, names.variable), assignment.target, written)) ->
        scope.declaring(name)
    }

    private def variableLine(isReassigned: Boolean, variable: BeDefineVariable, written: String): String =
      s"${if isReassigned then "var" else "val"} ${names.typed(variable)} = $written"

    /** A variable declared on its own; without a value, as only the program's own variables are
      * ([[ScalaWritingPatterns.StartingValueWritten]]), it is `uninitialized`, its type's default.
      */
    private def declaration(variable: BeDefineVariable, isReassigned: Boolean): String =
      variableLine(isReassigned || variable.initValue.isEmpty, variable, variable.initValue.fold(BeToScala.uninitialized)(as(_, variable.variableType)))

    private def startingValue(variable: BeDefineVariable): String = value(ScalaWritingPatterns.startingValue(variable.variableType))

    /** A block's statements; what it declares ends with it. A variable a block makes and a later statement needs is declared
      * before the statement that holds the block. A loop's variable that is read after the loop is declared before it, and
      * the loop copies into it ([[BlockVariables.keepingLoopVariables]]).
      */
    private def sequence(sequence: BeSequence, scope: ScalaScope): (String, ScalaScope) = {
      val body = blocks.keepingLoopVariables(sequence, scope.declared)
      val last = body.lastIndexWhere(!_.isInstanceOf[BeSingleLineComment])
      val (lines, after) = body.zipWithIndex.foldLeft((Vector.empty[String], scope)) { case ((lines, current), (item, index)) =>
        val later = body.drop(index + 1)
        val (declarations, declared) = blocks.neededOutside(item, later, current.declared).foldLeft((Vector.empty[String], current)) {
          case ((done, known), variable) if blocks.always(item, names.variable(variable)) && !blocks.needs(item, names.variable(variable)) =>
            (done :+ variableLine(true, variable, startingValue(variable)), known.declaring(names.variable(variable)))
          case (_, variable) => throw ProgrammingConversionException.unsupported(UnsupportedReason.VariableOfBlock(names.variable(variable), Scala.name))
        }
        val inner = declared.copy(isLast = scope.isLast && index == last)
        val (text, next) = item match {
          case assignment: BeAssignVariable => assign(assignment, later, inner)
          case variable: BeDefineVariable =>
            declaration(variable, Reassignments.assign(later, names.variable(variable), names.variable)) -> inner.declaring(names.variable(variable))
          case other => node(other, inner)
        }
        ((lines ++ declarations) :+ text, next)
      }
      lines.filter(_.nonEmpty).mkString("\n") -> scope.reportedIn(after)
    }

    private def block(header: String, body: BeSequence, scope: ScalaScope): (String, ScalaScope) = {
      val (text, after) = node(body, scope)
      BraceBlocks.block(header, text) -> after
    }

    /** Scala names every handler's error, one the program does not name `e` (`e2`, … where that is taken). */
    private def attempt(body: BeSequence, handlers: List[BeErrorHandler], scope: ScalaScope): (String, ScalaScope) = {
      val tried = block("try {", body, scope)
      val (cases, after) = handlers.foldLeft((Vector.empty[String], tried._2)) { case ((done, current), handler) =>
        val name = handler.variable.fold(if usedNames("e") then freshName("e", scope) else "e")(names.variable)
        val (handled, after) = node(handler.body, current.declaring(name))
        (done :+ s"case $name: ${names.className(handler.caught.name)} =>${if handled.isEmpty then "" else "\n" + indent(handled)}", scope.reportedIn(after))
      }
      s"${tried._1} ${BraceBlocks.block("catch {", cases.mkString("\n"))}" -> after
    }

    /** An else branch holding only another if is written as an else-if chain; only a complete one has a value. */
    private def ifElse(condition: BeSequence, thenBody: BeSequence, elseBody: BeSequence, scope: ScalaScope): (String, ScalaScope) = {
      def isComplete(otherwise: BeSequence): Boolean = otherwise.body match {
        case Seq(nested: BeIfElse) => isComplete(nested.elseBody)
        case body => body.nonEmpty
      }

      def branches(condition: BeSequence, thenBody: BeSequence, otherwise: BeSequence, current: ScalaScope): (Vector[(Option[String], String)], ScalaScope) = {
        val (text, after) = node(thenBody, current)
        val (rest, end) = otherwise.body match {
          case Seq(BeIfElse(nextCondition, nextThen, nextElse)) => branches(nextCondition, nextThen, nextElse, after)
          case Seq() => Vector.empty -> after
          case _ =>
            val (last, end) = node(otherwise, after)
            Vector(None -> last) -> end
        }
        ((Some(conditionText(condition)) -> text) +: rest) -> end
      }

      val (written, after) = branches(condition, thenBody, elseBody, scope.copy(isLast = scope.isLast && isComplete(elseBody)))
      BraceBlocks.branches(written) -> after
    }

    private def conditionText(condition: BeSequence): String = condition.body match {
      case Seq(single) => truthValue(single, value(single))
      case _ => node(condition, ScalaScope())._1.replaceAll("\n", "")
    }

    /** `for (i <- 0 until n)`, its bound as Java's head has it ([[CountingLoops]]). Scala's counter exists only in its loop and
      * keeps its value there, so a variable declared before the loop, which keeps its last value as in Python, and one the
      * body sets is copied from a fresh counter at the start of each pass; the reader reads that form back. Reported as
      * [[ScalaWritingPatterns.LoopVariablesKept]].
      */
    private def countingLoop(loop: BeFor, scope: ScalaScope): (String, ScalaScope) = {
      val name = names.variable(loop.variable)
      val down = CountingLoops.down(loop)
      val isWhole = Seq(loop.start, loop.end).forall(_.staticInformationExpression.staticType == BeDataType.Int)

      def range(counter: String, body: BeSequence, inner: ScalaScope): (String, ScalaScope) =
        if isWhole then {
          val bound = if CountingLoops.writtenExclusive(loop.copy(variable = loop.variable.copy(variableType = BeDataType.Int)))
          then s"until ${CountingLoops.boundPast(loop.end, if down then -1 else 1, value)}" else s"to ${operandOfRange(loop.end)}"
          block(s"for ($counter <- ${operandOfRange(loop.start)} $bound${if down then " by -1" else ""}) {", body, inner.declaring(counter))
        } else {
          val decimal = loop.variable.copy(name = BeEntityName.fromCodeString(counter), variableType = BeDataType.Numeric, initValue = None)
          val (text, after) = node(body, inner.declaring(counter))
          s"${variableLine(true, decimal, value(loop.start))}\n" + BraceBlocks.block(s"while ($counter ${if down then ">=" else "<="} ${operand(loop.end)}) {",
            (Vector(text).filter(_.nonEmpty) :+ s"$counter = $counter ${if down then "-" else "+"} 1").mkString("\n")) ->
            after.reporting(ScalaWritingPatterns.DecimalCounterAsWhile.written(counter))
        }

      if !scope.declared(name) && !blocks.setInside(loop.body).exists(names.variable(_) == name) then scope.reportedOf(range(name, loop.body, scope))
      else {
        val counter = freshName(name, scope)
        val copy = BeAssignVariable(loop.variable, variableNamed(counter, if isWhole then BeDataType.Int else BeDataType.Numeric))
        scope.reportedOf(range(counter, loop.body.copy(body = copy +: loop.body.body), scope.reporting(ScalaWritingPatterns.LoopVariablesKept.counted(name, counter))))
      }
    }

    extension (scope: ScalaScope) private def reportedOf(written: (String, ScalaScope)): (String, ScalaScope) = written._1 -> scope.reportedIn(written._2)

    /** `until`, `to` and `by` bind less than every operator, so only the bounds themselves are written. */
    private def operandOfRange(bound: BeExpression): String = value(bound)

    private def variableNamed(name: String, dataType: BeDataType): BeExpression =
      BeUseValue(BeUseValueReference(BeDefineVariable(BeEntityName.fromCodeString(name), dataType)), None)

    /** A name for a variable the writer adds beside `name` (a loop's own counter). */
    private def freshName(name: String, scope: ScalaScope): String = ScalaWritingPatterns.fresh(name, candidate => usedNames(candidate) || scope.declared(candidate))

    /** `for (x <- xs)` over a list or set, `for (k <- d.keys)` over a dictionary's keys. As for counting loops, a variable
      * declared before the loop or set in it is set from a fresh one at the start of each pass.
      */
    private def forEach(loop: BeForEach, scope: ScalaScope): (String, ScalaScope) = {
      val name = names.variable(loop.variable)
      val collectionType = loop.collection.staticInformationExpression.staticType
      val collection = collectionType match {
        case _: BeDataType.DictType => s"${operand(loop.collection)}.keys"
        case _ => value(loop.collection)
      }
      if !scope.declared(name) && !blocks.setInside(loop.body).exists(names.variable(_) == name)
      then scope.reportedOf(block(s"for ($name <- $collection) {", loop.body, scope.declaring(name)))
      else {
        val item = freshName(name, scope)
        val copy = BeAssignVariable(loop.variable, variableNamed(item, BeForEach.itemType(collectionType).getOrElse(loop.variable.variableType)))
        scope.reportedOf(block(s"for ($item <- $collection) {", loop.body.copy(body = copy +: loop.body.body),
          scope.declaring(item).reporting(ScalaWritingPatterns.LoopVariablesKept.counted(name, item))))
      }
    }

    // Definitions

    /** `name: Type` of each input, and the inputs without a type, which are reported. */
    private def parameters(inputs: Seq[BeDefineVariable]): String = inputs.map(names.typed).mkString("(", ", ", ")")

    private def untyped(inputs: Seq[BeDefineVariable], scope: ScalaScope): ScalaScope =
      inputs.filter(_.variableType == BeDataType.AnyType).foldLeft(scope)((current, input) =>
        current.reporting(ScalaWritingPatterns.UntypedAsAny.written(names.variable(input))))

    /** The function's text, with `scope` and what writing it reported. */
    private def function(function: BeDefineFunction, scope: ScalaScope): (String, ScalaScope) = {
      val signature = function.signature
      val name = names.entity(signature.name)
      val result = signature.output.map(_.variableType).filter(_ != BeDataType.Unit)
      val typed = untyped(signature.inputs, scope)
      val reported = if result.contains(BeDataType.AnyType) then typed.reporting(ScalaWritingPatterns.UntypedAsAny.written(s"$name()")) else typed
      val inner = reported.copy(declared = scope.declared ++ signature.inputs.map(names.variable), result = result, isLast = result.nonEmpty)
      val overriding = if hierarchyOf(signature.owner).exists(hierarchy.overrides(_, signature)) then "override " else ""
      val (text, after) = block(s"$overriding${modifier(signature.visibility, signature.owner)}def $name${parameters(signature.inputs)}: ${result.fold("Unit")(names.typeName)} = {",
        function.body, inner)
      text -> scope.reportedIn(after)
    }

    private val classes: Map[BeReference.OfClass, BeDefineClass] = nodes.collect { case owner: BeDefineClass => owner.reference -> owner }.toMap

    private def hierarchyOf(owner: Option[BeReference.OfClass]): Option[BeDefineClass] = owner.flatMap(classes.get)

    /** Scala's access modifier of a member, with its space; public is what has none. */
    private def modifier(visibility: BeVisibility, owner: Option[BeReference.OfClass]): String = visibility match {
      case BeVisibility.Protected if owner.nonEmpty => "protected "
      case BeVisibility.Private if owner.nonEmpty => "private "
      case _ => ""
    }

    private def attributeLine(attribute: BeDefineAttribute, isReassigned: Boolean, written: String): String = {
      val signature = attribute.signature
      modifier(signature.visibility, Some(signature.owner)) + variableLine(isReassigned, BeDefineVariable(signature.name, signature.attributeType), written)
    }

    /** The class and its companion object, with `scope` and what writing them reported. The constructor is the class's
      * parameters and the code of its body: what it only takes over is a parameter `var name: String`, an attribute it
      * gives a value is declared there, and its other statements follow, in `locally` where they have variables of their own.
      */
    private def defineClass(owner: BeDefineClass, scope: ScalaScope): (String, ScalaScope) = {
      val name = names.className(owner.name)
      val reported = if owner.constructor.isEmpty && hierarchy.construction(owner).inputs.nonEmpty
      then scope.reporting(ScalaWritingPatterns.InheritedConstructorWritten.written(name)) else scope
      val constructor = hierarchy.constructor(owner)
      val written = ScalaConstructor.of(owner, constructor, names)
      val inputs = constructor.signature.inputs
      val own = ScalaScope(declared = inputs.map(names.variable).toSet, reported = untyped(inputs, reported).reported)

      val parameters = inputs.map(input => written.taken.get(input).fold(names.typed(input))(attribute =>
        s"${modifier(attribute.visibility, Some(attribute.owner))}${if reassignments.of(attribute) > 1 then "var" else "val"} ${names.typed(input)}"))
      val declared = owner.attributes.filterNot(attribute => written.taken.values.exists(_.reference == attribute.signature.reference))

      /** The attribute `statement`, at `index`, gives its first value, where the class can declare it. */
      def givenHere(statement: BeExpression, index: Int): Option[(BeDefineAttribute, BeExpression)] = statement match {
        case BeAssignMember(BeCurrentInstance(_), attribute, first) => declared.find(own => own.signature.reference == attribute.reference && own.initValue.isEmpty)
          .filterNot(_ => written.rest.take(index).exists(ScalaConstructor.uses(_, attribute)) || ScalaConstructor.uses(first, attribute)).map(_ -> first)
        case _ => None
      }

      val hasLocals = written.rest.exists(blocks.assigned(_).nonEmpty)
      val steps = written.rest.zipWithIndex.map((statement, index) => statement -> (if hasLocals then None else givenHere(statement, index)))
      val declaredThere = steps.flatMap(_._2).map(_._1)
      val fields = declared.filterNot(declaredThere.contains).map { attribute =>
        val signature = attribute.signature
        attributeLine(attribute, reassignments.of(signature) > 0 || attribute.initValue.isEmpty,
          attribute.initValue.fold(BeToScala.uninitialized)(as(_, signature.attributeType)))
      }
      val (constructing, afterConstructor) = if hasLocals then {
        val (text, after) = block("locally {", BeSequence.optionalBody(written.rest.toList), own)
        Vector(text) -> after
      } else steps.foldLeft((Vector.empty[String], own)) {
        case ((done, current), (_, Some((attribute, value)))) =>
          (done :+ attributeLine(attribute, reassignments.of(attribute.signature) > 1, as(value, attribute.signature.attributeType)), current)
        case ((done, current), (statement, None)) =>
          val (text, after) = node(statement, current)
          (done :+ text, current.reportedIn(after))
      }
      val (methods, afterMethods) = functions(owner.methods.filterNot(_.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod]), scope.reportedIn(afterConstructor))
      val (staticMethods, after) = functions(owner.methods.filter(_.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod]), afterMethods)
      val statics = owner.staticAttributes.map(attribute => attributeLine(attribute, reassignments.of(attribute.signature) > 0,
        attribute.initValue.fold(BeToScala.uninitialized)(as(_, attribute.signature.attributeType))))
      val superclass = owner.superclass.fold("")(superclass => s" extends ${names.className(superclass.name)}${
        if written.superclass.isEmpty then "" else superclassArguments(superclass, written.superclass)}")
      val companion = members(s"object $name {", statics, staticMethods)
      val isObject = (statics.nonEmpty || staticMethods.nonEmpty) && owner.constructor.isEmpty && owner.superclass.isEmpty && owner.attributes.isEmpty && methods.isEmpty && !isUsedAsType(owner)
      val whole = members(s"class $name${if parameters.isEmpty then "" else parameters.mkString("(", ", ", ")")}$superclass {", fields ++ constructing, methods)
      (if isObject then companion else if statics.isEmpty && staticMethods.isEmpty then whole else s"$whole\n\n$companion") -> scope.reportedIn(after)
    }

    private def functions(definitions: Seq[BeDefineFunction], scope: ScalaScope): (Vector[String], ScalaScope) =
      definitions.foldLeft((Vector.empty[String], scope)) { case ((done, current), method) =>
        val (text, next) = function(method, current)
        (done :+ text, next)
      }

    /** A class's or object's text: its variables as one group, then its methods. */
    private def members(header: String, variables: Seq[String], methods: Seq[String]): String = {
      val groups = Seq(variables.mkString("\n")).filter(_.nonEmpty) ++ methods
      s"$header${if groups.isEmpty then "" else "\n" + indent(groups.mkString("\n\n"))}\n}"
    }

    /** The values a class hands its superclass's constructor, as its parameters take them. */
    private def superclassArguments(superclass: BeReference.OfClass, arguments: Seq[BeExpression]): String =
      arguments.zipWithIndex.map((argument, index) => classes.get(superclass).flatMap(hierarchy.construction(_).inputs.lift(index))
        .fold(value(argument))(input => as(argument, input.variableType))).mkString("(", ", ", ")")

    /** Whether the program makes objects of `owner`, derives from it or names it as a type. */
    private def isUsedAsType(owner: BeDefineClass): Boolean = nodes.exists {
      case call: BeFunctionCall => call.signature.kind == BeFunctionKind.Constructor(owner.reference)
      case other: BeDefineClass => other.superclass.contains(owner.reference)
      case variable: BeDefineVariable => variable.variableType == BeDataType.ClassType(owner.name)
      case attribute: BeDefineAttribute => attribute.signature.attributeType == BeDataType.ClassType(owner.name)
      case _ => false
    }
  }
}
