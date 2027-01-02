package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, HumanLanguage}
import it.evadid.vm.conversion.layer.{Messages, PipelineLayer, PipelineStepInfo, StepResult}
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.writing.{LanguageWriter, PositionsFromEnd, TurtleDoneLeftOut, WritingPattern, WrittenPart, WrittenProgram}
import it.evadid.vm.state.ProgrammingStateBeExpression

/** Arduino sketches ([[BeToArduino]]): the whole program is one sketch, which is not split into parts. */
private[conversion] object ArduinoWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.ArduinoSketch
  override val splittable: Boolean = false
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-arduino", PipelineLayer.Writing)

  /** An Arduino does not check positions: it reads or changes whatever memory lies there. */
  override private[conversion] val patterns: Vector[WritingPattern] =
    Vector(new PositionsFromEnd(ArduinoC, "arduino", Messages("PositionFromEndUnnoticed", _)), new TurtleDoneLeftOut(ArduinoC, "arduino"))

  override protected def writePrepared(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean, whole: BeExpression): StepResult[WrittenProgram] =
    StepResult.Succeeded(WrittenProgram(kind, None, Vector(BeToArduino.program(program.expression, humanLanguage))))

  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = parts.map(_.text).mkString("\n\n")
}
