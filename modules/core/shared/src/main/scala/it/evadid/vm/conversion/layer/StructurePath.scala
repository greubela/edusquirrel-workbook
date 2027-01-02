package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.project.SourceKind
import upickle.default.ReadWriter
import upickle.implicits.key

/** What a definition defines. Python's module code (what stands outside its classes) is a [[Module]]. */
enum StructureType derives ReadWriter {
  @key("module") case Module
  @key("class") case Class
  @key("function") case Function
  @key("variable") case Variable
}

/** One step of a definition path: what an element defines and its identifier as written. A function of a language
  * with overloads (Java) also names its parameters' types as written (without whitespace), so overloads differ.
  */
final case class StructureDefinition(typeToDefine: StructureType, identifierGiven: String, parameterTypes: Option[Vector[String]] = None)
  derives ReadWriter {
  /** The identifier, and a function's parameter types where they tell overloads apart: `draw(int)`. */
  def label: String = identifierGiven + parameterTypes.fold("")(_.mkString("(", ", ", ")"))

  /** E.g. `class Main`, `function draw(int)`. */
  override def toString: String = s"${typeToDefine.toString.toLowerCase} $label"
}

/** Where a definition stands in its module, outermost first: `[class Main, function draw(int)]`. Paths identify what
  * belongs to a definition independently of offsets, which shift when other text changes: conversion changes
  * ([[it.evadid.vm.conversion.ConversionChange]]), class diagram entries and editor drafts are keyed by them. The empty
  * path is the whole program; Python's module code is its own owner ([[StructurePath.moduleCode]]), holding the
  * module's functions and variables.
  */
final case class StructurePath(definitions: Vector[StructureDefinition]) derives ReadWriter {
  def /(definition: StructureDefinition): StructurePath = StructurePath(definitions :+ definition)

  /** Whether this path is `prefix` or lies within it. */
  def startsWith(prefix: StructurePath): Boolean = definitions.startsWith(prefix.definitions)

  def isProgram: Boolean = definitions.isEmpty

  /** The definitions' labels joined by dots, Python's module code left out: `Main.draw(int)`. */
  def label: String = definitions.filterNot(_.typeToDefine == StructureType.Module).map(_.label).mkString(".")

  override def toString: String = definitions.mkString("[", ", ", "]")
}

object StructurePath {
  /** The whole program. */
  val program: StructurePath = StructurePath(Vector.empty)

  /** A module's module code ([[it.evadid.vm.conversion.project.SourceKind.holdsModuleCode]]: Python's, Java's loose
    * statements of a `.jsh`): its statements, functions and variables outside classes, named as Python names the module
    * it runs (the editors' owner [[it.evadid.vm.editing.text.PythonMethodEditing.module]]).
    */
  val moduleCode: StructurePath = StructurePath(Vector(StructureDefinition(StructureType.Module, "__main__")))

  /** A definition of a module text with the span it covers there. */
  final case class Defined(path: StructurePath, span: SourceSpan)

  /** Every definition `declarations` (one module of `language`) hold, with its path: classes (nested ones within their
    * outer definition, Scala's companion objects as their class), functions (nested ones within theirs) and attributes; in a module that `holdsModuleCode` (always
    * where the language's texts do: [[SourceKind.holdsModuleCode]]), its functions and variables outside classes lie within [[moduleCode]].
    */
  def definitions(declarations: ProgramDeclarations, language: ProgrammingLanguage,
      holdsModuleCode: Boolean = false): Vector[Defined] = {
    val inModuleCode = holdsModuleCode || SourceKind.holdsModuleCode(language)
    final case class Node(definition: StructureDefinition, span: SourceSpan, container: Boolean)

    // A constructor that is its class's parameters (Scala) holds no definitions: an attribute among them is the class's.
    def function(value: FunctionDeclaration): Vector[Node] =
      Node(functionDefinition(value, language), value.span, container = value.hasBody) +: value.nestedFunctions.flatMap(function)

    def member(value: MemberDeclaration): Vector[Node] = value match {
      case value: FunctionDeclaration => function(value)
      case value: AttributeDeclaration => Vector(Node(StructureDefinition(StructureType.Variable, value.name), value.span, container = false))
      case _: OtherMemberDeclaration => Vector.empty
    }

    val nodes = declarations.classes.flatMap(owner => (owner.span +: owner.companion.map(_.span).toVector)
      .map(Node(StructureDefinition(StructureType.Class, owner.name), _, container = true))) ++
      (declarations.classes.flatMap(_.members) ++ declarations.functions ++ declarations.attributes).flatMap(member)
    nodes.map { node =>
      val enclosing = nodes.filter(other => other.container && other.span != node.span && other.span.contains(node.span))
        .sortBy(other => (other.span.start, -other.span.end)).map(_.definition)
      val path = StructurePath(enclosing :+ node.definition)
      Defined(if inModuleCode && !path.definitions.headOption.exists(_.typeToDefine == StructureType.Class) then
        StructurePath(moduleCode.definitions ++ path.definitions) else path, node.span)
    }.distinct
  }

  /** The step defining the function `value` of a module of `language`: its name and, where overloads exist (Java), its
    * parameters' types as written without whitespace.
    */
  def functionDefinition(value: FunctionDeclaration, language: ProgrammingLanguage): StructureDefinition =
    StructureDefinition(StructureType.Function, value.name, Option.when(language != AppLanguage.Python)(value.parameters.filterNot(_.isMarker)
      .map(_.typeText.getOrElse("").replaceAll("\\s+", ""))))

  /** The path of the definition of `kind` named `name` that spans `span` among `definitions`. */
  def find(definitions: Vector[Defined], kind: StructureType, name: String, span: SourceSpan): Option[StructurePath] =
    definitions.collectFirst {
      case Defined(path, `span`) if path.definitions.lastOption.exists(last => last.typeToDefine == kind && last.identifierGiven == name) => path
    }

  /** The path of the innermost of `definitions` (of one module of `kind`) holding `offset`; outside all of them, the
    * [[moduleCode]] of a module holding one or else the [[program]].
    */
  def at(definitions: Vector[Defined], kind: SourceKind, offset: Int): StructurePath =
    definitions.filter(_.span.contains(offset)).maxByOption(defined => (defined.path.definitions.size, -(defined.span.end - defined.span.start)))
      .map(_.path).getOrElse(if kind.holdsModuleCode then moduleCode else program)
}
