package it.evadid.vm.parsing.source

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.pipeline.javacode.*
import it.evadid.vm.pipeline.javacode.JavaDeclarationOutline.{Annotated, Fields, Method, Parameter, TypeDeclaration}

/** The declarations of a Java text that the structure editors work with, read from its syntax tree
  * ([[JavaSource.syntax]]): classes and interfaces (nested ones after their outer class) with their members, and the
  * `package` and `import` declarations. Unsupported declarations count through their outline
  * ([[JavaDeclarationOutline]]); text the grammar cannot read declares nothing, so an unclosed class is not listed.
  * A member's span is that of its statement in the class body, annotations included. Verbatim library definitions
  * such as the generated `Turtle` are `library` classes.
  */
final case class JavaDeclarations(classes: Vector[JavaClassDeclaration], preamble: Vector[SourceSpan]) {
  /** The classes the program defines itself. */
  def programClasses: Vector[JavaClassDeclaration] = classes.filterNot(_.library)

  /** Top-level classes, outside any other class. */
  def topLevelClasses: Vector[JavaClassDeclaration] = classes.filter(_.outer.isEmpty)

  def functions: Vector[JavaMethodDeclaration] = classes.flatMap(_.functions)
}

/** A class or interface from its first modifier to its closing `}`; `body` is the text inside its braces and `outer`
  * names the class it is nested in. Supertypes are spelled as written.
  */
final case class JavaClassDeclaration(name: String, span: SourceSpan, body: SourceSpan, isInterface: Boolean, library: Boolean,
    outer: Option[String], members: Vector[JavaMemberDeclaration], modifiers: Vector[JavaModifier] = Vector.empty,
    extendsTypes: Vector[String] = Vector.empty, implementsTypes: Vector[String] = Vector.empty) {
  def isAbstract: Boolean = isInterface || modifiers.contains(JavaModifier.Abstract)
  def functions: Vector[JavaMethodDeclaration] = members.collect { case function: JavaMethodDeclaration => function }
  def fields: Vector[JavaFieldDeclaration] = members.collect { case field: JavaFieldDeclaration => field }

  /** The offset of the body's closing `}`. */
  def closingBrace: Int = body.end
}

/** A statement of a class body other than a comment; `code` is its text. */
sealed trait JavaMemberDeclaration {
  def className: String
  def span: SourceSpan
  def code: String
}

/** A method or constructor (no `returnType`); an abstract or interface method has no body. Types are spelled as the
  * tree reads them, e.g. `String[]`.
  */
final case class JavaMethodDeclaration(className: String, name: String, modifiers: Vector[JavaModifier], returnType: Option[String],
    parameters: Vector[Parameter], hasBody: Boolean, span: SourceSpan, code: String) extends JavaMemberDeclaration {
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
  def isConstructor: Boolean = returnType.isEmpty
}

/** A field with its type and, when it is read, its initializer's text; `int a, b;` declares two fields of one span. */
final case class JavaFieldDeclaration(className: String, name: String, modifiers: Vector[JavaModifier], typeText: String,
    initializer: Option[String], span: SourceSpan, code: String) extends JavaMemberDeclaration {
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
}

/** Any other member: an initializer block, a nested type or unreadable text. */
final case class JavaOtherMemberDeclaration(className: String, span: SourceSpan, code: String) extends JavaMemberDeclaration

object JavaDeclarations {
  def apply(source: String, syntax: JavaCompilationUnit): JavaDeclarations = {
    val lines = SourceLines(source)

    /** A class as the editors read it, from a supported definition or an unsupported one's outline. */
    final case class Shape(name: String, span: SourceSpan, body: SourceSpan, isInterface: Boolean, statements: Vector[JavaStatement],
        modifiers: Vector[JavaModifier], extendsTypes: Vector[String], implementsTypes: Vector[String])

    def shape(statement: JavaStatement): Option[Shape] = statement match {
      case definition: JavaClassDef =>
        Some(Shape(definition.name, definition.span, lines.span(definition.body.span.start + 1, definition.body.span.end - 1), false,
          definition.members, definition.modifiers, definition.extendsType.map(_.spelling).toVector, definition.implementsTypes.map(_.spelling)))
      case JavaUnsupportedStatement(span, _, Some(TypeDeclaration(keyword @ ("class" | "interface"), name, modifiers, extended, implemented, statements))) =>
        // The outline keeps no body span: the body opens at the first `{` after the name and closes at the span's end.
        val named = source.indexOf(name, span.start)
        val open = source.indexOf('{', named + name.length)
        Some(Shape(name, span, lines.span(open + 1, span.end - 1), keyword == "interface", statements, modifiers, extended, implemented))
      case JavaUnsupportedStatement(_, _, Some(Annotated(declaration))) => shape(declaration)
      case _ => None
    }

    def members(owner: Shape, statement: JavaStatement, span: SourceSpan): Vector[JavaMemberDeclaration] = {
      val code = span.text(source)
      def method(name: String, modifiers: Vector[JavaModifier], returnType: Option[String], parameters: Vector[Parameter], hasBody: Boolean) =
        Vector(JavaMethodDeclaration(owner.name, name, if owner.isInterface then (modifiers ++ Vector(JavaModifier.Public) ++
          Option.when(!hasBody)(JavaModifier.Abstract)).distinct else modifiers, returnType, parameters, hasBody, span, code))
      def field(name: String, modifiers: Vector[JavaModifier], typeText: String, initializer: Option[String]) =
        JavaFieldDeclaration(owner.name, name, if owner.isInterface then (modifiers ++ interfaceFieldModifiers).distinct else modifiers,
          typeText, initializer, span, code)
      statement match {
        case definition: JavaMethodDef => method(definition.name, definition.modifiers, definition.returnType.map(_.spelling),
          definition.parameters.map(parameter => Parameter(parameter.name, parameter.javaType.spelling)), hasBody = true)
        case variable: JavaVariableDeclaration =>
          Vector(field(variable.name, variable.modifiers, variable.javaType.spelling, variable.value.map(_.span.text(source))))
        case JavaUnsupportedStatement(_, _, Some(Method(name, modifiers, returnType, parameters, hasBody))) =>
          method(name, modifiers, returnType, parameters, hasBody)
        case JavaUnsupportedStatement(_, _, Some(Fields(modifiers, typeText, names))) => names.map(field(_, modifiers, typeText, None))
        case JavaUnsupportedStatement(_, _, Some(Annotated(declaration))) => members(owner, declaration, span)
        case _: JavaComment => Vector.empty
        case _ => Vector(JavaOtherMemberDeclaration(owner.name, span, code))
      }
    }

    def classesIn(statements: Vector[JavaStatement], outer: Option[String]): Vector[JavaClassDeclaration] =
      statements.flatMap(statement => shape(statement).toVector.flatMap { owner =>
        JavaClassDeclaration(owner.name, owner.span, owner.body, owner.isInterface, KnownDependencies.isJavaDefinition(owner.span.text(source)),
          outer, owner.statements.flatMap(member => members(owner, member, member.span)), owner.modifiers, owner.extendsTypes,
          owner.implementsTypes) +: classesIn(owner.statements, Some(owner.name))
      })

    JavaDeclarations(classesIn(syntax.statements, None), syntax.statements.collect {
      case declaration: JavaPackage => declaration.span
      case declaration: JavaImport => declaration.span
    })
  }

  private val interfaceFieldModifiers = Vector(JavaModifier.Public, JavaModifier.Static, JavaModifier.Final)
}
