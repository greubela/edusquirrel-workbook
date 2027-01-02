package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.conversion.{LanguageMark, ProgramView, LanguageProfile, ReadLanguageProfile, SourceSyntax}
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.pythoncode.PythonSourceSyntax
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.code.defining.{BeDependency, BeVisibility}
import it.evadid.vm.conversion.layer.{BehaviorDifference, PipelineResult, SourceIdentity, SyncPipeline}
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateSnapStructured}

/** Snap's answers to the [[LanguageProfile]]: a project document, written by [[SnapWriter]]. */
object SnapProfile extends ReadLanguageProfile {
  override val language: AppLanguage.ProgrammingLanguage = AppLanguage.SnapLanguage

  override def displayName: String = "Snap!"

  override def mark: LanguageMark = LanguageMark.Snap

  override def view: ProgramView = ProgramView.SnapBlocks

  override def charted: Boolean = false

  override def download: Option[(ProgrammingState, String) => ProgrammingProjectFormat] =
    Some((_, _) => ProgrammingProjectFormat.source(SourceKind.SnapProject))

  override private[conversion] def stateReading(typed: String, dependencies: Set[BeDependency]): PipelineResult[ProgrammingState] =
    SnapFrontend.readXml(dependencies)(typed)

  override private[conversion] def stateWriting: SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = SnapWriter.document(English).map((document, meta) => ProgrammingStateSnapStructured(document, meta).persistent)

  override private[conversion] def writers: Vector[LanguageWriter] = Vector(SnapWriter)

  /** Snap's blocks have no text of their own; what its reading keeps as written is described in Python, but members'
    * names, which spell no visibility in Snap. Open: Snap's own block wording ([[SnapBlockCatalog]]) instead.
    */
  override val sourceSyntax: SourceSyntax = new PythonSourceSyntax {
    override def memberName(name: String, visibility: BeVisibility): String = name

    override def plainMemberName(source: String): String = source
  }

  /** Snap's programs are blocks: it writes no statement or value as text. */
  override def syntax: Option[SourceSyntax] = None

  override private[conversion] def writtenForms: WrittenForms = WrittenForms.none

  override private[conversion] val variablesHideFunctions: Boolean = false

  override private[conversion] def boundDifferences(origins: Map[SourceIdentity[BeExpression], CodeLocation]): Vector[Diagnostic] = Vector.empty

  override private[conversion] val positionFromEnd: Option[BehaviorDifference] = None

  override private[conversion] def arranged(statements: List[BeExpression]): List[BeExpression] = statements
}
