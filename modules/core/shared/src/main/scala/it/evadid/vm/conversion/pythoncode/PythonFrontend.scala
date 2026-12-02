package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.SyncPipeline
import it.evadid.vm.conversion.layer.PipelineSteps.{onProgram, pattern, phase, step}
import it.evadid.vm.conversion.project.{RawModule, SourceKind}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.{SourceProgram, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.NeutralProgram

/** Python's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.LanguageFrontend]]): one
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

  /** Each module is a Python module: classes, functions and module code. */
  override val kind: SourceKind = SourceKind.PythonModule
  override val kinds: Set[SourceKind] = Set(kind)

  /** The modules with their verbatim library definitions blanked, keeping offsets and lines: they are their
    * dependencies', not the program's.
    */
  val libraryCode: SyncPipeline[Vector[RawModule], Vector[RawModule]] =
    step("python-library-code", "Leave out the library code", "Bibliothekscode auslassen")(_.map(module => module.copy(text = PythonLibraryCode.masked(module.text))))

  /** Every module is read, one module of global code each; unreadable lines stay as nodes. The texts are the masked ones. */
  override val parse: SyncPipeline[Vector[RawModule], SourceProgram[PythonModule[Parsed]]] = libraryCode.andThen(step("python-syntax", "Read Python", "Python lesen") {
    (masked: Vector[RawModule]) => SourceProgram(masked.map(module => module.id -> module.text).toMap, Program(globalCode =
      masked.map(module => PythonProgramParser.parseModuleStep((module.id, module.text)).toOption.getOrElse(throw IllegalStateException("Reading Python failed.")))))
  })

  override val normalize: SyncPipeline[SourceProgram[PythonModule[Parsed]], SourceProgram[PythonModule[Normalized]]] =
    PythonSourcePatterns.all.map(onProgram[PythonModule[Normalized]]).foldLeft(phase(NormalizePython))(_.andThen(_))

  override val adjust: SyncPipeline[SourceProgram[PythonModule[Normalized]], SourceProgram[PythonModule[Adjusted]]] =
    phase(AdjustPythonUnsupported)

  override val lower: SyncPipeline[SourceProgram[PythonModule[Adjusted]], NeutralProgram] =
    step("python-lowering", "Translate Python to the shared form", "Python in die gemeinsame Form übersetzen")(
      (read: SourceProgram[PythonModule[Adjusted]]) => PythonToNeutral(read.texts, read.program))
      .andThen(step("python-member-visibility", "Read member visibility from Python names",
        "Sichtbarkeit von Membern aus Python-Namen lesen")(PythonMemberVisibility(_)))
      .andThen(pattern(ReadIntrinsicCalls(AppLanguage.Python)))
}
