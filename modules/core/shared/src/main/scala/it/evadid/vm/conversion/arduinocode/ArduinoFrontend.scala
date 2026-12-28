package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.conversion.ReadLanguageProfile
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.cfamily.CFamilyTokens
import it.evadid.vm.conversion.layer.ParsedReading
import it.evadid.vm.conversion.layer.{LayerPatterns, LayerRewrites, Pipeline, PipelineLayer, Program, SourceProgram, SourceSpan, SourceToken, SyncPipeline, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.vm.conversion.project.{SourceKind, TextBasedProgramModule}

/** Arduino C's reading up to the language-independent layer ([[TextFrontend]]): one sketch of global code per module.
  *
  *  - Normalized: [[NormalizeArduino]], sketch by sketch.
  *  - Adjusted: [[AdjustArduinoUnsupported]], sketch by sketch.
  *  - Lowered: [[ArduinoToNeutral]] sketch by sketch, the sketches joined with the program's start, then Arduino C's
  *    spellings of built-ins and the Arduino library ([[ReadIntrinsicCalls]]); see [[resolving]].
  *
  * Its tokens are the C family's ([[CFamilyTokens]]), Java's superset of its own.
  */
private[conversion] object ArduinoFrontend extends TextFrontend {
  type Node[P] = ArduinoSketch[P]

  override val profile: ReadLanguageProfile = ArduinoProfile

  override val kind: SourceKind = SourceKind.ArduinoSketch
  override val kinds: Set[SourceKind] = Set(kind)

  override val parse: SyncPipeline[Vector[TextBasedProgramModule], SourceProgram[ArduinoSketch[Parsed]]] =
    step("arduino-syntax", PipelineLayer.Parsed)((modules: Vector[TextBasedProgramModule]) =>
      ArduinoProgramParser.program(modules)(global => Program(globalCode = global)))

  override val trees: ParsedReading[Node] = ArduinoParsedReading

  override def tokens(text: String): Vector[SourceToken] = CFamilyTokens.scan(text)._1

  /** Arduino C has no layout of its own yet: sketches keep the layout they are written in. */
  override def laidOut(text: String, tree: ArduinoSketch[Parsed], within: Option[SourceSpan]): Option[String] = None

  val normalizing: LayerRewrites[ArduinoSketch[Parsed], ArduinoSketch[Normalized]] = LayerRewrites(Vector.empty, NormalizeArduino, Vector.empty)

  val adjusting: LayerRewrites[ArduinoSketch[Normalized], ArduinoSketch[Adjusted]] = LayerRewrites(Vector.empty, AdjustArduinoUnsupported, Vector.empty)

  private val intrinsics = ReadIntrinsicCalls(AppLanguage.ArduinoC)

  override val patterns: Vector[LayerPatterns] =
    Vector(normalizing.patterns, adjusting.patterns, LayerPatterns(PipelineLayer.LanguageIndependent, Vector(intrinsics.info)))

  override val normalize: SyncPipeline[SourceProgram[ArduinoSketch[Parsed]], SourceProgram[ArduinoSketch[Normalized]]] = normalizing.step

  type LocalPhase = Adjusted

  /** A sketch's own steps: its Normalized and Adjusted layers need nothing of the other sketches. */
  override val local: SyncPipeline[SourceProgram[ArduinoSketch[Parsed]], SourceProgram[ArduinoSketch[Adjusted]]] = normalize.andThen(adjusting.step)

  /** A sketch lowered ([[ArduinoToNeutral.sketch]]), kept per module text. */
  private val lowering: SyncPipeline[SourceProgram[ArduinoSketch[Adjusted]], Vector[it.evadid.vm.conversion.neutral.NeutralStatement]] =
    step("arduino-lowering", PipelineLayer.LanguageIndependent) {
      (read: SourceProgram[ArduinoSketch[Adjusted]]) => ArduinoToNeutral.sketch(read.texts, read.program)
    }.cachedBy(_.texts, Some(128))

  /** The whole-program stage: the sketches lowered one by one, joined with the program's start
    * ([[ArduinoToNeutral.joined]]), then Arduino C's spellings of built-ins, which the program's own definitions hide.
    */
  override val resolving: SyncPipeline[Vector[SourceProgram[ArduinoSketch[Adjusted]]], NeutralProgram] =
    Pipeline.each(lowering).andThen(step("arduino-join-sketches", PipelineLayer.LanguageIndependent)(ArduinoToNeutral.joined))
      .andThen(pattern(PipelineLayer.LanguageIndependent)(intrinsics))
}
