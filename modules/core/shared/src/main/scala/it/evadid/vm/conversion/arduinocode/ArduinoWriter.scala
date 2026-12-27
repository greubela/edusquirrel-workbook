package it.evadid.vm.conversion.arduinocode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo, StepResult}
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.writing.{LanguageWriter, WrittenPart, WrittenProgram}
import it.evadid.vm.state.ProgrammingStateBeExpression

/** Arduino sketches ([[BeToArduino]]): the whole program is one sketch, which is not split into parts. */
private[conversion] object ArduinoWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.ArduinoSketch
  override val splittable: Boolean = false
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-arduino", PipelineLayer.Writing)

  override protected def writePrepared(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean): StepResult[WrittenProgram] =
    StepResult.Succeeded(WrittenProgram(kind, None, Vector(BeToArduino.program(program.expression, humanLanguage))))

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = parts.map(_.text).mkString("\n\n")
}
