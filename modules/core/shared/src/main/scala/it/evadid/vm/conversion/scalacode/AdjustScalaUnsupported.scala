package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.layer.{AppliedPattern, Messages, Origin, PatternInfo, PhaseRewrite, PipelineLayer, Program, SourceProgram, StepResult}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized}
import it.evadid.vm.diagnostics.UnsupportedReason

/** The adjusting step for Scala: a Normalized tree with every definition, statement and expression without a shared form
  * ([[ScalaUnsupported]]) replaced by [[ScalaUnsupportedStatement]] or [[ScalaUnsupportedExpression]] with its reason,
  * top-down.
  */
private[conversion] object AdjustScalaUnsupported extends PhaseRewrite[ScalaUnit[Normalized], ScalaUnit[Adjusted]] {
  override val id = "scala-adjust-unsupported"

  override val layer: PipelineLayer = PipelineLayer.Adjusted

  /** Relevant, as [[unsupportedExpression]]: only Scala keeps the part, as its text. */
  val unsupportedStatement: PatternInfo = PatternInfo("scala-unsupported-statement", relevant = true)
  val unsupportedExpression: PatternInfo = PatternInfo("scala-unsupported-expression", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(unsupportedStatement, unsupportedExpression)

  override def rewrite(read: SourceProgram[ScalaUnit[Normalized]]): StepResult[Program[ScalaUnit[Adjusted]]] = {
    val adjusted = read.program.map(Adjusting(ScalaUnsupported.overloads(read.program)).carried(_))

    def reported(pattern: PatternInfo, origin: Origin, reason: UnsupportedReason) =
      AppliedPattern.diagnostic(pattern, Messages.notSupported(reason.text), origin.location)

    StepResult.Succeeded(adjusted, adjusted.subtree.toVector.collect {
      case node: ScalaUnsupportedStatement => reported(unsupportedStatement, node.origin, node.reason)
      case node: ScalaUnsupportedExpression => reported(unsupportedExpression, node.origin, node.reason)
    })
  }

  /** The traversal, with the program's overloads without a shared form by their origin. */
  private final case class Adjusting(overloads: Map[Origin, UnsupportedReason]) extends ScalaPhaseChange[Normalized, Adjusted] {
    private def unsupported(value: ScalaStatement[Normalized], reason: UnsupportedReason): ScalaStatement[Adjusted] =
      ScalaUnsupportedStatement(value.origin.replacedBy(unsupportedStatement.id), reason, value)

    private def unsupported(value: ScalaExpression[Normalized], reason: UnsupportedReason): ScalaExpression[Adjusted] =
      ScalaUnsupportedExpression(value.origin.replacedBy(unsupportedExpression.id), reason, value)

    override def statement(value: ScalaStatement[Normalized]): ScalaStatement[Adjusted] =
      ScalaUnsupported.statement(value).orElse(overloads.get(value.origin)) match {
        case Some(reason) => unsupported(value, reason)
        case None => value match {
          case shared: ScalaInEveryPhase[Normalized @unchecked] => carriedStatement(shared)
          // Constructs that never have a shared form; ScalaUnsupported gives each a reason, so these are not reached.
          case other: ScalaUpToNormalizedNode[?] => unsupported(other, UnsupportedReason.NoSharedStatement)
        }
      }

    override def expression(value: ScalaExpression[Normalized]): ScalaExpression[Adjusted] = ScalaUnsupported.expression(value) match {
      case Some(reason) => unsupported(value, reason)
      case None => value match {
        case shared: ScalaInEveryPhase[Normalized @unchecked] => carriedExpression(shared)
        // Constructs that never have a shared form; ScalaUnsupported gives each a reason, so these are not reached.
        case other: ScalaUpToNormalizedNode[?] => unsupported(other, UnsupportedReason.NoSharedExpression)
      }
    }
  }
}
