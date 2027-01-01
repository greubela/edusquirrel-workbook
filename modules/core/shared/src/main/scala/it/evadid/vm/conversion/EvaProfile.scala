package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.conversion.layer.{PipelineResult, SyncPipeline}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}

/** Eva's answers to the [[LanguageProfile]]: its state is the shared tree itself, so it has no source and no writer. */
object EvaProfile extends LanguageProfile {
  override val language: AppLanguage.ProgrammingLanguage = AppLanguage.EvaLanguage

  override def mark: LanguageMark = LanguageMark.Blocks

  override def view: ProgramView = ProgramView.EvaBlocks

  override def charted: Boolean = false

  /** The shared tree's JSON. */
  override def download: Option[(ProgrammingState, String) => ProgrammingProjectFormat] =
    Some((_, _) => ProgrammingProjectFormat.source(SourceKind.EvaExpression))

  override private[conversion] def stateReading(typed: String, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    ProgrammingStateConverter.noState(language)

  override private[conversion] def stateWriting: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = StateConversion.asTree

  override private[conversion] def writers: Vector[LanguageWriter] = Vector.empty

  override def syntax: Option[SourceSyntax] = None
}
