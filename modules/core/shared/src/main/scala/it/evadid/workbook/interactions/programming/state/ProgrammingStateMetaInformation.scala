package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import upickle.default.*

/** Snap's meta information ([[SnapStateMetaInformation]]), persisted under its `$type` tag. Java and Python states have
  * none: their text is their central form (see `docs/programming-conversions.md`).
  */
sealed trait ProgrammingStateMetaInformation derives ReadWriter {
  def forLanguage: ProgrammingLanguage
  /** The libraries the program uses or may use: configured by an exercise, kept by edits. */
  def availableDependencies: Set[BeDependency]
}

/** Snap keeps every variable as a project variable and has no types or visibility; this keeps each variable's place and
  * type, and each custom block's types, by Snap name, and the visibility of classes other than package-private and of
  * members other than public, by [[it.evadid.vm.code.defining.BeVisibility.memberKey]] and `classKey`. A project's
  * header holds it, the single source of truth.
  */
@upickle.implicits.key("SnapStateMetaInformation")
final case class SnapStateMetaInformation(availableDependencies: Set[BeDependency],
    variables: Map[String, VariableConfig] = Map.empty, functions: Map[String, FunctionConfig] = Map.empty,
    visibilities: Map[String, it.evadid.vm.code.defining.BeVisibility] = Map.empty)
    extends ProgrammingStateMetaInformation derives ReadWriter {
  def forLanguage: ProgrammingLanguage = SnapLanguage
}

/** A variable's name, type and place. */
final case class VariableConfig(name: BeEntityName, associatedType: BeDataType, position: VariablePosition) derives ReadWriter

/** Where a variable lives. */
enum VariablePosition derives ReadWriter {
  /** A program variable: a Python module variable, a static field of a module `Main`. */
  @upickle.implicits.key("Program") case Program
  /** A local of `function`, e.g. of `main`. */
  @upickle.implicits.key("LocalOf") case LocalOf(function: BeEntityName)
  /** A static field of the class `owner`, e.g. `Main.count`. */
  @upickle.implicits.key("StaticOf") case StaticOf(owner: BeEntityName)
}

/** A function's types: parameters and own variables by name, and its result. */
final case class FunctionConfig(parameters: Map[String, BeDataType], result: Option[BeDataType],
    variables: Map[String, BeDataType] = Map.empty) derives ReadWriter
