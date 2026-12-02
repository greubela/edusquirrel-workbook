package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.pipeline.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.pipeline.PipelineSteps.{onProgram, pattern, phase, step}
import it.evadid.vm.conversion.project.{ModuleId, SourceKind}
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.pipeline.layer.{SourceProgram, TextFrontend}
import it.evadid.vm.pipeline.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.vm.pipeline.patterns.AppliedPattern

/** Java's reading up to the language-independent layer ([[it.evadid.vm.pipeline.layer.LanguageFrontend]]): one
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

  /** The module a text is read as: one compilation unit. */
  val module: ModuleId = ModuleId.forKind(SourceKind.JavaCompilationUnit)

  /** Every text is read; unreadable statements stay as nodes. */
  override val parse: SyncPipeline[String, SourceProgram[JavaCompilationUnit[Parsed]]] = step("java-syntax", "Read Java", "Java lesen") { text =>
    SourceProgram(text, Program(AppLanguage.Java, classDefinitions = Vector(JavaProgramParser.parseModuleStep((module, text))
      .toOption.getOrElse(throw IllegalStateException("Reading Java failed.")))))
  }

  private val globalCode: SyncPipeline[SourceProgram[JavaCompilationUnit[Normalized]], SourceProgram[JavaCompilationUnit[Normalized]]] =
    Pipeline.syncFromFunction(PipelineStepInfo("java-move-main-methods-to-global-code", "Move main methods to global code",
      "main-Methoden in globalen Code verschieben"))((read: SourceProgram[JavaCompilationUnit[Normalized]]) =>
      AppliedPattern.applied(MoveMainMethodsToGlobalCode[Normalized](Vector(read.source)), read.program) match {
        case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(read.copy(program = program), replaced)
        case failed: StepResult.Failed => failed
      })

  override val normalize: SyncPipeline[SourceProgram[JavaCompilationUnit[Parsed]], SourceProgram[JavaCompilationUnit[Normalized]]] =
    phase(NormalizeJava).andThen(globalCode)

  override val adjust: SyncPipeline[SourceProgram[JavaCompilationUnit[Normalized]], SourceProgram[JavaCompilationUnit[Adjusted]]] =
    onProgram(TextComparisonsToOperators).andThen(phase(AdjustJavaUnsupported))

  override val lower: SyncPipeline[SourceProgram[JavaCompilationUnit[Adjusted]], NeutralProgram] =
    step("java-lowering", "Translate Java to the shared form", "Java in die gemeinsame Form übersetzen")(
      (read: SourceProgram[JavaCompilationUnit[Adjusted]]) => JavaToNeutral(read.source, read.program))
      .andThen(pattern(ReadIntrinsicCalls(AppLanguage.Java)))
}
