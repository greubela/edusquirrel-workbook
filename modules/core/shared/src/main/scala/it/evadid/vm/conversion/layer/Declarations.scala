package it.evadid.vm.conversion.layer

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.javacode.JavaAstElement
import it.evadid.vm.conversion.pythoncode.PythonAstElement
import it.evadid.vm.conversion.views.{JavaDeclarationQueries, PythonDeclarationQueries}

/** Read-only source queries. Only the language instances inspect the concrete declaration nodes. */
trait Declarations[-T] {
  def apply(source: String, tree: T): ProgramDeclarations
}
object Declarations {
  def of[T](source: String, tree: T)(using queries: Declarations[T]): ProgramDeclarations = queries(source, tree)
  given Declarations[JavaAstElement[Phase.Parsed]] = JavaDeclarationQueries
  given Declarations[PythonAstElement[Phase.Parsed]] = PythonDeclarationQueries
}

final case class DeclarationModifiers(visibility: BeVisibility, isStatic: Boolean = false,
    isAbstract: Boolean = false, isFinal: Boolean = false)

/** All types and parameter/decorator text are spelled as written; no syntax node escapes through these views. */
final case class ParameterDeclaration(name: String, typeText: Option[String], text: String, isMarker: Boolean = false)

sealed trait MemberDeclaration {
  def owner: Option[String]
  def modifiers: DeclarationModifiers
  def span: SourceSpan
  def code: String
}

/** `syntaxSpan` excludes surrounding trivia; `span` includes the lines replaced by a member editor. */
final case class FunctionDeclaration(name: String, owner: Option[String], modifiers: DeclarationModifiers,
    returnType: Option[String], parameters: Vector[ParameterDeclaration], hasBody: Boolean, isConstructor: Boolean,
    syntaxSpan: SourceSpan, span: SourceSpan, code: String, body: Option[SourceSpan] = None, decorators: Vector[String] = Vector.empty,
    nestedFunctions: Vector[FunctionDeclaration] = Vector.empty) extends MemberDeclaration

final case class AttributeDeclaration(name: String, owner: Option[String], modifiers: DeclarationModifiers,
    typeText: Option[String], initializer: Option[String], span: SourceSpan, code: String) extends MemberDeclaration

enum SourceMemberKind { case Statement, EmptyBody }
final case class OtherMemberDeclaration(owner: Option[String], span: SourceSpan, code: String,
    kind: SourceMemberKind = SourceMemberKind.Statement) extends MemberDeclaration {
  val modifiers = DeclarationModifiers(BeVisibility.Package)
}

/** `outer` names the immediately enclosing class or function; `None` is module scope. */
final case class ClassDeclaration(name: String, span: SourceSpan, body: SourceSpan, outer: Option[String],
    members: Vector[MemberDeclaration], modifiers: DeclarationModifiers, isInterface: Boolean = false,
    library: Boolean = false, baseTypes: Vector[String] = Vector.empty, interfaces: Vector[String] = Vector.empty) {
  def functions: Vector[FunctionDeclaration] = members.collect { case member: FunctionDeclaration => member }
  def attributes: Vector[AttributeDeclaration] = members.collect { case member: AttributeDeclaration => member }
}

final case class ProgramDeclarations(classes: Vector[ClassDeclaration], functions: Vector[FunctionDeclaration] = Vector.empty,
    attributes: Vector[AttributeDeclaration] = Vector.empty, preamble: Vector[SourceSpan] = Vector.empty) {
  def programClasses: Vector[ClassDeclaration] = classes.filterNot(_.library)
  def topLevelClasses: Vector[ClassDeclaration] = classes.filter(_.outer.isEmpty)
  def allFunctions: Vector[FunctionDeclaration] = {
    def nested(function: FunctionDeclaration): Vector[FunctionDeclaration] = function +: function.nestedFunctions.flatMap(nested)
    (functions ++ classes.flatMap(_.functions)).flatMap(nested)
  }
}
