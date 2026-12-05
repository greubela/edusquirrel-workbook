package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.{LayerPatterns, LayerRewrites, PipelineLayer, ProgramPattern, SyncPipeline}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.project.{TextBasedProgramModule, SourceKind}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.{SourceProgram, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.NeutralProgram

/** Python's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.LanguageFrontend]]): one
  * module of global code per program, read with its verbatim library definitions blanked ([[PythonLibraryCode]]).
  * Each layer's patterns are one ordered list ([[normalizing]], [[adjusting]]; all of them: [[patterns]]).
  *
  *  - Normalized: [[NormalizePython]], then the main guard as module code ([[RemoveMainGuard]], first) and the error
  *    stream ([[PrintToErrorStream]]).
  *  - Adjusted: [[AdjustPythonUnsupported]].
  *  - Lowered: [[PythonToNeutral]], member names without their visibility prefix ([[PythonMemberVisibility]]), then
  *    Python's spellings of built-ins ([[ReadIntrinsicCalls]]).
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
    step("python-library-code", PipelineLayer.Raw, "Leave out the library code", "Bibliothekscode auslassen")(
      _.map(module => module.copy(text = PythonLibraryCode.masked(module.text))))

  /** Every module is read, one module of global code each, or of unused code
    * ([[it.evadid.vm.conversion.project.ModuleId.holdsUnusedCode]]); unreadable lines stay as nodes. The texts are the
    * masked ones.
    */
  override val parse: SyncPipeline[Vector[TextBasedProgramModule], SourceProgram[PythonModule[Parsed]]] =
    libraryCode.andThen(step("python-syntax", PipelineLayer.Parsed, "Read Python", "Python lesen") { (masked: Vector[TextBasedProgramModule]) =>
      val (unused, global) = masked.partition(_.id.holdsUnusedCode)
      def parsed(modules: Vector[TextBasedProgramModule]) = modules.map(module =>
        PythonProgramParser.parseModuleStep((module.id, module.text)).toOption.getOrElse(throw IllegalStateException("Reading Python failed.")))
      SourceProgram(masked.map(module => module.id -> module.text).toMap, Program(globalCode = parsed(global), unusedCode = parsed(unused)))
    })

  /** The Normalized layer, in order. Negative indices count from the end of lists only, which the binder decides from
    * the receiver's type ([[it.evadid.vm.conversion.neutral.NeutralExpression.Index]]).
    */
  val normalizing: LayerRewrites[PythonModule[Parsed], PythonModule[Normalized]] =
    LayerRewrites(Vector.empty, NormalizePython, Vector(ProgramPattern(RemoveMainGuard), ProgramPattern(PrintToErrorStream)))

  /** The Adjusted layer. */
  val adjusting: LayerRewrites[PythonModule[Normalized], PythonModule[Adjusted]] = LayerRewrites(Vector.empty, AdjustPythonUnsupported, Vector.empty)

  private val intrinsics = ReadIntrinsicCalls(AppLanguage.Python)

  override val patterns: Vector[LayerPatterns] =
    Vector(normalizing.patterns, adjusting.patterns, LayerPatterns(PipelineLayer.LanguageIndependent, Vector(intrinsics.info)))

  override val normalize: SyncPipeline[SourceProgram[PythonModule[Parsed]], SourceProgram[PythonModule[Normalized]]] = normalizing.step

  override val adjust: SyncPipeline[SourceProgram[PythonModule[Normalized]], SourceProgram[PythonModule[Adjusted]]] = adjusting.step

  override val lower: SyncPipeline[SourceProgram[PythonModule[Adjusted]], NeutralProgram] =
    step("python-lowering", PipelineLayer.LanguageIndependent, "Translate Python to the shared form", "Python in die gemeinsame Form übersetzen")(
      (read: SourceProgram[PythonModule[Adjusted]]) => PythonToNeutral(read.texts, read.program))
      .andThen(step("python-member-visibility", PipelineLayer.LanguageIndependent, "Read member visibility from Python names",
        "Sichtbarkeit von Membern aus Python-Namen lesen")(PythonMemberVisibility(_)))
      .andThen(pattern(PipelineLayer.LanguageIndependent)(intrinsics))
}
