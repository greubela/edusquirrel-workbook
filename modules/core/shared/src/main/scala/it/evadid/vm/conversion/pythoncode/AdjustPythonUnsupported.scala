package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.layer.{Origin, PatternInfo, PipelineLayer, Messages, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.PhaseRewrite
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized}
import it.evadid.vm.conversion.layer.AppliedPattern

/** The adjusting step for Python: a Normalized tree with every statement and expression without a shared form
  * ([[PythonUnsupported]]) replaced by [[PythonUnsupportedStatement]] or [[PythonUnsupportedExpression]] with its reason,
  * top-down, so the lowering reads only what the shared tree can represent. The nodes that exist up to Normalized cannot
  * reach the Adjusted tree: each of them has a reason. Unpacking is decided where it stands: an argument (`f(*args)`),
  * an item (`[*rest]`), several loop variables (`for i, x in …`). A function defined again with another number of
  * parameters replaces the earlier one in Python, while the shared tree keeps both as overloads, so it has no shared form.
  */
private[conversion] object AdjustPythonUnsupported extends PhaseRewrite[PythonModule[Normalized], PythonModule[Adjusted]] {
  override val id = "python-adjust-unsupported"

  override val layer: PipelineLayer = PipelineLayer.Adjusted


  /** Relevant, as [[unsupportedExpression]]: only Python keeps the part, as its text; other languages, blocks and
    * diagrams lose it.
    */
  val unsupportedStatement: PatternInfo = PatternInfo("python-unsupported-statement", relevant = true)
  val unsupportedExpression: PatternInfo = PatternInfo("python-unsupported-expression", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(unsupportedStatement, unsupportedExpression)

  /** Each unsupported part, reported with its reason. */
  override def rewrite(read: SourceProgram[PythonModule[Normalized]]): StepResult[Program[PythonModule[Adjusted]]] = {
    val adjusted = read.program.map(module)

    def reported(pattern: PatternInfo, origin: Origin, reason: UnsupportedReason) =
      AppliedPattern.diagnostic(pattern, Messages.notSupported(reason.text), origin.location)

    StepResult.Succeeded(adjusted, adjusted.subtree.toVector.collect {
      case node: PythonUnsupportedStatement => reported(unsupportedStatement, node.origin, node.reason)
      case node: PythonUnsupportedExpression => reported(unsupportedExpression, node.origin, node.reason)
    })
  }

  private object Adjusting extends PythonPhaseChange[Normalized, Adjusted] {
    override def statement(value: PythonStatement[Normalized]): PythonStatement[Adjusted] = AdjustPythonUnsupported.statement(value)

    override def expression(value: PythonExpression[Normalized]): PythonExpression[Adjusted] = AdjustPythonUnsupported.expression(value)

    override def part(value: PythonAstElement[Normalized]): PythonAstElement[Adjusted] = value match {
      case block: PythonBlock[Normalized] => PythonBlock(block.origin, statements(block.statements))
      case other => super.part(other)
    }
  }

  def module(value: PythonModule[Normalized]): PythonModule[Adjusted] = PythonModule(value.origin, statements(value.statements))

  /** The statements of a module or block, each function that defines an earlier one's name again with another number of
    * parameters an unsupported part.
    */
  private def statements(values: Vector[PythonStatement[Normalized]]): Vector[PythonStatement[Adjusted]] = values.zipWithIndex.map {
    case (definition: PythonFunctionDef[Normalized], index) if values.take(index).exists {
      case earlier: PythonFunctionDef[Normalized] => earlier.name == definition.name && earlier.parameters.size != definition.parameters.size
      case _ => false
    } => PythonUnsupportedStatement(definition.origin.replacedBy(unsupportedStatement.id),
      UnsupportedReason.RedefinedWithOtherParameters(definition.name), definition)
    case (other, _) => statement(other)
  }

  private def unsupported(value: PythonExpression[Normalized], reason: UnsupportedReason): PythonExpression[Adjusted] =
    PythonUnsupportedExpression(value.origin.replacedBy(unsupportedExpression.id), reason, value)

  /** Items of a call or display, each unpacked one an unsupported part. */
  private def items(values: Vector[PythonExpression[Normalized]], reason: UnsupportedReason): Vector[PythonExpression[Adjusted]] = values.map {
    case starred: PythonStarred[Normalized] => unsupported(starred, reason)
    case other => expression(other)
  }

  def statement(value: PythonStatement[Normalized]): PythonStatement[Adjusted] = PythonUnsupported.statement(value) match {
    case Some(reason) => PythonUnsupportedStatement(value.origin.replacedBy(unsupportedStatement.id), reason, value)
    case None => value match {
      case loop: PythonFor[Normalized] => Adjusting.carried(loop).copy(target = loop.target match {
        case several: PythonTuple[Normalized] => unsupported(several, UnsupportedReason.SeveralLoopVariables)
        case one => expression(one)
      })
      // What stands for the missing code of an abstract method (`pass`, `...`, its description) is no code.
      case method: PythonFunctionDef[Normalized] if PythonUnsupported.isAbstract(method) =>
        Adjusting.carried(method.copy(body = method.body.copy(statements = Vector.empty)))
      case shared: PythonInEveryPhase[Normalized @unchecked] => Adjusting.carriedStatement(shared)
      // Constructs that never have a shared form; PythonUnsupported gives each a reason, so these are not reached.
      case other: PythonUpToNormalizedNode[?] =>
        PythonUnsupportedStatement(other.origin.replacedBy(unsupportedStatement.id), UnsupportedReason.NoSharedStatement, other)
    }
  }

  def expression(value: PythonExpression[Normalized]): PythonExpression[Adjusted] = PythonUnsupported.expression(value) match {
    case Some(reason) => unsupported(value, reason)
    case None => value match {
      case PythonList(span, values) => PythonList(span, items(values, UnsupportedReason.UnpackingItems))
      case PythonTuple(span, values) => PythonTuple(span, items(values, UnsupportedReason.UnpackingItems))
      case PythonParenthesized(_, inner) => expression(inner)
      case PythonSet(span, values) => PythonSet(span, items(values, UnsupportedReason.UnpackingItems))
      case PythonCall(span, callee, arguments) => PythonCall(span, expression(callee), items(arguments, UnsupportedReason.UnpackingArguments))
      // A slice is the one index of a list (`items[a:b]`); PythonUnsupported rejects steps and slices among several indices.
      case shared: PythonInEveryPhase[Normalized @unchecked] => Adjusting.carriedExpression(shared)
      // Constructs that never have a shared form; PythonUnsupported gives each a reason, so these are not reached.
      case other: PythonUpToNormalizedNode[?] => unsupported(other, UnsupportedReason.NoSharedExpression)
    }
  }
}
