package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ReadLanguageProfile
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.{LayerPatterns, LayerRewrites, ParsedReading, Pipeline, PipelineLayer, PipelineResult, PipelineStepInfo, Program, ProgramPattern,
  SourceProgram, SourceSpan, SourceToken, SyncPipeline, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.neutral.{ErrorClasses, NeutralProgram}
import it.evadid.vm.conversion.project.{SourceKind, TextBasedProgramModule}

/** Scala's reading up to the language-independent layer ([[TextFrontend]]): one file of definitions per module.
  *
  *  - Normalized: [[NormalizeScala]], then parentheses without an effect left out ([[RedundantParenthesesLeftOut]]) and an
  *    object that starts the program as module code ([[MainObjectToModule]]), file by file.
  *  - Adjusted: [[AdjustScalaUnsupported]] and character literals reported as the texts they are read as
  *    ([[CharacterLiteralsToTexts]]), file by file.
  *  - Lowered: [[ScalaToNeutral]] file by file with the facts of the whole program ([[ScalaProgramFacts]]), the files joined
  *    with the program's start, then errors by their kinds' classes ([[ErrorClasses]]) and Scala's spellings of built-ins
  *    ([[ReadIntrinsicCalls]]); see [[resolving]].
  */
private[conversion] object ScalaFrontend extends TextFrontend {
  type Node[P] = ScalaUnit[P]

  override val profile: ReadLanguageProfile = ScalaProfile

  override val kind: SourceKind = SourceKind.ScalaFile
  override val kinds: Set[SourceKind] = Set(kind)

  override val parse: SyncPipeline[Vector[TextBasedProgramModule], SourceProgram[ScalaUnit[Parsed]]] =
    step("scala-syntax", PipelineLayer.Parsed)((modules: Vector[TextBasedProgramModule]) => ScalaProgramParser.program(modules)(files => Program(globalCode = files)))

  override val trees: ParsedReading[Node] = ScalaParsedReading

  override def tokens(text: String): Vector[SourceToken] = ScalaTokens.scan(text)._1

  /** Scala has no layout of its own yet: where a line is indented can be its meaning, so files keep the layout they are written in. */
  override def laidOut(text: String, tree: ScalaUnit[Parsed], within: Option[SourceSpan]): Option[String] = None

  val normalizing: LayerRewrites[ScalaUnit[Parsed], ScalaUnit[Normalized]] =
    LayerRewrites(Vector.empty, NormalizeScala, Vector(ProgramPattern(RedundantParenthesesLeftOut), ProgramPattern(MainObjectToModule)))

  val adjusting: LayerRewrites[ScalaUnit[Normalized], ScalaUnit[Adjusted]] =
    LayerRewrites(Vector.empty, AdjustScalaUnsupported, Vector(ProgramPattern(CharacterLiteralsToTexts)))

  private val errors = ErrorClasses(AppLanguage.Scala)

  private val intrinsics = ReadIntrinsicCalls(AppLanguage.Scala)

  override val patterns: Vector[LayerPatterns] =
    Vector(normalizing.patterns, adjusting.patterns, LayerPatterns(PipelineLayer.LanguageIndependent, Vector(errors.info, intrinsics.info)))

  override val normalize: SyncPipeline[SourceProgram[ScalaUnit[Parsed]], SourceProgram[ScalaUnit[Normalized]]] = normalizing.step

  type LocalPhase = Adjusted

  /** A file's own steps: its Normalized and Adjusted layers need nothing of the other files. */
  override val local: SyncPipeline[SourceProgram[ScalaUnit[Parsed]], SourceProgram[ScalaUnit[Adjusted]]] = normalize.andThen(adjusting.step)

  /** A file lowered with the whole program's facts ([[ScalaToNeutral.module]]), kept per file text and the facts. */
  private val lowering: SyncPipeline[(SourceProgram[ScalaUnit[Adjusted]], ScalaProgramFacts), ScalaToNeutral.Part] =
    step("scala-lowering", PipelineLayer.LanguageIndependent) {
      (input: (SourceProgram[ScalaUnit[Adjusted]], ScalaProgramFacts)) => ScalaToNeutral.module(input._1.texts, input._1.program, input._2)
    }.cachedBy((read, facts) => (read.texts, facts), Some(128))

  /** The files of a program lowered one by one with the facts of all their declarations. */
  private val inProgram: SyncPipeline[Vector[SourceProgram[ScalaUnit[Adjusted]]], Vector[ScalaToNeutral.Part]] = {
    val lowered = Pipeline.each(lowering)
    new SyncPipeline[Vector[SourceProgram[ScalaUnit[Adjusted]]], Vector[ScalaToNeutral.Part]] {
      override val steps: Vector[PipelineStepInfo] = lowered.steps

      override def apply(files: Vector[SourceProgram[ScalaUnit[Adjusted]]]): PipelineResult[Vector[ScalaToNeutral.Part]] = {
        val facts = files.map(read => ScalaProgramFacts.of(read.program)).foldLeft(ScalaProgramFacts.empty)(_ ++ _)
        lowered(files.map(_ -> facts))
      }
    }
  }

  /** The whole-program stage: the files lowered and joined with the program's start ([[ScalaToNeutral.joined]]), then
    * Scala's errors and spellings of built-ins, which the program's own definitions hide.
    */
  override val resolving: SyncPipeline[Vector[SourceProgram[ScalaUnit[Adjusted]]], NeutralProgram] =
    inProgram.andThen(step("scala-join-modules", PipelineLayer.LanguageIndependent)(ScalaToNeutral.joined))
      .andThen(pattern(PipelineLayer.LanguageIndependent)(errors)).andThen(pattern(PipelineLayer.LanguageIndependent)(intrinsics))
}
