package it.evadid.vm.parsing.source

import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.pipeline.javacode.*

/** The declarations of a Java text that the structure editors work with, read from its syntax tree
  * ([[JavaSource.syntax]]), which holds them whether they have a shared form or not: classes and interfaces (nested ones
  * after their outer class) with their members, and the `package` and `import` declarations. Text the grammar cannot
  * read declares nothing, so an unclosed class is not listed. A member's span is that of its statement in the class
  * body, annotations included. Verbatim library definitions such as the generated `Turtle` are `library` classes.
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
    parameters: Vector[JavaParameterDeclaration], hasBody: Boolean, span: SourceSpan, code: String) extends JavaMemberDeclaration {
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
  def isConstructor: Boolean = returnType.isEmpty
}

/** A parameter's name and type; a varargs parameter's type ends with `...`. */
final case class JavaParameterDeclaration(name: String, typeText: String)

/** A field with its type and, when it is read, its initializer's text; `int a, b;` declares two fields of one span. */
final case class JavaFieldDeclaration(className: String, name: String, modifiers: Vector[JavaModifier], typeText: String,
    initializer: Option[String], span: SourceSpan, code: String) extends JavaMemberDeclaration {
  def isStatic: Boolean = modifiers.contains(JavaModifier.Static)
}

/** Any other member: an initializer block, a nested type or unreadable text. */
final case class JavaOtherMemberDeclaration(className: String, span: SourceSpan, code: String) extends JavaMemberDeclaration

object JavaDeclarations {
  def apply(source: String, syntax: JavaCompilationUnit[?]): JavaDeclarations = {
    val lines = SourceLines(source)

    /** Classes and interfaces; enums, records and annotation types are other members. */
    def isClassLike(definition: JavaClassDef[?]): Boolean = definition.kind == JavaTypeKind.Class || definition.kind == JavaTypeKind.Interface

    def parameter(declaration: JavaVariableDeclaration[?]): JavaParameterDeclaration = JavaParameterDeclaration(declaration.name,
      declaration.javaType.spelling + "[]" * declaration.bracketsAfterName + (if declaration.varargs then "..." else ""))

    def members(owner: JavaClassDef[?], statement: JavaStatement[?]): Vector[JavaMemberDeclaration] = {
      val span = statement.span
      val code = span.text(source)
      val isInterface = owner.kind == JavaTypeKind.Interface
      def field(variable: JavaVariableDeclaration[?]) =
        JavaFieldDeclaration(owner.name, variable.name, if isInterface then (variable.modifiers ++ interfaceFieldModifiers).distinct else variable.modifiers,
          variable.javaType.spelling + "[]" * variable.bracketsAfterName, variable.value.map(_.span.text(source)), span, code)
      statement match {
        case definition: JavaMethodDef[?] =>
          Vector(JavaMethodDeclaration(owner.name, definition.name, if isInterface then (definition.modifiers ++ Vector(JavaModifier.Public) ++
            Option.when(definition.body.isEmpty)(JavaModifier.Abstract)).distinct else definition.modifiers,
            definition.returnType.map(_.spelling + "[]" * definition.bracketsAfterName), definition.parameters.map(parameter),
            definition.body.nonEmpty, span, code))
        case variable: JavaVariableDeclaration[?] => Vector(field(variable))
        case JavaVariableDeclarations(_, declarations) => declarations.map(field)
        case _: JavaComment[?] => Vector.empty
        case _ => Vector(JavaOtherMemberDeclaration(owner.name, span, code))
      }
    }

    def classesIn(statements: Vector[JavaStatement[?]], outer: Option[String]): Vector[JavaClassDeclaration] =
      statements.collect { case owner: JavaClassDef[?] if isClassLike(owner) => owner }.flatMap { owner =>
        JavaClassDeclaration(owner.name, owner.span, lines.span(owner.body.span.start + 1, owner.body.span.end - 1),
          owner.kind == JavaTypeKind.Interface, KnownDependencies.isJavaDefinition(owner.span.text(source)), outer,
          owner.members.flatMap(members(owner, _)), owner.modifiers, owner.extendsTypes.map(_.spelling), owner.implementsTypes.map(_.spelling)) +:
          classesIn(owner.members, Some(owner.name))
      }

    JavaDeclarations(classesIn(syntax.statements, None), syntax.statements.collect {
      case declaration: JavaPackage[?] => declaration.span
      case declaration: JavaImport[?] => declaration.span
    })
  }

  private val interfaceFieldModifiers = Vector(JavaModifier.Public, JavaModifier.Static, JavaModifier.Final)
}
