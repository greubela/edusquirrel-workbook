package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.state.ProgrammingStateBeExpression
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.javacode.{JavaStatementsWriter, JavaWriter}
import it.evadid.vm.conversion.pythoncode.PythonWriter
import it.evadid.vm.conversion.snapcode.SnapWriter

/** What a written part of a program holds: one of its classes, keyed by the class's name in the program (the key of
  * [[it.evadid.vm.conversion.project.ArchiveLayout.classOverrides]], whichever spelling is written), its global code,
  * or its unused code (the `unused_code` functions, [[it.evadid.vm.BeProgram.isUnusedCode]]) when written apart
  * ([[LanguageWriter.writeWithUnusedCodeApart]]).
  */
enum PartRole {
  case ClassDefinition(name: BeEntityName)
  case GlobalCode
  case UnusedCode
}

/** One part of a written program: its role, the name its text spells (states key their texts by it), the file stem a
  * module of it alone takes, and its text without the imports the program shares.
  */
final case class WrittenPart(role: PartRole, spelled: BeEntityName, fileStem: String, text: String)

/** A program as one writer writes it, its parts in program order. A writer whose module places its classes among the
  * global code (Python's) gives where: `classesAt` holds the offset in the global code's text of each class written
  * there, by its spelled name.
  */
final case class WrittenProgram(kind: SourceKind, imports: Option[String], parts: Vector[WrittenPart],
    classesAt: Map[BeEntityName, Int] = Map.empty) {
  def classes: Vector[WrittenPart] = parts.filter(_.role.isInstanceOf[PartRole.ClassDefinition])

  def globalCode: Option[WrittenPart] = parts.find(_.role == PartRole.GlobalCode)

  def unusedCode: Option[WrittenPart] = parts.find(_.role == PartRole.UnusedCode)

  def classNames: Vector[BeEntityName] = parts.collect { case WrittenPart(PartRole.ClassDefinition(name), _, _, _) => name }
}

/** Converter 3 for one source kind: one writer per kind, wrapping its language's printer (`BeToJava` for `.java` and
  * `.jsh`, `BeToPython`, `BeToSnap`). It first applies its [[patterns]], each an explicit step reporting what the
  * language cannot hold as the shared tree has it ([[WritingPattern]]), then writes the Normalized form, which reading
  * leaves as it is (the round-trip law of each writer's spec), and composes any selection of its parts into one module's
  * text ([[module]]); [[ProjectLayout]] decides the selection.
  */
trait LanguageWriter {
  def kind: SourceKind

  /** Whether parts may be written into separate modules; a Snap project holds the whole program. */
  def splittable: Boolean

  /** The step that writes this kind's text, the writer's last ([[written]]). */
  def stepInfo: PipelineStepInfo

  /** What the language cannot hold as the shared tree has it, changed before writing ([[WritingRewrite]]s, in the order
    * applied) or as the writer writes (which [[writePrepared]] reports).
    */
  private[conversion] def patterns: Vector[WritingPattern] = Vector.empty

  /** `program` with the [[WritingRewrite]]s among [[patterns]] applied, names spelled in `humanLanguage`; each is a
    * step reporting where it applied.
    */
  private[conversion] final def prepared(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, ProgrammingStateBeExpression] =
    WritingPattern.steps(patterns.collect { case rewrite: WritingRewrite => rewrite }, humanLanguage)

  /** A program the [[patterns]] were applied to as this writer's parts, names spelled in `humanLanguage`; with
    * `unusedCodeApart`, the program's unused code is a part of its own ([[PartRole.UnusedCode]]) that a module of it
    * alone holds (Java's class `UnusedCode`, Python's module `unused_code`), and that reading such a module gives back
    * ([[it.evadid.vm.conversion.project.ModuleId.holdsUnusedCode]]). A writer whose module holds the whole program
    * (Snap's detached scripts) keeps it in place. The result reports the changes the writer made as it wrote
    * ([[WritingPattern.applied]]).
    *
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for programs without a form in this kind
    */
  protected def writePrepared(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean): StepResult[WrittenProgram]

  /** [[prepared]], then the writing steps, ending with [[stepInfo]]: one step, unless the writer writes through an
    * earlier layer (Snap's document).
    */
  private[conversion] def written(humanLanguage: HumanLanguage, unusedCodeApart: Boolean = false): SyncPipeline[ProgrammingStateBeExpression, WrittenProgram] =
    prepared(humanLanguage).andThen(Pipeline.syncFromFunction(stepInfo)((program: ProgrammingStateBeExpression) =>
      writePrepared(program, humanLanguage, unusedCodeApart)))

  /** `program` as this writer's parts ([[written]]), names spelled in `humanLanguage`.
    *
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for programs without a form in this kind
    */
  final def write(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram =
    written(humanLanguage)(program).orThrow

  /** [[write]], with the program's unused code as a part of its own (see [[writePrepared]]). */
  final def writeWithUnusedCodeApart(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram =
    written(humanLanguage, unusedCodeApart = true)(program).orThrow

  /** The text of one module holding `parts` of `written` (with the imports they need). */
  def module(written: WrittenProgram, parts: Vector[WrittenPart]): String

  /** The whole program as one module. */
  final def whole(written: WrittenProgram): String = module(written, written.parts)
}

object LanguageWriter {
  val all: Vector[LanguageWriter] = Vector(JavaWriter, JavaStatementsWriter,
    PythonWriter, SnapWriter, it.evadid.vm.conversion.arduinocode.ArduinoWriter)

  def forKind(kind: SourceKind): Option[LanguageWriter] = all.find(_.kind == kind)

  /** The writer of a whole program in `language`: Java's compilation units, Python's modules, Snap's projects, Arduino C's sketches. */
  def forLanguage(language: AppLanguage.ProgrammingLanguage): Option[LanguageWriter] =
    all.find(_.kind.language == language)
}
