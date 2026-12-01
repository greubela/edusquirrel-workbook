package it.evadid.vm.pipeline.uml

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.pipeline.ControllerPipelines.JavaRead
import it.evadid.vm.pipeline.javacode.*
import it.evadid.vm.pipeline.javacode.JavaDeclarationOutline.{Annotated, Fields, Method, TypeDeclaration}

/** A Java program's classes in the language-independent UML model, read from its syntax tree as written (before
  * `main` methods move to global code, so `Main` is the class the student wrote).
  *
  * Every class and interface is a box, nested ones after their outer class, with fields and methods in source order
  * (overloads numbered by occurrence) and visibility from their modifiers; interface members are public, fields
  * static and final, methods without a body abstract. Unsupported declarations count through their outline
  * ([[JavaDeclarationOutline]]); other statements (initializer blocks, unreadable text) are not shown. A verbatim
  * library definition (the generated `Turtle`) is a read-only library box without relations. A box's `sourceKey` is
  * its class name; callers that store classes under other keys replace it.
  */
object JavaUmlClasses {
  /** Cached by the module's text: editors ask for the diagram of an unchanged class many times. */
  val step: SyncPipeline[JavaRead, UmlClassDiagram] = Pipeline.syncFromFunction[JavaRead, UmlClassDiagram](
    PipelineStepInfo("java-uml-classes", "Draw the Java classes", "Java-Klassen zeichnen"))(read => StepResult.Succeeded(apply(read)))
    .cachedBy(_.source, Some(256))

  def apply(read: JavaRead): UmlClassDiagram = {
    val classes = read.program.classDefinitions.flatMap(unit => classesIn(unit.statements))
      .map(shape => shape -> KnownDependencies.isJavaDefinition(shape.span.text(read.source)))
    UmlClassDiagram(classes.map((shape, library) => box(read.source, shape, library)),
      classes.collect { case (shape, false) => relations(shape) }.flatten.distinct)
  }

  /** A class as the diagram reads it, from a supported definition or an unsupported one's outline. */
  private final case class ClassShape(name: String, span: SourceSpan, modifiers: Vector[JavaModifier], isInterface: Boolean,
      extendsTypes: Vector[String], implementsTypes: Vector[String], members: Vector[JavaStatement])

  /** The classes among `statements` and, after each, those nested in it. */
  private def classesIn(statements: Vector[JavaStatement]): Vector[ClassShape] =
    statements.flatMap(statement => shape(statement).toVector.flatMap(found => found +: classesIn(found.members)))

  private def shape(statement: JavaStatement): Option[ClassShape] = statement match {
    case definition: JavaClassDef => Some(ClassShape(definition.name, definition.span, definition.modifiers, isInterface = false,
      definition.extendsType.map(_.spelling).toVector, definition.implementsTypes.map(_.spelling), definition.members))
    case JavaUnsupportedStatement(span, _, Some(TypeDeclaration(keyword @ ("class" | "interface"), name, modifiers, extended, implemented, members))) =>
      Some(ClassShape(name, span, modifiers, keyword == "interface", extended, implemented, members))
    case JavaUnsupportedStatement(_, _, Some(Annotated(declaration))) => shape(declaration)
    case _ => None
  }

  /** A field or method before numbering; `code` covers its annotations. */
  private final case class Declared(kind: UmlEntityKind, name: String, label: String, modifiers: Vector[JavaModifier], isAbstract: Boolean,
      code: SourceSpan, reference: Option[JavaUmlTypes.Reference] = None)

  private def declared(owner: ClassShape, statement: JavaStatement, code: SourceSpan): Vector[Declared] = {
    def field(name: String, modifiers: Vector[JavaModifier], typeText: String, reference: JavaUmlTypes.Reference) = Declared(UmlEntityKind.Attribute,
      name, s"$name: $typeText", if owner.isInterface then (modifiers ++ interfaceFieldModifiers).distinct else modifiers, isAbstract = false,
      code, Some(reference))
    def method(name: String, modifiers: Vector[JavaModifier], returnType: Option[String], parameters: Vector[(String, String)], hasBody: Boolean) = {
      val all = if owner.isInterface then (modifiers ++ Vector(JavaModifier.Public) ++ Option.when(!hasBody)(JavaModifier.Abstract)).distinct
        else modifiers
      Declared(UmlEntityKind.Function, name, s"$name(${parameters.map((name, typeText) => s"$name: $typeText").mkString(", ")})" +
        returnType.fold("")(": " + _), all, all.contains(JavaModifier.Abstract), code)
    }
    statement match {
      case variable: JavaVariableDeclaration => Vector(field(variable.name, variable.modifiers, variable.javaType.spelling, JavaUmlTypes.of(variable.javaType)))
      case definition: JavaMethodDef => Vector(method(definition.name, definition.modifiers, definition.returnType.map(_.spelling),
        definition.parameters.map(parameter => parameter.name -> parameter.javaType.spelling), hasBody = true))
      case JavaUnsupportedStatement(_, _, Some(outline)) => outline match {
        case Fields(modifiers, typeText, names) => names.map(field(_, modifiers, typeText, JavaUmlTypes.ofText(typeText)))
        case Method(name, modifiers, returnType, parameters, hasBody) =>
          Vector(method(name, modifiers, returnType, parameters.map(parameter => parameter.name -> parameter.typeText), hasBody))
        case Annotated(declaration) => declared(owner, declaration, code)
        case _: TypeDeclaration => Vector.empty
      }
      case _ => Vector.empty
    }
  }

  private val interfaceFieldModifiers = Vector(JavaModifier.Public, JavaModifier.Static, JavaModifier.Final)

  private def box(source: String, owner: ClassShape, library: Boolean): UmlClass = {
    val members = owner.members.flatMap(statement => declared(owner, statement, statement.span))
    def keyed(kind: UmlEntityKind): Vector[UmlMember] = members.filter(_.kind == kind).foldLeft(Vector.empty[UmlMember]) { (done, member) =>
      val visible = visibility(member.modifiers)
      done :+ UmlMember(UmlEntityKey(owner.name, Some(UmlMemberKey(kind, member.name, done.count(_.name == member.name)))),
        s"${visible.symbol}${member.label}", visible, member.modifiers.contains(JavaModifier.Static), member.isAbstract, member.code.text(source))
    }
    UmlClass(BeEntityName.fromCodeString(owner.name), owner.name, owner.span.text(source).trim,
      owner.isInterface || owner.modifiers.contains(JavaModifier.Abstract), keyed(UmlEntityKind.Attribute), keyed(UmlEntityKind.Function),
      if library then UmlClassOrigin.Library else UmlClassOrigin.Program, owner.isInterface)
  }

  /** Supertypes, and associations to the classes the fields' types refer to (not to the class itself). */
  private def relations(owner: ClassShape): Vector[UmlRelation] =
    owner.extendsTypes.map(parent => UmlRelation(owner.name, JavaUmlTypes.simpleName(parent), UmlRelation.Kind.Inheritance)) ++
      owner.implementsTypes.map(parent => UmlRelation(owner.name, JavaUmlTypes.simpleName(parent), UmlRelation.Kind.Realization)) ++
      owner.members.flatMap(statement => declared(owner, statement, statement.span)).flatMap(field => field.reference.toVector.flatMap(reference =>
        reference.classNames.distinct.filterNot(_ == owner.name).map(target =>
          UmlRelation(owner.name, target, UmlRelation.Kind.Association, Some(field.name), reference.many))))

  private def visibility(modifiers: Vector[JavaModifier]): UmlVisibility =
    if modifiers.contains(JavaModifier.Public) then UmlVisibility.Public
    else if modifiers.contains(JavaModifier.Private) then UmlVisibility.Private
    else if modifiers.contains(JavaModifier.Protected) then UmlVisibility.Protected
    else UmlVisibility.Package
}
