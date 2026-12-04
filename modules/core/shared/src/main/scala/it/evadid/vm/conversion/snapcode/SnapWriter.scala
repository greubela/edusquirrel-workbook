package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{Pipeline, PipelineDiagnostic, PipelineLayer, PipelineMessage, PipelineResult, PipelineStepInfo, PipelineSteps,
  StepResult, SyncPipeline}
import it.evadid.vm.conversion.writing.{LanguageWriter, PartRole, WrittenPart, WrittenProgram}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateSnapScalaModel, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap project XML: the whole program is one project, its global code, with its meta information in the scene header
  * ([[ProgrammingStateSnapScalaModel.projectXml]]); it is not split into modules. Its steps write the program's
  * document ([[document]], which converter 3 is too), then the document's XML ([[stepInfo]]).
  */
private[vm] object SnapWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.SnapProject
  override val splittable: Boolean = false
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-snap-xml", PipelineLayer.Writing, "Write Snap XML", "Snap-XML schreiben")

  /** The program as a Snap document with the meta information its structure implies, names spelled in `humanLanguage`
    * ([[BeToSnap.document]]).
    */
  def document(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, (SnapScalaModel.Document, SnapStateMetaInformation)] =
    PipelineSteps.step("be-to-snap", PipelineLayer.Writing, "Write Snap", "Snap schreiben")(BeToSnap.document(_, humanLanguage))

  /** A written document as the program's one part, its project XML. */
  private def project(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): WrittenProgram =
    WrittenProgram(kind, None, Vector(WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("project"), "project",
      ProgrammingStateSnapScalaModel(document, meta).projectXml)))

  /** [[document]]'s output as project XML; its failure is thrown as the conversion error it names. */
  override def write(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram = {
    val (document, meta) = this.document(humanLanguage)(program).orThrow
    project(document, meta)
  }

  /** [[document]], then its XML, reporting what writing `program` loses ([[diagnostics]]). */
  override def step(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, WrittenProgram] =
    new SyncPipeline[ProgrammingStateBeExpression, WrittenProgram] {
      private val documented = document(humanLanguage)
      override val steps: Vector[PipelineStepInfo] = documented.steps :+ stepInfo
      override def apply(program: ProgrammingStateBeExpression): PipelineResult[WrittenProgram] =
        Pipeline.continue(documented(program))(Pipeline.syncFromFunction(stepInfo)((written: (SnapScalaModel.Document, SnapStateMetaInformation)) =>
          StepResult.Succeeded(project(written._1, written._2), diagnostics(program))).apply)
    }

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = parts.map(_.text).mkString

  /** Snap scripts have no comment statements: a program's comments are not written. */
  override def diagnostics(program: ProgrammingStateBeExpression): Vector[PipelineDiagnostic] =
    Option.when(program.expression.subtree.exists(_.isInstanceOf[it.evadid.vm.code.errors.BeSingleLineComment]))(PipelineDiagnostic(
      PipelineMessage("Snap scripts have no comment statements; comments were not converted.",
        "Snap-Skripte haben keine Kommentaranweisungen; Kommentare wurden nicht übernommen."))).toVector
}
