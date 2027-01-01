package it.evadid.vm.conversion.writing

import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.LanguageProfile
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.types.BeUseValueReference
import it.evadid.vm.conversion.layer.{
  AppliedPattern, LayerPatterns, Messages, PatternId, PatternInfo, Pipeline, PipelineLayer,
  PipelineResult, PipelineStepId, PipelineStepInfo, StepResult, SyncPipeline
}
import it.evadid.vm.state.ProgrammingStateBeExpression

/** A writer's counterpart of a reading pattern: what a target language cannot hold as the shared tree has it, changed
  * explicitly and reported where it applied, so students learn what converting into the language changes or leaves
  * out (Python names overloads apart, Snap drops comments). The text written is the state's central form: what a
  * pattern changed stays changed when the text is read back, as nothing beside the text remembers the original. A
  * change of the tree is a [[WritingRewrite]], its own step before the writer; a change the writer makes as it writes
  * (it needs the writer's scope or types) is reported by the writer's step itself ([[applied]]).
  */
private[conversion] trait WritingPattern {
  /** A stable literal identifying the pattern in diagnostics and tests. */
  def id: String

  /** What the pattern changes, in general (the pattern catalogue): its entry `Message-Pattern-<id>`. */
  def patternDescription: MessageText = Messages.pattern(id)

  /** Whether the change alters how the program looks once written ([[PatternInfo.relevant]]); only relevant
    * applications are noted to students ([[it.evadid.vm.conversion.ConversionAnalysis]], the switch notice).
    */
  def relevant: Boolean

  final def info: PatternInfo = PatternInfo(PatternId(id), patternDescription, relevant)

  /** One application, reported unlocated (the shared tree has no places), with its `message`. */
  final def applied(message: MessageText): Diagnostic = AppliedPattern.unlocated(info, message)
}

/** A [[WritingPattern]] that changes the shared tree, or only reports a place in it, before the writer writes: its own step
  * of the writer's pipeline ([[LanguageWriter.prepared]]), named by its id, its applications that step's diagnostics.
  */
private[conversion] trait WritingRewrite extends WritingPattern {
  final def stepInfo: PipelineStepInfo = PipelineStepInfo(PipelineStepId(id), PipelineLayer.Writing, patternDescription)

  /** `expression` with this pattern applied, names spelled in `humanLanguage`, with a message for each place it
    * changed or reports (none: the pattern does not apply).
    */
  def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten

  /** This pattern as a step on a whole program. */
  final def step(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, ProgrammingStateBeExpression] =
    Pipeline.syncFromFunction(stepInfo) { (program: ProgrammingStateBeExpression) =>
      val rewritten = rewrite(program.expression, humanLanguage)
      StepResult.Succeeded(if rewritten.expression eq program.expression then program else program.copy(expression = rewritten.expression),
        rewritten.changes.map(applied))
    }
}

object WritingPattern {
  /** Whether `node` reads or assigns the variable a writer names `name` (`naming`). */
  private[conversion] def mentions(node: BeExpression, name: String, naming: BeDefineVariable => String): Boolean = node.subtree.exists {
    case BeUseValue(BeUseValueReference(variable), _) => naming(variable) == name
    case BeAssignVariable(variable, _) => naming(variable) == name
    case _ => false
  }

  /** A rewrite's result: the rewritten tree and one message per change. */
  final case class Rewritten(expression: BeExpression, changes: Vector[MessageText])

  /** `patterns` as consecutive steps, in order; no step for none. */
  private[conversion] def steps(patterns: Vector[WritingRewrite], humanLanguage: HumanLanguage)
  : SyncPipeline[ProgrammingStateBeExpression, ProgrammingStateBeExpression] =
    patterns.map(_.step(humanLanguage)).reduceOption(_.andThen(_)).getOrElse(new SyncPipeline[ProgrammingStateBeExpression, ProgrammingStateBeExpression] {
      override val steps: Vector[PipelineStepInfo] = Vector.empty

      override def apply(program: ProgrammingStateBeExpression): PipelineResult[ProgrammingStateBeExpression] = PipelineResult.Succeeded(program)
    })

  /** The patterns the writer of `language`'s programs applies or reports, as one Writing layer (empty without any). */
  private[conversion] def of(language: AppLanguage.ProgrammingLanguage): Vector[LayerPatterns] =
    LanguageProfile.of(language).flatMap(_.writer).map(_.patterns.map(_.info)).filter(_.nonEmpty)
      .map(patterns => LayerPatterns(PipelineLayer.Writing, patterns)).toVector
}
