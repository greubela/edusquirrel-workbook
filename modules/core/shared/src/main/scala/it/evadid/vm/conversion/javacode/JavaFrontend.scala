package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.conversion.layer.PipelineSteps.{onProgram, pattern, phase, step}
import it.evadid.vm.conversion.project.{RawModule, SourceKind}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.{SourceProgram, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.vm.conversion.layer.AppliedPattern

/** Java's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.LanguageFrontend]]): one
  * compilation unit (the whole text) per program.
  *
  *  - Normalized: [[NormalizeJava]], then classes' starts and static members as global code
  *    ([[MoveMainMethodsToGlobalCode]]). Text comparisons keep Java's spelling (`equals`, `isEmpty`), which its writer writes.
  *  - Adjusted: text comparisons as the shared operators ([[TextComparisonsToOperators]]), then [[AdjustJavaUnsupported]].
  *  - Lowered: [[JavaToNeutral]], then Java's spellings of built-ins ([[ReadIntrinsicCalls]]).
  */
object JavaFrontend extends TextFrontend {
  type Node[P] = JavaCompilationUnit[P]

  override val language: ProgrammingLanguage = AppLanguage.Java

  /** A single text is a compilation unit: package, imports and classes. */
  override val kind: SourceKind = SourceKind.JavaCompilationUnit

  /** Compilation units (`.java`), and loose statements (`.jsh`), which are global code. */
  override val kinds: Set[SourceKind] = Set(SourceKind.JavaCompilationUnit, SourceKind.JavaStatements)

  /** Every module is read, one tree each; unreadable statements stay as nodes. Loose statements, of a `.jsh` module or
    * beside classes, are the program's startup code ([[JavaToNeutral]]); the global code layer is what moving a start
    * out of its class gives ([[MoveMainMethodsToGlobalCode]]).
    */
  override val parse: SyncPipeline[Vector[RawModule], SourceProgram[JavaCompilationUnit[Parsed]]] = step("java-syntax", "Read Java", "Java lesen") {
    modules => SourceProgram(modules.map(module => module.id -> module.text).toMap, Program(classDefinitions =
      modules.map(module => JavaProgramParser.parseModuleStep((module.id, module.text)).toOption.getOrElse(throw IllegalStateException("Reading Java failed.")))))
  }

  private val globalCode: SyncPipeline[SourceProgram[JavaCompilationUnit[Normalized]], SourceProgram[JavaCompilationUnit[Normalized]]] =
    Pipeline.syncFromFunction(PipelineStepInfo("java-move-main-methods-to-global-code", "Move main methods to global code",
      "main-Methoden in globalen Code verschieben"))((read: SourceProgram[JavaCompilationUnit[Normalized]]) =>
      AppliedPattern.applied(MoveMainMethodsToGlobalCode[Normalized](read.texts), read.program) match {
        case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(read.copy(program = program), replaced)
        case failed: StepResult.Failed => failed
      })

  override val normalize: SyncPipeline[SourceProgram[JavaCompilationUnit[Parsed]], SourceProgram[JavaCompilationUnit[Normalized]]] =
    phase(NormalizeJava).andThen(globalCode)

  override val adjust: SyncPipeline[SourceProgram[JavaCompilationUnit[Normalized]], SourceProgram[JavaCompilationUnit[Adjusted]]] =
    onProgram(TextComparisonsToOperators).andThen(phase(AdjustJavaUnsupported))

  override val lower: SyncPipeline[SourceProgram[JavaCompilationUnit[Adjusted]], NeutralProgram] =
    step("java-lowering", "Translate Java to the shared form", "Java in die gemeinsame Form übersetzen")(
      (read: SourceProgram[JavaCompilationUnit[Adjusted]]) => JavaToNeutral(read.texts, read.program))
      .andThen(pattern(ReadIntrinsicCalls(AppLanguage.Java)))
}
