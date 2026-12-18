package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.{LayerPatterns, LayerRewrites, Pipeline, PipelineLayer, PipelineResult, PipelineStepInfo, ProgramPattern, SyncPipeline}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.project.{TextBasedProgramModule, SourceKind}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.{SourceProgram, SourceSpan, SourceToken, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.NeutralProgram

/** Python's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.TextFrontend]]): one
  * Python module of global code per module, read with its verbatim library definitions blanked ([[PythonLibraryCode]]).
  * Each layer's patterns are one ordered list ([[normalizing]], [[adjusting]]; all of them: [[patterns]]).
  *
  *  - Normalized: [[NormalizePython]], then the main guard as module code ([[RemoveMainGuard]], first) and the error
  *    stream ([[PrintToErrorStream]]), methods without `self` as static ([[MethodWithoutSelfIsStatic]]); module by
  *    module ([[local]]).
  *  - Adjusted: [[AdjustPythonUnsupported]]; module by module.
  *  - Lowered: [[PythonToNeutral]] module by module with the whole program's context, the modules joined, member names
  *    without their visibility prefix ([[PythonMemberVisibility]]), then Python's spellings of built-ins
  *    ([[ReadIntrinsicCalls]]); see [[resolving]].
  */
private[conversion] object PythonFrontend extends TextFrontend {
  type Node[P] = PythonModule[P]

  override val language: ProgrammingLanguage = AppLanguage.Python

  /** Each module is a Python module: classes, functions and module code. */
  override val kind: SourceKind = SourceKind.PythonModule
  override val kinds: Set[SourceKind] = Set(kind)

  /** The modules with their verbatim library definitions blanked, keeping offsets and lines: they are their
    * dependencies', not the program's.
    */
  val libraryCode: SyncPipeline[Vector[TextBasedProgramModule], Vector[TextBasedProgramModule]] =
    step("python-library-code", PipelineLayer.Raw, "Leave out the library code", "Bibliothekscode auslassen", "Omettre le code des bibliothèques")(
      _.map(module => module.copy(text = PythonLibraryCode.masked(module.text))))

  /** Every module is read, one module of global code each, or of unused code
    * ([[it.evadid.vm.conversion.project.ModuleId.holdsUnusedCode]]); unreadable lines stay as nodes. The texts are the
    * masked ones.
    */
  override val parse: SyncPipeline[Vector[TextBasedProgramModule], SourceProgram[PythonModule[Parsed]]] =
    libraryCode.andThen(step("python-syntax", PipelineLayer.Parsed, "Read Python", "Python lesen", "Lire le Python")((masked: Vector[TextBasedProgramModule]) =>
      PythonProgramParser.program(masked)(global => Program(globalCode = global))))

  override def tokens(text: String): Vector[SourceToken] = PythonTokens.scan(text)

  override def laidOut(text: String, tree: PythonModule[Parsed], within: Option[SourceSpan]): Option[String] =
    PythonLayout.formatted(text, tree, within)

  /** The Normalized layer, in order. Negative indices count from the end of lists only, which the binder decides from
    * the receiver's type ([[it.evadid.vm.conversion.neutral.NeutralExpression.Index]]).
    */
  val normalizing: LayerRewrites[PythonModule[Parsed], PythonModule[Normalized]] =
    LayerRewrites(Vector.empty, NormalizePython, Vector(ProgramPattern(RedundantParenthesesLeftOut), ProgramPattern(RemoveMainGuard), ProgramPattern(PrintToErrorStream),
      ProgramPattern(MethodWithoutSelfIsStatic)))

  /** The Adjusted layer. */
  val adjusting: LayerRewrites[PythonModule[Normalized], PythonModule[Adjusted]] = LayerRewrites(Vector.empty, AdjustPythonUnsupported, Vector.empty)

  private val intrinsics = ReadIntrinsicCalls(AppLanguage.Python)

  override val patterns: Vector[LayerPatterns] =
    Vector(normalizing.patterns, adjusting.patterns, LayerPatterns(PipelineLayer.LanguageIndependent, Vector(intrinsics.info)))

  override val normalize: SyncPipeline[SourceProgram[PythonModule[Parsed]], SourceProgram[PythonModule[Normalized]]] = normalizing.step

  type LocalPhase = Adjusted

  /** A module's own steps: its Normalized and Adjusted layers need nothing of the other modules. */
  override val local: SyncPipeline[SourceProgram[PythonModule[Parsed]], SourceProgram[PythonModule[Adjusted]]] = normalize.andThen(adjusting.step)

  /** A module lowered with the whole program's context ([[PythonToNeutral.module]]), kept per module text and context. */
  private val lowering: SyncPipeline[(SourceProgram[PythonModule[Adjusted]], PythonProgramContext), PythonModulePart] =
    step("python-lowering", PipelineLayer.LanguageIndependent, "Translate Python to the shared form", "Python in die gemeinsame Form übersetzen", "Traduire le Python dans la forme commune") {
      (input: (SourceProgram[PythonModule[Adjusted]], PythonProgramContext)) => PythonToNeutral.module(input._1.texts, input._1.program, input._2)
    }.cachedBy((read, context) => (read.texts, context), Some(128))

  /** The modules of a program lowered one by one, each with the context all modules summarize
    * ([[PythonProgramContext]]); each module's part is kept per module text and context.
    */
  val inProgram: SyncPipeline[Vector[SourceProgram[PythonModule[Adjusted]]], Vector[PythonModulePart]] =
    new SyncPipeline[Vector[SourceProgram[PythonModule[Adjusted]]], Vector[PythonModulePart]] {
      private val lowered = Pipeline.each(lowering)
      override val steps: Vector[PipelineStepInfo] = lowered.steps

      override def apply(modules: Vector[SourceProgram[PythonModule[Adjusted]]]): PipelineResult[Vector[PythonModulePart]] = {
        val summaries = modules.map(read => PythonProgramContext.summary(read.texts, read.program))
        val texts = modules.flatMap(_.texts.values)
        lowered(modules.zip(summaries.map(PythonProgramContext.of(_, summaries, texts))))
      }
    }

  /** The whole-program stage: the modules lowered with the program's context ([[inProgram]]), the parts joined
    * ([[PythonToNeutral.joined]]: the unused code before the program's start), member names without their visibility
    * prefix in all modules ([[PythonMemberVisibility]]), then Python's spellings of built-ins, which the program's own
    * definitions in all its modules hide.
    */
  override val resolving: SyncPipeline[Vector[SourceProgram[PythonModule[Adjusted]]], NeutralProgram] =
    inProgram.andThen(step("python-join-modules", PipelineLayer.LanguageIndependent, "Join the modules' Python as one program",
        "Das Python der Module zu einem Programm verbinden", "Réunir le Python des modules en un seul programme")(PythonToNeutral.joined))
      .andThen(step("python-member-visibility", PipelineLayer.LanguageIndependent, "Read member visibility from Python names",
        "Sichtbarkeit von Membern aus Python-Namen lesen", "Lire la visibilité des membres à partir des noms Python")(PythonMemberVisibility(_)))
      .andThen(pattern(PipelineLayer.LanguageIndependent)(intrinsics))
}
