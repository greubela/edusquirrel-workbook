package it.evadid.vm.conversion.views

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.naming.BeEntityName

import it.evadid.vm.conversion.layer.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.conversion.Pipelines.Declared


/** A Java program's classes in the language-independent UML model, read from its syntax tree as written (before
  * `main` methods move to global code, so `Main` is the class the student wrote).
  *
  * Every class and interface is a box, nested ones after their outer class, with fields and methods in source order
  * (overloads numbered by occurrence) and visibility from their modifiers; interface members are public, fields
  * static and final, methods without a body abstract, whether the declarations have a shared form or not; other statements
  * (initializer blocks, unreadable text) are not shown. A verbatim
  * library definition (the generated `Turtle`) is a read-only library box without relations. A box's `sourceKey` is
  * its class name; callers that store classes under other keys replace it.
  */
private[conversion] object JavaUmlClasses {
  /** Cached by the module's text: editors ask for the diagram of an unchanged class many times. */
  val step: SyncPipeline[Declared, UmlClassDiagram] = Pipeline.syncFromFunction[Declared, UmlClassDiagram](
    PipelineStepInfo("java-uml-classes", PipelineLayer.Parsed, "Draw the Java classes", "Java-Klassen zeichnen"))(read => StepResult.Succeeded(apply(read)))
    .cachedBy(_.source, Some(256))

  /** The boxes and relations of the program's declarations ([[ProgramDeclarations]], the structure editors' reading). */
  def apply(read: Declared): UmlClassDiagram = {
    val classes = read.declarations.classes
    val paths = StructurePath.definitions(read.declarations, it.evadid.core.datastructures.language.AppLanguage.Java)
    UmlClassDiagram(classes.map(box(read.source, _, paths)), classes.filterNot(_.library).flatMap(relations).distinct)
  }

  private def label(member: MemberDeclaration): Option[(UmlEntityKind, String, String, DeclarationModifiers)] = member match {
    case field: AttributeDeclaration => Some((UmlEntityKind.Attribute, field.name, s"${field.name}: ${field.typeText.getOrElse("")}", field.modifiers))
    case method: FunctionDeclaration => Some((UmlEntityKind.Function, method.name,
      s"${method.name}(${method.parameters.map(parameter => s"${parameter.name}: ${parameter.typeText.getOrElse("")}").mkString(", ")})" +
        method.returnType.filterNot(_ == "void").fold("")(": " + _), method.modifiers))
    case _: OtherMemberDeclaration => None
  }

  private def box(source: String, owner: ClassDeclaration, paths: Vector[StructurePath.Defined]): UmlClass = {
    val members = owner.members.flatMap(member => label(member).map(member -> _))
    def keyed(kind: UmlEntityKind): Vector[UmlMember] = members.filter(_._2._1 == kind).foldLeft(Vector.empty[UmlMember]) {
      case (done, (member, (_, name, text, modifiers))) =>
        val visible = DeclarationUml.visibility(modifiers.visibility)
        done :+ UmlMember(UmlEntityKey(owner.name, Some(UmlMemberKey(kind, name, done.count(_.name == name)))), s"${visible.symbol}$text", visible,
          modifiers.isStatic, modifiers.isAbstract, member.code,
          path = StructurePath.find(paths, DeclarationUml.structureType(kind), name, member.span))
    }
    UmlClass(BeEntityName.fromCodeString(owner.name), owner.name, owner.span.text(source).trim, owner.modifiers.isAbstract,
      keyed(UmlEntityKind.Attribute), keyed(UmlEntityKind.Function), if owner.library then UmlClassOrigin.Library else UmlClassOrigin.Program,
      owner.isInterface, Option.when(!owner.library)(StructurePath.find(paths, StructureType.Class, owner.name, owner.span)).flatten)
  }

  /** Supertypes, and associations to the classes the fields' types refer to (not to the class itself). */
  private def relations(owner: ClassDeclaration): Vector[UmlRelation] =
    owner.baseTypes.map(parent => UmlRelation(owner.name, JavaUmlTypes.simpleName(parent), UmlRelation.Kind.Inheritance)) ++
      owner.interfaces.map(parent => UmlRelation(owner.name, JavaUmlTypes.simpleName(parent), UmlRelation.Kind.Realization)) ++
      owner.attributes.flatMap { field =>
        val reference = JavaUmlTypes.ofText(field.typeText.getOrElse(""))
        reference.classNames.distinct.filterNot(_ == owner.name).map(target =>
          UmlRelation(owner.name, target, UmlRelation.Kind.Association, Some(field.name), reference.many))
      }

}
