package it.evadid.vm.pipeline.ast

import it.evadid.vm.parsing.source.SourceSpan

enum DeclaredVisibility {
  case Public, Protected, Private, Package
}

enum SupertypeKind {
  case Extends, Implements
}

/** A supertype as written: `Shape`, `Comparable<T>`, `java.io.Serializable`. */
final case class Supertype(name: String, kind: SupertypeKind)

final case class DeclaredParameter(name: String, typeText: Option[String])

/** The classes a declared type refers to; a collection or array refers to many. */
final case class TypeReference(classNames: Vector[String], many: Boolean)

/** A class, function or variable as the program writes it, for tools that show a program's structure (UML class
  * diagrams, [[it.evadid.vm.pipeline.uml.UmlClasses]]): each language's syntax tree states its own rules (Java's
  * modifiers, Python's leading underscores and decorators), so the tools work on every language alike. Read before any
  * pattern, so a declaration is the one the student wrote. `members` are the elements whose declarations are a class's
  * members; `span` covers the declaration with its annotations or decorators.
  */
final case class Declaration(
    kind: StructureType,
    name: String,
    span: SourceSpan,
    visibility: DeclaredVisibility,
    isStatic: Boolean = false,
    isAbstract: Boolean = false,
    isInterface: Boolean = false,
    hasBody: Boolean = true,
    typeText: Option[String] = None,
    parameters: Vector[DeclaredParameter] = Vector.empty,
    supertypes: Vector[Supertype] = Vector.empty,
    typeReference: Option[TypeReference] = None,
    members: Vector[GenericAstElement] = Vector.empty
)
