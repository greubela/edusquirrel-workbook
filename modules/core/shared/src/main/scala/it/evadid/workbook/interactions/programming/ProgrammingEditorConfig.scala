package it.evadid.workbook.interactions.programming

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given

import upickle.default.ReadWriter

/** Language-neutral capabilities; variables and function creation also determine drag-and-drop controls. */
enum ProgramStructure derives ReadWriter {
  @upickle.implicits.key("Conditional") case Conditional
  @upickle.implicits.key("Repeat") case Repeat
  @upickle.implicits.key("WhileLoop") case WhileLoop
  @upickle.implicits.key("ForLoop") case ForLoop
  @upickle.implicits.key("ForEachLoop") case ForEachLoop
  @upickle.implicits.key("Variables") case Variables
  @upickle.implicits.key("Functions") case Functions
  @upickle.implicits.key("Classes") case Classes
  @upickle.implicits.key("Return") case Return
  @upickle.implicits.key("Operators") case Operators
  @upickle.implicits.key("Collections") case Collections
}

/** Shared exercise rules. Text editors keep every draft; the palette offers these capabilities and a grader checks them.
  * `groupedPalette` only presents them: the block palette shows its blocks in Snap's categories instead of one list.
  * `projectUpload` and `projectDownload` offer importing a project into the answer and downloading the answer, below
  * the exercise's preview and in Eva's console; a teacher can ban either. `allowedChanges` says which parts of the
  * starting program students may change.
  */
final case class ProgrammingEditorConfig(
    allowedLanguages: Seq[ProgrammingLanguage] = Seq(SnapLanguage, Python, Java),
    allowedDependencies: Seq[BeDependency] = Seq(KnownDependencies.turtle, KnownDependencies.system),
    allowedStructures: Set[ProgramStructure] = ProgramStructure.values.toSet,
    maxCommandUsage: MaxCommandUsage = MaxCommandUsage.noBounds,
    allowedCommands: Option[Set[BeCallableReference]] = None,
    readOnly: Boolean = false,
    groupedPalette: Boolean = false,
    projectUpload: Boolean = true,
    projectDownload: Boolean = true,
    allowedChanges: AllowedChanges = AllowedChanges.Everything
) derives ReadWriter {
  require(allowedLanguages.nonEmpty && allowedLanguages.distinct.size == allowedLanguages.size,
    "An exercise needs distinct editor languages.")
  require(allowedDependencies.map(_.structureName).distinct.size == allowedDependencies.size,
    "An exercise's dependency names must be distinct.")

  /** Library methods available for native block construction, in dependency/declaration order. */
  def availableFunctions: Seq[BeDefineFunction] = allowedDependencies.flatMap(ProgrammingEditorConfig.functions)
    .distinctBy(BeCallableReference.of).filter(definition => allowedCommands.forall(_(BeCallableReference.of(definition))))
}

object ProgrammingEditorConfig {
  private[programming] def functions(dependency: BeDependency): Seq[BeDefineFunction] =
    dependency.definedFunctions ++ dependency.definedClasses.flatMap(_.methods)

  val allLibraries: ProgrammingEditorConfig = ProgrammingEditorConfig(
    allowedDependencies = KnownDependencies.libraries.toSeq.sortBy(_.structureName.universalInterpretation()))
  val java: ProgrammingEditorConfig = allLibraries.copy(allowedLanguages = Seq(Java))

  val beginnerTurtle: ProgrammingEditorConfig = ProgrammingEditorConfig(
    allowedStructures = Set(ProgramStructure.Repeat),
    allowedCommands = Some(Set("forward", "right", "goto", "setheading", "clear", "penup", "pendown")
      .map(BeCallableReference.turtle)))

  val embroidery: ProgrammingEditorConfig = ProgrammingEditorConfig(
    allowedDependencies = Seq(KnownDependencies.turtle),
    allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Conditional, ProgramStructure.WhileLoop,
      ProgramStructure.ForLoop, ProgramStructure.Return))
}
