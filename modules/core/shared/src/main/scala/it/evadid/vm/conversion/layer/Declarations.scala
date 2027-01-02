package it.evadid.vm.conversion.layer

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.javacode.JavaAstElement
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.conversion.pythoncode.PythonAstElement
import it.evadid.vm.conversion.scalacode.ScalaAstElement
import it.evadid.vm.conversion.views.{ArduinoDeclarationQueries, JavaDeclarationQueries, PythonDeclarationQueries, ScalaDeclarationQueries}
import it.evadid.vm.conversion.arduinocode.ArduinoAstElement

/** Read-only source queries. Only the language instances inspect the concrete declaration nodes. */
private[conversion] trait Declarations[-T] {
  def apply(source: String, tree: T): ProgramDeclarations
}

private[conversion] object Declarations {
  def of[T](source: String, tree: T)(using queries: Declarations[T]): ProgramDeclarations = queries(source, tree)

  given Declarations[JavaAstElement[Phase.Parsed]] = JavaDeclarationQueries

  given Declarations[PythonAstElement[Phase.Parsed]] = PythonDeclarationQueries

  given Declarations[ArduinoAstElement[Phase.Parsed]] = ArduinoDeclarationQueries

  given Declarations[ScalaAstElement[Phase.Parsed]] = ScalaDeclarationQueries
}

final case class DeclarationModifiers(visibility: BeVisibility, isStatic: Boolean = false,
    isAbstract: Boolean = false, isFinal: Boolean = false)

/** All types and parameter/decorator text are spelled as written; no syntax node escapes through these views. A declared
  * type is also given as the neutral layer reads it (`declaredType`, `returnedType`, `supertypes`): as far as it has a
  * form for it, a generic class as its class (Java's [[it.evadid.vm.conversion.javacode.JavaTypeLowering.erased]]). A call
  * can leave out a parameter with a default value (`hasDefault`).
  */
final case class ParameterDeclaration(name: String, typeText: Option[String], declaredType: Option[NeutralType], text: String,
    isMarker: Boolean = false, hasDefault: Boolean = false)

sealed trait MemberDeclaration {
  def owner: Option[String]

  def modifiers: DeclarationModifiers

  def span: SourceSpan

  def code: String
}

/** `syntaxSpan` excludes surrounding trivia; `span` includes the lines replaced by a member editor. `returnsValue` is read
  * from the body where the language needs no return type.
  */
final case class FunctionDeclaration(name: String, owner: Option[String], modifiers: DeclarationModifiers,
    returnType: Option[String], returnedType: Option[NeutralType], returnsValue: Boolean, parameters: Vector[ParameterDeclaration], hasBody: Boolean, isConstructor: Boolean,
    syntaxSpan: SourceSpan, span: SourceSpan, code: String, body: Option[SourceSpan] = None, decorators: Vector[String] = Vector.empty,
    nestedFunctions: Vector[FunctionDeclaration] = Vector.empty) extends MemberDeclaration {
  /** Whether Python reads or sets it like an attribute (`@property`, `@size.setter`), never calls it. */
  def isProperty: Boolean = decorators.exists(decorator =>
    Set("@property", "@cached_property", "@functools.cached_property")(decorator) || Seq(".getter", ".setter", ".deleter").exists(decorator.endsWith))
}

final case class AttributeDeclaration(name: String, owner: Option[String], modifiers: DeclarationModifiers,
    typeText: Option[String], declaredType: Option[NeutralType], initializer: Option[String], span: SourceSpan, code: String) extends MemberDeclaration

enum SourceMemberKind {
  case Statement, EmptyBody
}

final case class OtherMemberDeclaration(owner: Option[String], span: SourceSpan, code: String,
    kind: SourceMemberKind = SourceMemberKind.Statement) extends MemberDeclaration {
  val modifiers = DeclarationModifiers(BeVisibility.Package)
}

/** The constructor Python writes for a `@dataclass`. */
enum GeneratedConstructor {
  /** One taking the class's `fields`, after those of its bases. */
  case Of(fields: Vector[ParameterDeclaration])
  /** One whose parameters options of the class or its fields choose (`init=False`, `kw_only=True`, `field(…)`), which are
    * not read.
    */
  case Unread
}

/** The object holding a class's static members: its declaration and the body they stand in. */
final case class CompanionDeclaration(span: SourceSpan, body: SourceSpan)

/** `outer` names the immediately enclosing class or function; `None` is module scope. `generated` is the constructor
  * Python writes for the class itself, if it does. `companion` is the object beside it its static members stand in, where
  * the program has one (Scala).
  */
final case class ClassDeclaration(name: String, span: SourceSpan, body: SourceSpan, outer: Option[String],
    members: Vector[MemberDeclaration], modifiers: DeclarationModifiers, isInterface: Boolean = false,
    library: Boolean = false, baseTypes: Vector[String] = Vector.empty, interfaces: Vector[String] = Vector.empty,
    supertypes: Vector[NeutralType] = Vector.empty, generated: Option[GeneratedConstructor] = None, companion: Option[CompanionDeclaration] = None) {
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
