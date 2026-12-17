package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{Pipeline, PipelineLayer, PipelineStepInfo, PipelineSteps, StepResult, SyncPipeline}
import it.evadid.vm.conversion.writing.{LanguageWriter, PartRole, WritingPattern, WrittenPart, WrittenProgram}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateSnapStructured, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap project XML: the whole program is one project, its global code, with its meta information in the scene header
  * ([[ProgrammingStateSnapStructured.projectXml]]); it is not split into modules. Its steps apply its patterns
  * ([[SnapWritingPatterns]]), write the program's document ([[document]], which converter 3 is too), then the
  * document's XML ([[stepInfo]]).
  */
private[vm] object SnapWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.SnapProject
  override val splittable: Boolean = false
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-snap-xml", PipelineLayer.Writing, "Write Snap XML", "Snap-XML schreiben", "Écrire le XML de Snap")

  override private[conversion] val patterns: Vector[WritingPattern] = SnapWritingPatterns.all

  /** The program as a Snap document with the meta information its structure implies, names spelled in `humanLanguage`:
    * the patterns, then [[BeToSnap.document]].
    */
  def document(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, (SnapScalaModel.Document, SnapStateMetaInformation)] =
    prepared(humanLanguage).andThen(documented(humanLanguage))

  private def documented(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, (SnapScalaModel.Document, SnapStateMetaInformation)] =
    PipelineSteps.step("be-to-snap", PipelineLayer.Writing, "Write Snap", "Snap schreiben", "Écrire en Snap")(BeToSnap.document(_, humanLanguage))

  /** A written document as the program's one part, its project XML. */
  private def project(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): WrittenProgram =
    WrittenProgram(kind, None, Vector(WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("project"), "project",
      ProgrammingStateSnapStructured(document, meta).projectXml)))

  /** A program the patterns were applied to as project XML; the unused code stays in place (detached scripts). */
  override protected def writePrepared(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean): StepResult[WrittenProgram] = {
    val (document, meta) = documented(humanLanguage)(program).orThrow
    StepResult.Succeeded(project(document, meta))
  }

  /** [[document]], then its XML. */
  override private[conversion] def written(humanLanguage: HumanLanguage, unusedCodeApart: Boolean): SyncPipeline[ProgrammingStateBeExpression, WrittenProgram] =
    document(humanLanguage).andThen(Pipeline.syncFromFunction(stepInfo)((written: (SnapScalaModel.Document, SnapStateMetaInformation)) =>
      StepResult.Succeeded(project(written._1, written._2))))

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = parts.map(_.text).mkString
}
