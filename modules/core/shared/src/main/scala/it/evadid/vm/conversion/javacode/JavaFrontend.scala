package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.{LayerPatterns, LayerRewrites, Pipeline, PipelineDiagnostic, PipelineDiagnosticKind, PipelineLayer, PipelineMessage,
  PipelineStepInfo, ProgramPattern, StepResult, SyncPipeline}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.project.{RawModule, SourceKind}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.{SourceProgram, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.NeutralProgram

/** Java's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.LanguageFrontend]]): one
  * compilation unit (the whole text) per program. Each layer's patterns are one ordered list ([[normalizing]],
  * [[adjusting]]; all of them: [[patterns]]).
  *
  *  - Normalized: [[NormalizeJava]], then classes' starts and static members as global code
  *    ([[MoveMainMethodsToGlobalCode]]). Text comparisons keep Java's spelling (`equals`, `isEmpty`), which its writer writes.
  *  - Adjusted: text comparisons as the shared operators ([[TextComparisonsToOperators]]), then [[AdjustJavaUnsupported]].
  *  - Lowered: [[JavaToNeutral]], then Java's spellings of built-ins ([[ReadIntrinsicCalls]]).
  */
private[conversion] object JavaFrontend extends TextFrontend {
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
  override val parse: SyncPipeline[Vector[RawModule], SourceProgram[JavaCompilationUnit[Parsed]]] =
    step("java-syntax", PipelineLayer.Parsed, "Read Java", "Java lesen") { modules =>
      val (unused, units) = modules.partition(_.id.holdsUnusedCode)
      def parsed(modules: Vector[RawModule]) = modules.map(module =>
        JavaProgramParser.parseModuleStep((module.id, module.text)).toOption.getOrElse(throw IllegalStateException("Reading Java failed.")))
      SourceProgram(modules.map(module => module.id -> module.text).toMap, Program(classDefinitions = parsed(units), unusedCode = parsed(unused)))
    }

  /** The Normalized layer, in order. */
  val normalizing: LayerRewrites[JavaCompilationUnit[Parsed], JavaCompilationUnit[Normalized]] = LayerRewrites(Vector.empty, NormalizeJava,
    Vector(ProgramPattern(MoveMainMethodsToGlobalCode.info, MoveMainMethodsToGlobalCode[Normalized](_))))

  /** The Adjusted layer, in order. */
  val adjusting: LayerRewrites[JavaCompilationUnit[Normalized], JavaCompilationUnit[Adjusted]] =
    LayerRewrites(Vector(ProgramPattern(TextComparisonsToOperators)), AdjustJavaUnsupported, Vector.empty)

  private val intrinsics = ReadIntrinsicCalls(AppLanguage.Java)

  override val patterns: Vector[LayerPatterns] =
    Vector(normalizing.patterns, adjusting.patterns, LayerPatterns(PipelineLayer.LanguageIndependent, Vector(intrinsics.info)))

  override val normalize: SyncPipeline[SourceProgram[JavaCompilationUnit[Parsed]], SourceProgram[JavaCompilationUnit[Normalized]]] = normalizing.step

  override val adjust: SyncPipeline[SourceProgram[JavaCompilationUnit[Normalized]], SourceProgram[JavaCompilationUnit[Adjusted]]] = adjusting.step

  /** Translating to the shared form reports what Java's integer types lose there ([[integerWidths]]). */
  override val lower: SyncPipeline[SourceProgram[JavaCompilationUnit[Adjusted]], NeutralProgram] =
    Pipeline.syncFromFunction(PipelineStepInfo("java-lowering", PipelineLayer.LanguageIndependent, "Translate Java to the shared form",
      "Java in die gemeinsame Form übersetzen"))((read: SourceProgram[JavaCompilationUnit[Adjusted]]) =>
      StepResult.Succeeded(JavaToNeutral(read.texts, read.program), integerWidths(read.program).toVector))
      .andThen(pattern(PipelineLayer.LanguageIndependent)(intrinsics))

  /** The shared numeric type has no fixed width: when the program declares a variable of `byte`, `short`, `int` or
    * `long` (a `for` loop's counter does not count), the overflow of Java's fixed-width integers is not preserved, a
    * loss of reading Java, reported once.
    */
  private def integerWidths(program: Program[JavaCompilationUnit[Adjusted]]): Option[PipelineDiagnostic] = {
    val nodes = program.subtree.toVector
    val counters = nodes.collect { case loop: JavaFor[?] => loop.init }.flatten
    Option.when(nodes.exists {
      case declaration: JavaVariableDeclaration[?] => JavaNumericWidths.isIntegral(declaration.javaType) && !counters.exists(_ eq declaration)
      case _ => false
    })(PipelineDiagnostic(PipelineMessage("Java integer types stay whole numbers, but their fixed-width overflow is not preserved.",
      "Javas Ganzzahltypen bleiben ganze Zahlen, ihr Überlauf fester Breite bleibt aber nicht erhalten."), kind = PipelineDiagnosticKind.Loss))
  }
}
