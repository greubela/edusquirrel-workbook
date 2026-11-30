package it.evadid.workbook.interactions.programming.state

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDependency, BeVisibility}
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import upickle.default.*

/** What a language state carries besides its text: what its language cannot show itself but a conversion needs, so
  * that variables, functions and classes keep their place (see `docs/programming-state-meta-information.md`). Raw text
  * gets its language's defaults; a state converted from a `BeExpression` gets what the expression's structure implies.
  * The `BeExpression` itself carries no meta information.
  */
sealed trait ProgrammingStateMetaInformation {
  def forLanguage: ProgrammingLanguage
  /** The libraries the program uses or may use: detected in its text, configured by an exercise, kept by edits. */
  def availableDependencies: Set[BeDependency]
}

object ProgrammingStateMetaInformation {
  given ReadWriter[ProgrammingStateMetaInformation] = ReadWriter.merge(
    summon[ReadWriter[JavaStateMetaInformation]], summon[ReadWriter[PythonStateMetaInformation]],
    summon[ReadWriter[SnapStateMetaInformation]])
}

/** @param mainIsModule `Main` holds module code (program variables and functions, `main` as the entry function) rather
  *                     than being a class of the program.
  */
@upickle.implicits.key("JavaStateMetaInformation")
final case class JavaStateMetaInformation(availableDependencies: Set[BeDependency], mainIsModule: Boolean)
    extends ProgrammingStateMetaInformation derives ReadWriter {
  def forLanguage: ProgrammingLanguage = Java
}

/** Python shows module variables, functions, classes and the entry function itself, and private and protected members by
  * their names' prefixes. It keeps the libraries and, by `Class.member`, the visibility of members it cannot show
  * (package-private ones; see `BeProgramStructure.memberKey`).
  */
@upickle.implicits.key("PythonStateMetaInformation")
final case class PythonStateMetaInformation(availableDependencies: Set[BeDependency],
    visibilities: Map[String, BeVisibility] = Map.empty)
    extends ProgrammingStateMetaInformation derives ReadWriter {
  def forLanguage: ProgrammingLanguage = Python
}

/** Snap keeps every variable as a project variable and has no types or visibility; this keeps each variable's place and
  * type, each custom block's types, by Snap name, and the visibility of static class members other than public, by
  * `BeProgramStructure.memberKey`. A project's header holds it, the single source of truth.
  */
@upickle.implicits.key("SnapStateMetaInformation")
final case class SnapStateMetaInformation(availableDependencies: Set[BeDependency],
    variables: Map[String, VariableConfig] = Map.empty, functions: Map[String, FunctionConfig] = Map.empty,
    visibilities: Map[String, BeVisibility] = Map.empty)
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
