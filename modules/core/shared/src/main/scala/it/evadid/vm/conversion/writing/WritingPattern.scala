package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.types.BeUseValueReference
import it.evadid.vm.conversion.layer.{AppliedPattern, LayerPatterns, PatternId, PatternInfo, Pipeline, PipelineLayer, PipelineResult,
  PipelineStepId, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** A writer's counterpart of a reading pattern: what a target language cannot hold as the shared tree has it, changed
  * explicitly before writing ([[rewrite]], a `BeExpression => BeExpression`) and reported where it applied, so students
  * learn what converting into the language changes or leaves out (Python names overloads apart, Snap drops comments).
  * The text written is the state's central form: what a pattern changed stays changed when the text is read back, as
  * nothing beside the text remembers the original. A pattern whose change the writer's syntax makes (the tree has no
  * other form for it) returns the tree unchanged and only reports. Each pattern is its own step of the writer's
  * pipeline ([[LanguageWriter.prepared]]), its applications that step's [[AppliedPattern]] diagnostics.
  */
private[conversion] trait WritingPattern {
  /** A stable literal identifying the pattern in diagnostics and tests, also its step's id. */
  def id: String

  /** What the pattern changes, in general (the pattern catalogue and its step's name). */
  def patternDescription: LanguageMap[HumanLanguage]

  /** Whether the change alters how the program looks once written ([[PatternInfo.relevant]]); only relevant
    * applications are noted to students ([[it.evadid.vm.conversion.ConversionAnalysis]], the switch notice).
    */
  def relevant: Boolean

  final def info: PatternInfo = PatternInfo(PatternId(id), patternDescription, relevant)

  final def stepInfo: PipelineStepInfo = PipelineStepInfo(PipelineStepId(id), PipelineLayer.Writing, patternDescription)

  /** `expression` with this pattern applied, names spelled in `humanLanguage`, with a message for each place it
    * changed (none: the pattern does not apply).
    */
  def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten

  /** This pattern as a step on a whole program, reporting each application unlocated (the shared tree has no places). */
  final def step(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, ProgrammingStateBeExpression] =
    Pipeline.syncFromFunction(stepInfo) { (program: ProgrammingStateBeExpression) =>
      val rewritten = rewrite(program.expression, humanLanguage)
      StepResult.Succeeded(if rewritten.expression eq program.expression then program else program.copy(expression = rewritten.expression),
        rewritten.changes.map(AppliedPattern.unlocated(info, _)))
    }
}

object WritingPattern {
  /** Whether `node` reads or assigns the variable a writer names `name` (`naming`). */
  private[conversion] def mentions(node: BeExpression, name: String, naming: BeDefineVariable => String): Boolean = node.subtree.exists {
    case BeUseValue(BeUseValueReference(variable), _) => naming(variable) == name
    case BeAssignVariable(variable, _) => naming(variable) == name
    case _ => false
  }

  /** A pattern's result: the rewritten tree and one message per change. */
  final case class Rewritten(expression: BeExpression, changes: Vector[LanguageMap[HumanLanguage]])

  /** `patterns` as consecutive steps, in order; no step for none. */
  private[conversion] def steps(patterns: Vector[WritingPattern], humanLanguage: HumanLanguage)
      : SyncPipeline[ProgrammingStateBeExpression, ProgrammingStateBeExpression] =
    patterns.map(_.step(humanLanguage)).reduceOption(_.andThen(_)).getOrElse(new SyncPipeline[ProgrammingStateBeExpression, ProgrammingStateBeExpression] {
      override val steps: Vector[PipelineStepInfo] = Vector.empty
      override def apply(program: ProgrammingStateBeExpression): PipelineResult[ProgrammingStateBeExpression] = PipelineResult.Succeeded(program)
    })

  /** The patterns the writer of `language`'s programs applies, as one Writing layer (empty without any). */
  private[conversion] def of(language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage): Vector[LayerPatterns] =
    LanguageWriter.forLanguage(language).map(_.patterns.map(_.info)).filter(_.nonEmpty)
      .map(patterns => LayerPatterns(PipelineLayer.Writing, patterns)).toVector
}
