package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.code.defining.BeReference
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineFunction, BeDependency}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.modules.SystemFunctionality

import it.evadid.vm.execution.ExecutionLimits
import upickle.default.ReadWriter
import upickle.implicits.key

/** Language-neutral capabilities; variables and function creation also determine drag-and-drop controls. */
enum ProgramStructure derives ReadWriter {
  @key("Conditional") case Conditional
  @key("Repeat") case Repeat
  @key("WhileLoop") case WhileLoop
  @key("ForLoop") case ForLoop
  @key("ForEachLoop") case ForEachLoop
  @key("Variables") case Variables
  @key("Functions") case Functions
  @key("Classes") case Classes
  @key("Return") case Return
  @key("Operators") case Operators
  @key("Collections") case Collections
}

/** Shared exercise rules. Text editors keep every draft; the palette offers these capabilities and a grader checks them.
  * `groupedPalette` only presents them: the block palette shows its blocks in Snap's categories instead of one list.
  * `projectUpload` and `projectDownload` offer importing a project into the answer and downloading the answer, below
  * the exercise's preview and in Eva's console; a teacher can ban either. `allowedChanges` says which parts of the
  * starting program students may change; with `keepGivenFunctions` an answer must also keep every other function of the
  * starting program (`main` aside), with the same number of parameters ([[AllowedChanges.givenIn]]). `newCommands` and
  * `newStructures` mark what the exercise introduces: the block palette labels the blocks they offer as new (a small,
  * quiet „neu“ beside the block); they allow nothing by themselves.
  * `debugSteps` is how many lines Eva's debugger records of a run at most
  * ([[it.evadid.vm.execution.ExecutionLimits.maxRecordedSteps]]).
  */
final case class ProgrammingEditorConfig(
    allowedLanguages: Seq[ProgrammingLanguage] = Seq(SnapLanguage, Python, Java),
    allowedDependencies: Seq[BeDependency] = Seq(KnownDependencies.turtle, KnownDependencies.system),
    allowedStructures: Set[ProgramStructure] = ProgramStructure.values.toSet,
    maxCommandUsage: MaxCommandUsage = MaxCommandUsage.noBounds,
    allowedCommands: Option[Set[BeReference.OfFunction]] = None,
    readOnly: Boolean = false,
    groupedPalette: Boolean = false,
    projectUpload: Boolean = true,
    projectDownload: Boolean = true,
    allowedChanges: AllowedChanges = AllowedChanges.Everything,
    keepGivenFunctions: Boolean = true,
    newCommands: Set[BeReference.OfFunction] = Set.empty,
    newStructures: Set[ProgramStructure] = Set.empty,
    debugSteps: Int = ExecutionLimits.defaultRecordedSteps
) derives ReadWriter {
  require(debugSteps > 0, "The debugger records at least one step.")
  require(allowedLanguages.nonEmpty && allowedLanguages.distinct.size == allowedLanguages.size,
    "An exercise needs distinct editor languages.")
  require(allowedDependencies.map(_.structureName).distinct.size == allowedDependencies.size,
    "An exercise's dependency names must be distinct.")

  /** Library methods available for native block construction, in dependency/declaration order. */
  def availableFunctions: Seq[BeDefineFunction] = allowedDependencies.flatMap(ProgrammingEditorConfig.functions)
    .distinctBy(_.signature.reference).filter(definition => allowedCommands.forall(_(definition.signature.reference)))
}

object ProgrammingEditorConfig {
  private[programming] def functions(dependency: BeDependency): Seq[BeDefineFunction] =
    dependency.definedFunctions ++ dependency.definedClasses.flatMap(_.methods)

  val allLibraries: ProgrammingEditorConfig = ProgrammingEditorConfig(
    allowedDependencies = KnownDependencies.libraries.toSeq.sortBy(_.structureName.universalInterpretation()))
  val java: ProgrammingEditorConfig = allLibraries.copy(allowedLanguages = Seq(Java))
  val python: ProgrammingEditorConfig = allLibraries.copy(allowedLanguages = Seq(Python))

  /** A robot task's programs: the robot library and console output. */
  val robot: ProgrammingEditorConfig = ProgrammingEditorConfig(allowedDependencies = Seq(KnownDependencies.robot, KnownDependencies.system))

  /** Output to the console (`print`, with or without ending the line; Snap's *say*), for `allowedCommands` of
    * exercises restricting commands: every workbook exercise offers it together with [[KnownDependencies.system]].
    * The error stream (Snap's *think*) stays out, so a small palette grows by one block only.
    */
  val consoleOutput: Set[BeReference.OfFunction] = SystemFunctionality.outputs.filterNot(_.toErrorStream)
    .map(output => SystemFunctionality.function(output.intrinsic, 1).reference).toSet

  val beginnerTurtle: ProgrammingEditorConfig = ProgrammingEditorConfig(
    allowedStructures = Set(ProgramStructure.Repeat),
    allowedCommands = Some(Set("forward", "right", "goto", "setheading", "clear", "penup", "pendown")
      .map(TurtleOperations.reference) ++ consoleOutput))

  val embroidery: ProgrammingEditorConfig = ProgrammingEditorConfig(
    allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
    allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Conditional, ProgramStructure.WhileLoop,
      ProgramStructure.ForLoop, ProgramStructure.Return))
}
