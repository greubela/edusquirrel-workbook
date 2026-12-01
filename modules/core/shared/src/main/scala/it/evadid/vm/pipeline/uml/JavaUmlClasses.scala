package it.evadid.vm.pipeline.uml

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.{JavaClassDeclaration, JavaDeclarations, JavaFieldDeclaration, JavaMemberDeclaration, JavaMethodDeclaration,
  JavaOtherMemberDeclaration}
import it.evadid.vm.pipeline.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.pipeline.ControllerPipelines.JavaRead
import it.evadid.vm.pipeline.javacode.*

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

  /** The boxes and relations of the program's declarations ([[JavaDeclarations]], the structure editors' reading). */
  def apply(read: JavaRead): UmlClassDiagram = {
    val classes = read.program.classDefinitions.flatMap(unit => JavaDeclarations(read.source, unit).classes)
    UmlClassDiagram(classes.map(box(read.source, _)), classes.filterNot(_.library).flatMap(relations).distinct)
  }

  private def label(member: JavaMemberDeclaration): Option[(UmlEntityKind, String, String, Vector[JavaModifier])] = member match {
    case field: JavaFieldDeclaration => Some((UmlEntityKind.Attribute, field.name, s"${field.name}: ${field.typeText}", field.modifiers))
    case method: JavaMethodDeclaration => Some((UmlEntityKind.Function, method.name,
      s"${method.name}(${method.parameters.map(parameter => s"${parameter.name}: ${parameter.typeText}").mkString(", ")})" +
        method.returnType.fold("")(": " + _), method.modifiers))
    case _: JavaOtherMemberDeclaration => None
  }

  private def box(source: String, owner: JavaClassDeclaration): UmlClass = {
    val members = owner.members.flatMap(member => label(member).map(member -> _))
    def keyed(kind: UmlEntityKind): Vector[UmlMember] = members.filter(_._2._1 == kind).foldLeft(Vector.empty[UmlMember]) {
      case (done, (member, (_, name, text, modifiers))) =>
        val visible = visibility(modifiers)
        done :+ UmlMember(UmlEntityKey(owner.name, Some(UmlMemberKey(kind, name, done.count(_.name == name)))), s"${visible.symbol}$text", visible,
          modifiers.contains(JavaModifier.Static), modifiers.contains(JavaModifier.Abstract), member.code)
    }
    UmlClass(BeEntityName.fromCodeString(owner.name), owner.name, owner.span.text(source).trim, owner.isAbstract,
      keyed(UmlEntityKind.Attribute), keyed(UmlEntityKind.Function), if owner.library then UmlClassOrigin.Library else UmlClassOrigin.Program,
      owner.isInterface)
  }

  /** Supertypes, and associations to the classes the fields' types refer to (not to the class itself). */
  private def relations(owner: JavaClassDeclaration): Vector[UmlRelation] =
    owner.extendsTypes.map(parent => UmlRelation(owner.name, JavaUmlTypes.simpleName(parent), UmlRelation.Kind.Inheritance)) ++
      owner.implementsTypes.map(parent => UmlRelation(owner.name, JavaUmlTypes.simpleName(parent), UmlRelation.Kind.Realization)) ++
      owner.fields.flatMap { field =>
        val reference = JavaUmlTypes.ofText(field.typeText)
        reference.classNames.distinct.filterNot(_ == owner.name).map(target =>
          UmlRelation(owner.name, target, UmlRelation.Kind.Association, Some(field.name), reference.many))
      }

  private def visibility(modifiers: Vector[JavaModifier]): UmlVisibility =
    if modifiers.contains(JavaModifier.Public) then UmlVisibility.Public
    else if modifiers.contains(JavaModifier.Private) then UmlVisibility.Private
    else if modifiers.contains(JavaModifier.Protected) then UmlVisibility.Protected
    else UmlVisibility.Package
}
