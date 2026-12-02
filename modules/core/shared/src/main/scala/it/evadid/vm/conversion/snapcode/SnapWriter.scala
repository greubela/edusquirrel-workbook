package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.PipelineStepInfo
import it.evadid.vm.conversion.writing.{LanguageWriter, PartRole, WrittenPart, WrittenProgram}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateSnapScalaModel}

/** Snap project XML ([[BeToSnap.document]]): the whole program is one project, its global code, with its meta
  * information in the scene header ([[ProgrammingStateSnapScalaModel.projectXml]]); it is not split into modules.
  */
object SnapWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.SnapProject
  override val splittable: Boolean = false
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-snap-xml", "Write Snap XML", "Snap-XML schreiben")

  override def write(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram = {
    val (document, meta) = BeToSnap.document(program, humanLanguage)
    WrittenProgram(kind, None, Vector(WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("project"), "project",
      ProgrammingStateSnapScalaModel(document, meta).projectXml)))
  }

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = parts.map(_.text).mkString
}
