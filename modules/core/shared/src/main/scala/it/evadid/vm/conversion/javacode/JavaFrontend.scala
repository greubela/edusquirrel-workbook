package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.cfamily.CFamilyTokens
import it.evadid.vm.conversion.ReadLanguageProfile
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.ParsedReading
import it.evadid.vm.conversion.layer.{LayerPatterns, LayerRewrites, Pipeline, PipelineLayer, PipelineResult, PipelineStepInfo, PipelineSteps, ProgramPattern, SyncPipeline}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.project.{TextBasedProgramModule, SourceKind}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.{SourceProgram, SourceSpan, SourceToken, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.{ErrorClasses, NeutralProgram}

/** Java's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.TextFrontend]]): one
  * compilation unit (the whole text) per module. Each layer's patterns are one ordered list ([[normalizing]],
  * [[adjusting]]; all of them: [[patterns]]).
  *
  *  - Normalized: [[NormalizeJava]], then methods declared inside methods as methods of their own ([[LiftNestedMethods]]), private members of nested classes opened ([[PrivateMembersOfNestedClassesOpened]]),
  *    both module by module ([[local]]), then classes' starts and static members as global code
  *    ([[MoveMainMethodsToGlobalCode]], which needs the names of the other modules' classes with a start). Text
  *    comparisons keep Java's spelling (`equals`, `isEmpty`), which its writer writes.
  *  - Adjusted: loops over `split("")` as loops over a text's characters ([[LoopsOverCharacters]]), text
  *    comparisons as the shared operators ([[TextComparisonsToOperators]]), `for` loops that do not
  *    count reported as the while loops they are read as ([[NonCountingForToWhile]]), then [[AdjustJavaUnsupported]]
  *    (loose methods of all modules share one namespace) and character literals reported as the texts they are read as
  *    ([[CharacterLiteralsToTexts]]).
  *  - Lowered: [[JavaToNeutral]] module by module with the whole program's facts, the modules joined (global scripts
  *    numbered across modules), then errors by their kinds' classes ([[ErrorClasses]]) and Java's spellings of built-ins ([[ReadIntrinsicCalls]]); see [[resolving]].
  */
private[conversion] object JavaFrontend extends TextFrontend {
  type Node[P] = JavaCompilationUnit[P]

  override val profile: ReadLanguageProfile = JavaProfile

  /** A single text is a compilation unit: package, imports and classes. */
  override val kind: SourceKind = SourceKind.JavaCompilationUnit

  /** Compilation units (`.java`), and loose statements (`.jsh`), which are global code. */
  override val kinds: Set[SourceKind] = Set(SourceKind.JavaCompilationUnit, SourceKind.JavaStatements)

  /** Every module is read, one tree each; unreadable statements stay as nodes. Loose statements, of a `.jsh` module or
    * beside classes, are the program's startup code ([[JavaToNeutral]]); the global code layer is what moving a start
    * out of its class gives ([[MoveMainMethodsToGlobalCode]]).
    */
  override val parse: SyncPipeline[Vector[TextBasedProgramModule], SourceProgram[JavaCompilationUnit[Parsed]]] =
    step("java-syntax", PipelineLayer.Parsed)(JavaProgramParser.program(_)(units => Program(classDefinitions = units)))

  override val trees: ParsedReading[Node] = JavaParsedReading

  override def tokens(text: String): Vector[SourceToken] = CFamilyTokens.scan(text)._1

  override def laidOut(text: String, tree: JavaCompilationUnit[Parsed], within: Option[SourceSpan]): Option[String] =
    Some(JavaLayout.formatted(text, tree, within))

  /** The normalizing patterns a module applies on its own, in order. */
  private val localNormalizing: Vector[ProgramPattern[JavaCompilationUnit[Normalized]]] =
    Vector(ProgramPattern(RedundantParenthesesLeftOut), ProgramPattern(ThrowsClausesLeftOut), ProgramPattern(LiftNestedMethods[Normalized]()),
      ProgramPattern(PrivateMembersOfNestedClassesOpened))

  /** The Normalized layer of a whole read program, in order. */
  val normalizing: LayerRewrites[JavaCompilationUnit[Parsed], JavaCompilationUnit[Normalized]] = LayerRewrites(Vector.empty, NormalizeJava,
    localNormalizing :+ ProgramPattern(MoveMainMethodsToGlobalCode[Normalized]()))

  /** The Adjusted layer of a module, given what is `elsewhere` in its program, in order. */
  private def adjustingWith(elsewhere: Elsewhere): LayerRewrites[JavaCompilationUnit[Normalized], JavaCompilationUnit[Adjusted]] =
    LayerRewrites(Vector(ProgramPattern(LoopsOverCharacters(elsewhere.textMethods)), ProgramPattern(TextComparisonsToOperators(elsewhere.textMethods)), ProgramPattern(NonCountingForToWhile)),
      if elsewhere.looseMethods.isEmpty then AdjustJavaUnsupported else new AdjustJavaUnsupported(elsewhere.looseMethods),
      Vector(ProgramPattern(CharacterLiteralsToTexts)))

  /** The Adjusted layer, in order. */
  val adjusting: LayerRewrites[JavaCompilationUnit[Normalized], JavaCompilationUnit[Adjusted]] = adjustingWith(Elsewhere())

  private val errors = ErrorClasses(AppLanguage.Java)

  private val intrinsics = ReadIntrinsicCalls(AppLanguage.Java)

  override val patterns: Vector[LayerPatterns] =
    Vector(normalizing.patterns, adjusting.patterns, LayerPatterns(PipelineLayer.LanguageIndependent, Vector(errors.info, intrinsics.info)))

  override val normalize: SyncPipeline[SourceProgram[JavaCompilationUnit[Parsed]], SourceProgram[JavaCompilationUnit[Normalized]]] = normalizing.step

  type LocalPhase = Normalized

  /** A module's own steps: [[NormalizeJava]] and lifting nested methods; moving starts out of their classes waits for the
    * names of the other modules' classes with a start.
    */
  override val local: SyncPipeline[SourceProgram[JavaCompilationUnit[Parsed]], SourceProgram[JavaCompilationUnit[Normalized]]] =
    LayerRewrites(Vector.empty, NormalizeJava, localNormalizing).step

  /** What a module's Normalized and Adjusted layers need of the program's other modules: the names of their classes with
    * a start (`entries`, [[MoveMainMethodsToGlobalCode]]), their methods outside classes (`looseMethods`,
    * [[AdjustJavaUnsupported]]) and the methods of texts their classes define themselves (`textMethods`,
    * [[JavaTextMethods]]).
    */
  private[conversion] final case class Elsewhere(entries: Set[String] = Set.empty, looseMethods: Set[(String, Int)] = Set.empty,
      textMethods: Set[(String, Int)] = Set.empty)

  /** A module's rest of the Normalized layer and its Adjusted layer, given what is `elsewhere`. */
  private def inProgram(elsewhere: Elsewhere): SyncPipeline[SourceProgram[JavaCompilationUnit[Normalized]], SourceProgram[JavaCompilationUnit[Adjusted]]] =
    PipelineSteps.onProgram(PipelineLayer.Normalized)(ProgramPattern(
      MoveMainMethodsToGlobalCode[Normalized](elsewhere.entries))).andThen(adjustingWith(elsewhere).step)

  /** [[inProgram]] of each module, kept per module text and what is elsewhere. */
  private val adjustedInProgram: SyncPipeline[(SourceProgram[JavaCompilationUnit[Normalized]], Elsewhere), SourceProgram[JavaCompilationUnit[Adjusted]]] =
    new SyncPipeline[(SourceProgram[JavaCompilationUnit[Normalized]], Elsewhere), SourceProgram[JavaCompilationUnit[Adjusted]]] {
      override val steps: Vector[PipelineStepInfo] = inProgram(Elsewhere()).steps

      override def apply(input: (SourceProgram[JavaCompilationUnit[Normalized]], Elsewhere)): PipelineResult[SourceProgram[JavaCompilationUnit[Adjusted]]] =
        inProgram(input._2)(input._1)
    }.cachedBy((read, elsewhere) => (read.texts, elsewhere), Some(128))

  /** A module lowered with the whole program's facts ([[JavaToNeutral.module]]), kept per module text, what is elsewhere
    * and the facts.
    */
  private val lowering: SyncPipeline[(SourceProgram[JavaCompilationUnit[Adjusted]], Elsewhere, JavaProgramFacts), JavaModulePart] =
    step("java-lowering", PipelineLayer.LanguageIndependent) {
      (input: (SourceProgram[JavaCompilationUnit[Adjusted]], Elsewhere, JavaProgramFacts)) => JavaToNeutral.module(input._1.texts, input._1.program, input._3)
    }.cachedBy((read, elsewhere, facts) => (read.texts, elsewhere, facts), Some(128))

  /** The whole program's neutral program from its modules' parts ([[JavaToNeutral.joined]]): global scripts numbered and
    * their shared namespace checked across modules.
    */
  private val joining: SyncPipeline[Vector[JavaModulePart], NeutralProgram] =
    step("java-join-modules", PipelineLayer.LanguageIndependent)(
      JavaToNeutral.joined)

  /** The modules of a program lowered one by one, each with what the program's other modules tell: its start moved and
    * its Adjusted layer, with the names of the other modules' classes with a start and their loose methods; then lowered
    * with the facts of all modules' declarations ([[JavaProgramFacts]]). Each module's result is kept per module text and
    * these facts, so editing a method's body reads only its module again.
    */
  val inProgram: SyncPipeline[Vector[SourceProgram[JavaCompilationUnit[Normalized]]], Vector[JavaModulePart]] =
    new SyncPipeline[Vector[SourceProgram[JavaCompilationUnit[Normalized]]], Vector[JavaModulePart]] {
      private val adjusted = Pipeline.each(adjustedInProgram)
      private val lowered = Pipeline.each(lowering)
      override val steps: Vector[PipelineStepInfo] = adjusted.steps ++ lowered.steps

      override def apply(modules: Vector[SourceProgram[JavaCompilationUnit[Normalized]]]): PipelineResult[Vector[JavaModulePart]] = {
        val entries = modules.map(read => MoveMainMethodsToGlobalCode.entryNames(read.program))
        val loose = modules.map(read => JavaUnsupported.looseMethods(read.program))
        val textMethods = modules.map(read => JavaTextMethods.defined(read.program))

        def others[T](told: Vector[Iterable[T]], index: Int): Set[T] = told.patch(index, Nil, 1).flatten.toSet

        val elsewhere = modules.indices.map(index => Elsewhere(others(entries, index), others(loose, index), others(textMethods, index))).toVector
        Pipeline.continue(adjusted(modules.zip(elsewhere))) { reads =>
          val facts = reads.map(read => JavaProgramFacts.of(read.program)).foldLeft(JavaProgramFacts.empty)(_ ++ _)
          lowered(reads.lazyZip(elsewhere).map((read, around) => (read, around, facts)))
        }
      }
    }

  /** The whole-program stage: the modules lowered with what the others tell ([[inProgram]]), the parts joined, then
    * Java's spellings of built-ins, which the program's own definitions in all its modules hide.
    */
  override val resolving: SyncPipeline[Vector[SourceProgram[JavaCompilationUnit[Normalized]]], NeutralProgram] =
    inProgram.andThen(joining).andThen(pattern(PipelineLayer.LanguageIndependent)(errors)).andThen(pattern(PipelineLayer.LanguageIndependent)(intrinsics))
}
