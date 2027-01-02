package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo, StepResult}
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.writing.{LanguageWriter, WritingPattern, WrittenPart, WrittenProgram}
import it.evadid.vm.state.ProgrammingStateBeExpression

/** Scala files ([[BeToScala]]): one part per class, with its companion object, and the module code, which holds the
  * function marked `@main`. Each file starts with the imports of the collections the program uses.
  */
private[conversion] object ScalaWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.ScalaFile
  override val splittable: Boolean = true
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-scala", PipelineLayer.Writing)

  override private[conversion] val patterns: Vector[WritingPattern] = ScalaWritingPatterns.all

  override protected def writePrepared(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean): StepResult[WrittenProgram] = {
    val (imports, parts, reported) = BeToScala.program(program.expression, humanLanguage, unusedCodeApart)
    StepResult.Succeeded(WrittenProgram(kind, imports, parts),
      reported ++ ScalaWritingPatterns.NamesKeptApart.messages(program.expression, ScalaNames(humanLanguage).styled))
  }

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = module(written.imports, parts)

  def module(imports: Option[String], parts: Vector[WrittenPart]): String = (imports.toVector ++ parts.map(_.text)).filter(_.nonEmpty).mkString("\n\n")
}
