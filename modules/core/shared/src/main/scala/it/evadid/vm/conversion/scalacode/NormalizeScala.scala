package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.intrinsics.SharedOperations
import it.evadid.vm.conversion.layer.{AppliedPattern, Origin, PatternInfo, PhaseRewrite, PipelineLayer, Program, SourceProgram, StepResult}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.types.{BeDataType, StringLiteral}

/** The normalizing step for Scala: a tree as Parsed in its canonical form, with unchanged behaviour, one pattern per kind
  * of change, as Java's ([[it.evadid.vm.conversion.javacode.NormalizeJava]]):
  *
  *  - a method between its values, `a max b`, is its call `a.max(b)`;
  *  - an interpolated text, `s"Hallo $name"`, joins its parts, `"Hallo " + name`;
  *  - a `for` of several generators or with conditions is loops within loops, a condition an `if` around the body;
  *  - the value a function's body ends with is returned, `return value`, also where the body ends with an `if` or `try`.
  *    A function without a written result type returns one where its last value is none a command gives
  *    ([[ScalaResults]]).
  */
private[conversion] object NormalizeScala extends PhaseRewrite[ScalaUnit[Parsed], ScalaUnit[Normalized]] {
  override val id = "scala-normalize"

  override val layer: PipelineLayer = PipelineLayer.Normalized

  /** Relevant: written back, `a max b` reads `a.max(b)`. */
  val infixCall: PatternInfo = PatternInfo("scala-infix-call", relevant = true)
  /** Relevant: written back, `s"a$b"` reads `"a" + b`. */
  val interpolation: PatternInfo = PatternInfo("scala-interpolation-to-concatenation", relevant = true)
  /** Relevant: written back, `for x <- xs; y <- ys do` reads as a loop in a loop. */
  val nestedLoops: PatternInfo = PatternInfo("scala-generators-to-nested-loops", relevant = true)
  /** Not relevant: written back, the last value stands without `return` again. */
  val lastValue: PatternInfo = PatternInfo("scala-last-value-returned", relevant = false)
  /** Relevant: written back, `x += y` reads `x = x + y`, or the collection's method. Only reported here, as its meaning
    * follows from types ([[ScalaToNeutral]]).
    */
  val compoundAssignment: PatternInfo = PatternInfo("scala-compound-assignment", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(infixCall, interpolation, nestedLoops, lastValue, compoundAssignment)

  override def rewrite(read: SourceProgram[ScalaUnit[Parsed]]): StepResult[Program[ScalaUnit[Normalized]]] =
    StepResult.Succeeded(read.program.map(unit), read.program.subtree.toVector.flatMap {
      // A range's `to`, `until` and `by` are written between their values again.
      case node: ScalaInfix => Option.unless(ScalaRange.words(node.name))(AppliedPattern.diagnostic(infixCall, node.origin.location))
      case node: ScalaInterpolated => Some(AppliedPattern.diagnostic(interpolation, node.origin.location))
      case node: ScalaFor[?] if node.generators.size > 1 || node.generators.exists(_.guards.nonEmpty) =>
        Some(AppliedPattern.diagnostic(nestedLoops, node.origin.location))
      case node: ScalaCompoundAssignment[?] => Some(AppliedPattern.diagnostic(compoundAssignment, node.origin.location))
      case _ => None
    })

  def unit(value: ScalaUnit[Parsed]): ScalaUnit[Normalized] = Normalizing(ScalaResults.of(value)).carried(value)

  private final case class Normalizing(results: ScalaResults) extends ScalaPhaseChange[Parsed, Normalized] {
    override def statement(value: ScalaStatement[Parsed]): ScalaStatement[Normalized] = value match {
      case loop: ScalaFor[Parsed] => nested(loop, loop.generators.toList)
      case function: ScalaFunctionDef[Parsed] =>
        val built = carried(function)
        if results.returnsValue(function) then built.copy(body = built.body.map(returning)) else built
      case shared: ScalaInEveryPhase[Parsed @unchecked] => carriedStatement(shared)
      case kept: ScalaUpToNormalizedNode[Parsed @unchecked] => carriedStatement(kept)
    }

    override def expression(value: ScalaExpression[Parsed]): ScalaExpression[Normalized] = value match {
      case ScalaInfix(origin, left, name, nameSpan, right) =>
        ScalaCall(origin.replacedBy(infixCall.id), Some(expression(left)), name, Vector.empty, Vector(expression(right)), nameSpan)
      case text: ScalaInterpolated => joined(text)
      case shared: ScalaInEveryPhase[Parsed @unchecked] => carriedExpression(shared)
      case kept: ScalaUpToNormalizedNode[Parsed @unchecked] => carriedExpression(kept)
    }

    private def nested(loop: ScalaFor[Parsed], generators: List[ScalaGenerator[Parsed]]): ScalaStatement[Normalized] = {
      val origin = if loop.generators.size > 1 || loop.generators.exists(_.guards.nonEmpty) then loop.origin.replacedBy(nestedLoops.id) else loop.origin

      def block(statement: ScalaStatement[Normalized]) = ScalaBlock(origin, Vector(statement))

      generators match {
        case generator :: rest =>
          val inner: ScalaBlock[Normalized] = if rest.isEmpty then carried(loop.body) else block(nested(loop, rest))
          val guarded = generator.guards.foldRight(inner)((guard, body) => block(ScalaIf(origin, expression(guard), body, None)))
          ScalaFor(origin, Vector(ScalaGenerator(generator.origin, generator.variable, generator.nameSpan, expression(generator.collection), Vector.empty)), guarded)
        case Nil => carried(loop)
      }
    }

    /** The parts joined with `+`, starting with a text so that two values are not added. */
    private def joined(text: ScalaInterpolated): ScalaExpression[Normalized] = {
      val origin = text.origin.replacedBy(interpolation.id)

      def literal(content: String): ScalaExpression[Normalized] = ScalaLiteral(origin, ScalaLiteralKind.Text, StringLiteral.quote(content))

      def operand(value: ScalaExpression[Normalized]): ScalaExpression[Normalized] = value match {
        case _: ScalaBinary[?] | _: ScalaUnary[?] => ScalaParenthesized(origin, value)
        case other => other
      }

      // Neighbouring texts (`$$` beside others) are one.
      val parts = text.parts.foldLeft(Vector.empty[Either[String, ScalaExpression[Parsed]]]) {
        case (done :+ Left(before), Left(next)) => done :+ Left(before + next)
        case (done, next) => done :+ next
      }.filterNot(_ == Left(""))
      val values = parts.map(_.fold(literal, value => operand(expression(value))))
      val started = if parts.headOption.exists(_.isLeft) then values else literal("") +: values
      started.reduceLeft((left, right) => ScalaBinary(origin, left, "+", right))
    }
  }

  /** `block` with the value it ends with returned. */
  private def returning(block: ScalaBlock[Normalized]): ScalaBlock[Normalized] = {
    val last = block.statements.lastIndexWhere(!_.isTrivia)
    if last < 0 then block else block.copy(statements = block.statements.updated(last, block.statements(last) match {
      case ScalaExpressionStatement(_, ScalaStatementValue(_, statement)) => returned(statement)
      case ScalaExpressionStatement(origin, value) => ScalaReturn(origin.replacedBy(lastValue.id), Some(value))
      case statement => returned(statement)
    }))
  }

  /** `statement`, which a body ends with, with the value it ends with returned. */
  private def returned(statement: ScalaStatement[Normalized]): ScalaStatement[Normalized] = statement match {
    case branch: ScalaIf[Normalized] if branch.elseBlock.nonEmpty =>
      branch.copy(thenBlock = returning(branch.thenBlock), elseBlock = branch.elseBlock.map(returning))
    case attempt: ScalaTry[Normalized] => attempt.copy(body = returning(attempt.body), catches = attempt.catches.map(clause => clause.copy(body = returning(clause.body))))
    case ScalaBlockStatement(range, body) => ScalaBlockStatement(range, returning(body))
    case other => other
  }
}

/** Which functions of a module return a value: those with a result type other than `Unit`, and those without a written
  * one whose last value is known to be one.
  */
private[scalacode] final case class ScalaResults(functions: Map[String, ScalaFunctionDef[Parsed]], classes: Set[String]) {
  def returnsValue(function: ScalaFunctionDef[Parsed]): Boolean = returnsValue(function, Set.empty)

  /** `reading` are the functions being decided, which tell nothing of their own results. */
  private def returnsValue(function: ScalaFunctionDef[Parsed], reading: Set[String]): Boolean = function.returnType match {
    case Some(written) => written != ScalaType.Unit && function.name != "this"
    case None => !function.annotations.contains(ScalaAnnotation.Main) && function.name != "this" &&
      function.body.exists(endsWithValue(_, reading + function.name))
  }

  private def endsWithValue(block: ScalaBlock[Parsed], reading: Set[String]): Boolean = block.statements.findLast(!_.isTrivia).exists(isValue(_, reading))

  private def isValue(statement: ScalaStatement[Parsed], reading: Set[String]): Boolean = statement match {
    case ScalaExpressionStatement(_, value) => isValue(value, reading)
    case ScalaIf(_, _, thenBlock, Some(elseBlock)) => endsWithValue(thenBlock, reading) || endsWithValue(elseBlock, reading)
    case ScalaTry(_, body, _, _) => endsWithValue(body, reading)
    case ScalaBlockStatement(_, body) => endsWithValue(body, reading)
    case ScalaReturn(_, value) => value.nonEmpty
    case _ => false
  }

  private def isValue(value: ScalaExpression[Parsed], reading: Set[String]): Boolean = value match {
    case ScalaParenthesized(_, inner) => isValue(inner, reading)
    case ScalaStatementValue(_, statement) => isValue(statement, reading)
    case ScalaName(_, name) => functions.get(name).forall(function => !reading(name) && returnsValue(function, reading))
    case ScalaMember(_, receiver, name) => isResult(ScalaPaths.of(receiver).map(_ :+ name), name, reading)
    case ScalaCall(_, None, name, _, _, _) => isResult(Some(Vector(name)), name, reading)
    case ScalaCall(_, Some(receiver), name, _, _, _) => isResult(ScalaPaths.of(receiver).map(_ :+ name), name, reading)
    case ScalaOtherExpression(_, _) => false
    case _ => true
  }

  /** Whether calling `name`, at `path` if its receiver is named, gives a value: the module's own function by its result,
    * a library's by its own; commands of collections and the console give none.
    */
  private def isResult(path: Option[Seq[String]], name: String, reading: Set[String]): Boolean = functions.get(name) match {
    case Some(function) => !reading(name) && returnsValue(function, reading)
    case None if classes(name) => true
    case None => path.flatMap(names => SharedOperations.named(names.mkString("."))) match {
      case Some(library) => library.definition.flatMap(_.output).exists(_.variableType != BeDataType.Unit)
      case None => !ScalaResults.commands(name)
    }
  }
}

private[scalacode] object ScalaResults {
  /** Methods of collections called for what they change, and the console's. */
  private val commands: Set[String] = Set("print", "println", "append", "prepend", "addOne", "addAll", "appendAll", "subtractOne", "subtractAll", "insert",
    "update", "clear", "foreach", "filterInPlace")

  def of(unit: ScalaUnit[Parsed]): ScalaResults = {
    val nodes = unit.subtree.toVector
    ScalaResults(nodes.collect { case function: ScalaFunctionDef[Parsed] @unchecked => function.name -> function }.toMap,
      nodes.collect { case owner: ScalaClassDef[Parsed] @unchecked => owner.name }.toSet)
  }
}

/** The dotted paths of names, `this` and their members, e.g. `this.pen.color`. */
private[scalacode] object ScalaPaths {
  def of(value: ScalaExpression[?]): Option[Seq[String]] = value match {
    case ScalaName(_, name) => Some(Seq(name))
    case ScalaThis(_) => Some(Seq("this"))
    case ScalaMember(_, receiver, name) => of(receiver).map(_ :+ name)
    case _ => None
  }
}
