package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{Origin, Phase}

import fastparse.Parsed
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.javacode.JavaInputLimits
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.layer.ProgramParser

/** Reads Arduino sketches ([[ArduinoGrammar]]). A sketch beyond the input limits that keep parsing bounded is one
  * unparsable statement; the limits are Java's ([[JavaInputLimits]]), as Arduino C's tokens are a subset of Java's.
  */
private[conversion] object ArduinoProgramParser extends ProgramParser[ArduinoSketch[Phase.Parsed]] {
  override val language: ProgrammingLanguage = AppLanguage.ArduinoC

  override protected val moduleStepInfo: PipelineStepInfo = PipelineStepInfo("arduino-parse-module", PipelineLayer.Parsed)

  override def parseModule(module: ModuleId, text: String): ArduinoSketch[Phase.Parsed] = {
    val whole = Origin.Source(module, SourceLines(text).span(0, text.length))
    JavaInputLimits.check(text) match {
      case Left(limit) => ArduinoSketch(whole, Vector(ArduinoUnparsable(Origin.Source(module, SourceLines(text).span(limit.offset,
        (limit.offset + 1).min(text.length))), limit.reason)))
      case Right(_) => fastparse.parse(text, context => new ArduinoGrammar(text, module).sketch(using context)) match {
        case Parsed.Success(sketch, _) => sketch
        case failure: Parsed.Failure => ArduinoSketch(whole, Vector(ArduinoUnparsable(whole, UnsupportedReason.ParserFailure(failure.msg))))
      }
    }
  }
}
