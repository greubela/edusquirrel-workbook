package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineLayer, PipelineLocation, Messages, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.PhaseRewrite
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.layer.AppliedPattern
import it.evadid.vm.types.StringLiteral

/** The normalizing step for Python: a Python tree as Parsed in its canonical form, with unchanged behaviour. Augmented
  * assignments, comparison chains and f-strings are Parsed only: `x op= y` becomes `x = x op y` (an operator without a
  * shared meaning stays explicit in the value), `a < b < c` becomes `a < b and b < c`, and `f"Hi {name}!"` becomes
  * `"Hi " + str(name) + "!"`. The other normalizing patterns run on the Normalized tree ([[PythonTreePattern]]).
  */
private[conversion] object NormalizePython extends PhaseRewrite[PythonModule[Parsed], PythonModule[Normalized]] {
  override val id = "python-normalize"

  override val layer: PipelineLayer = PipelineLayer.Normalized


  /** Relevant: written back, `x += y` reads `x = x + y`. */
  val augmentedAssignment: PatternInfo = PatternInfo("python-augmented-assignment", relevant = true)
  /** Relevant: written back, `a < b < c` reads `a < b and b < c`. */
  val comparisonChain: PatternInfo = PatternInfo("python-comparison-chain", relevant = true)

  /** Relevant: written back, `f"Hi {name}!"` reads `"Hi " + str(name) + "!"`. */
  val formattedText: PatternInfo = PatternInfo("python-f-string-to-concatenation", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(augmentedAssignment, comparisonChain, formattedText)

  override def rewrite(read: SourceProgram[PythonModule[Parsed]]): StepResult[Program[PythonModule[Normalized]]] =
    StepResult.Succeeded(read.program.map(module), read.program.subtree.toVector.collect {
      case node: PythonAugmentedAssignment => AppliedPattern.diagnostic(augmentedAssignment, PipelineLocation.of(node.origin))
      case node: PythonComparison => AppliedPattern.diagnostic(comparisonChain, PipelineLocation.of(node.origin))
      case node: PythonFormattedText => AppliedPattern.diagnostic(formattedText, PipelineLocation.of(node.origin))
    })

  private object Normalizing extends PythonPhaseChange[Parsed, Normalized] {
    override def statement(value: PythonStatement[Parsed]): PythonStatement[Normalized] = NormalizePython.statement(value)

    override def expression(value: PythonExpression[Parsed]): PythonExpression[Normalized] = NormalizePython.expression(value)
  }

  def module(value: PythonModule[Parsed]): PythonModule[Normalized] = Normalizing.carried(value)

  def statement(value: PythonStatement[Parsed]): PythonStatement[Normalized] = value match {
    case PythonAugmentedAssignment(origin, target, operator, assigned) => PythonAssignment(origin.replacedBy(augmentedAssignment.id), expression(target), None,
      Some(PythonBinary(origin.replacedBy(augmentedAssignment.id), expression(target), operator, expression(assigned))))
    case shared: PythonInEveryPhase[Parsed @unchecked] => Normalizing.carriedStatement(shared)
    case kept: PythonUpToNormalizedNode[Parsed @unchecked] => Normalizing.carriedStatement(kept)
  }

  def expression(value: PythonExpression[Parsed]): PythonExpression[Normalized] = value match {
    case PythonComparison(origin, first, comparisons) =>
      val lefts = first +: comparisons.map(_._2)
      comparisons.zip(lefts).map { case ((operator, right), left) => PythonBinary(origin.replacedBy(comparisonChain.id), expression(left), operator, expression(right)) }
        .reduceLeft[PythonExpression[Normalized]]((left, right) => PythonBinary(origin.replacedBy(comparisonChain.id), left, PythonBinaryOperator.And, right))
    case PythonFormattedText(origin, parts) =>
      val replaced = origin.replacedBy(formattedText.id)
      val pieces = parts.collect {
        case Left(text) if text.nonEmpty => PythonLiteral[Normalized](replaced, PythonLiteralKind.Text, StringLiteral.quote(text))
        case Right(field) => PythonCall[Normalized](replaced, PythonName(replaced, "str"), Vector(expression(field)))
      }
      pieces.reduceLeftOption[PythonExpression[Normalized]](PythonBinary(replaced, _, PythonBinaryOperator.Plus, _))
        .getOrElse(PythonLiteral(replaced, PythonLiteralKind.Text, StringLiteral.quote("")))
    case shared: PythonInEveryPhase[Parsed @unchecked] => Normalizing.carriedExpression(shared)
    case kept: PythonUpToNormalizedNode[Parsed @unchecked] => Normalizing.carriedExpression(kept)
  }
}
