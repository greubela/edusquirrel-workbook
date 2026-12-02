package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.pipeline.SyncPipeline
import it.evadid.vm.pipeline.PipelineSteps.{onProgram, pattern, phase, step}
import it.evadid.vm.conversion.project.{ModuleId, SourceKind}
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.pipeline.layer.{SourceProgram, TextFrontend}
import it.evadid.vm.pipeline.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.pipeline.neutral.NeutralProgram

/** Python's reading up to the language-independent layer ([[it.evadid.vm.pipeline.layer.LanguageFrontend]]): one
  * module of global code per program, read with its verbatim library definitions blanked ([[PythonLibraryCode]]).
  *
  *  - Normalized: [[NormalizePython]], then Python's own patterns ([[PythonSourcePatterns]]).
  *  - Adjusted: [[AdjustPythonUnsupported]].
  *  - Lowered: [[PythonToNeutral]], member names without their visibility prefix ([[PythonMemberVisibility]]), then
  *    Python's spellings of built-ins ([[ReadIntrinsicCalls]]).
  */
object PythonFrontend extends TextFrontend {
  type Node[P] = PythonModule[P]

  override val language: ProgrammingLanguage = AppLanguage.Python

  /** The module a text is read as: one Python module. */
  val module: ModuleId = ModuleId.forKind(SourceKind.PythonModule)

  /** A text with its verbatim library definitions blanked, keeping offsets and lines: they are their dependencies', not
    * the program's.
    */
  val libraryCode: SyncPipeline[String, String] =
    step("python-library-code", "Leave out the library code", "Bibliothekscode auslassen")(PythonLibraryCode.masked)

  /** Every text is read; unreadable lines stay as nodes. The source is the masked text. */
  override val parse: SyncPipeline[String, SourceProgram[PythonModule[Parsed]]] = libraryCode.andThen(step("python-syntax", "Read Python", "Python lesen") {
    (masked: String) => SourceProgram(masked, Program(AppLanguage.Python, globalCode = Vector(PythonProgramParser.parseModuleStep((module, masked))
      .toOption.getOrElse(throw IllegalStateException("Reading Python failed.")))))
  })

  override val normalize: SyncPipeline[SourceProgram[PythonModule[Parsed]], SourceProgram[PythonModule[Normalized]]] =
    PythonSourcePatterns.all.map(onProgram[PythonModule[Normalized]]).foldLeft(phase(NormalizePython))(_.andThen(_))

  override val adjust: SyncPipeline[SourceProgram[PythonModule[Normalized]], SourceProgram[PythonModule[Adjusted]]] =
    phase(AdjustPythonUnsupported)

  override val lower: SyncPipeline[SourceProgram[PythonModule[Adjusted]], NeutralProgram] =
    step("python-lowering", "Translate Python to the shared form", "Python in die gemeinsame Form übersetzen")(
      (read: SourceProgram[PythonModule[Adjusted]]) => PythonToNeutral(read.source, read.program))
      .andThen(step("python-member-visibility", "Read member visibility from Python names",
        "Sichtbarkeit von Membern aus Python-Namen lesen")(PythonMemberVisibility(_)))
      .andThen(pattern(ReadIntrinsicCalls(AppLanguage.Python)))
}
