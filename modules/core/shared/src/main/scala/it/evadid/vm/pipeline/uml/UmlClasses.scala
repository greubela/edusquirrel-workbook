package it.evadid.vm.pipeline.uml

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.{Pipeline, PipelineStepInfo, StepResult, SyncPipeline}
import it.evadid.vm.pipeline.ControllerPipelines.{JavaRead, PythonRead}
import it.evadid.vm.pipeline.ast.{Declaration, DeclaredVisibility, GenericAstElement, StructureType, SupertypeKind}

/** A program's classes in the language-independent UML model, read from its syntax trees' declarations as written
  * ([[GenericAstElement.declarations]]), before any pattern: Java's `Main` is the class the student wrote. One
  * implementation for every language; each tree states its own rules.
  *
  * Every class is a box, nested ones after their outer class, with attributes and functions in source order (overloads
  * numbered by occurrence). Members of an interface are public, its attributes static and its functions without a body
  * abstract. The `module` box holds the declarations outside classes, all static (Python's module code). A box's
  * `sourceKey` is its class name; callers that store classes under other keys replace it.
  */
object UmlClasses {
  /** A text's diagram: its classes and relations, and the box of its module code. */
  final case class UmlRead(classes: UmlClassDiagram, module: UmlClass)

  /** Java's classes; a verbatim library definition (the generated `Turtle`) is a read-only library box without relations.
    * Cached by the text: editors ask for the diagram of an unchanged class many times.
    */
  val java: SyncPipeline[JavaRead, UmlRead] = Pipeline.syncFromFunction[JavaRead, UmlRead](
    PipelineStepInfo("java-uml-classes", "Draw the Java classes", "Java-Klassen zeichnen"))(read =>
    StepResult.Succeeded(apply(read.source, read.program.classDefinitions, text => KnownDependencies.isJavaDefinition(text))))
    .cachedBy(_.source, Some(256))

  /** Python's classes and module code (library definitions are blanked when reading). */
  val python: SyncPipeline[PythonRead, UmlRead] = Pipeline.syncFromFunction[PythonRead, UmlRead](
    PipelineStepInfo("python-uml-classes", "Draw the Python classes", "Python-Klassen zeichnen"))(read =>
    StepResult.Succeeded(apply(read.source, read.program.globalCode, _ => false)))
    .cachedBy(_.source, Some(256))

  def apply(source: String, modules: Seq[GenericAstElement], isLibrary: String => Boolean): UmlRead = {
    val declared = modules.toVector.flatMap(_.declaredBelow)
    val classes = classesIn(declared).map(owner => owner -> isLibrary(owner.span.text(source)))
    // The module box covers the whole text; its callers name it.
    val module = box(source, Declaration(StructureType.Class, "", SourceSpan(0, source.length, 1, 1), DeclaredVisibility.Public),
      declared.filter(_.kind != StructureType.Class), library = false, staticMembers = true)
    UmlRead(UmlClassDiagram(classes.map((owner, library) => box(source, owner, memberDeclarations(owner), library)),
      classes.collect { case (owner, false) => relations(owner) }.flatten.distinct), module)
  }

  /** The classes among `declarations` and, after each, those nested in it. */
  private def classesIn(declarations: Vector[Declaration]): Vector[Declaration] =
    declarations.filter(_.kind == StructureType.Class).flatMap(owner => owner +: classesIn(memberDeclarations(owner)))

  private def memberDeclarations(owner: Declaration): Vector[Declaration] =
    owner.members.flatMap(member => if member.declarations.nonEmpty then member.declarations else member.declaredBelow)

  /** An interface's members are public, its attributes static and its functions without a body abstract. */
  private def asMemberOf(owner: Declaration, member: Declaration): Declaration =
    if !owner.isInterface then member
    else member.copy(visibility = DeclaredVisibility.Public, isStatic = member.isStatic || member.kind == StructureType.Variable,
      isAbstract = member.isAbstract || (member.kind == StructureType.Function && !member.hasBody))

  private def label(member: Declaration): String = member.kind match {
    case StructureType.Function => s"${member.name}(${member.parameters.map(parameter =>
      parameter.name + parameter.typeText.fold("")(": " + _)).mkString(", ")})" + member.typeText.fold("")(": " + _)
    case _ => member.name + member.typeText.fold("")(": " + _)
  }

  private def box(source: String, owner: Declaration, members: Vector[Declaration], library: Boolean, staticMembers: Boolean = false): UmlClass = {
    val shown = members.map(asMemberOf(owner, _)).map(member => if staticMembers then member.copy(isStatic = true) else member)
    def keyed(kind: StructureType): Vector[UmlMember] = {
      val ofKind = shown.filter(_.kind == kind)
      // A Python attribute assigned several times is one attribute.
      (if kind == StructureType.Variable then ofKind.distinctBy(_.name) else ofKind).foldLeft(Vector.empty[UmlMember]) { (done, member) =>
        val visible = visibility(member.visibility)
        val umlKind = if kind == StructureType.Function then UmlEntityKind.Function else UmlEntityKind.Attribute
        done :+ UmlMember(UmlEntityKey(owner.name, Some(UmlMemberKey(umlKind, member.name, done.count(_.name == member.name)))),
          s"${visible.symbol}${label(member)}", visible, member.isStatic, member.isAbstract, member.span.text(source).trim)
      }
    }
    UmlClass(BeEntityName.fromCodeString(owner.name), owner.name, owner.span.text(source).trim, owner.isInterface || owner.isAbstract,
      keyed(StructureType.Variable), keyed(StructureType.Function), if library then UmlClassOrigin.Library else UmlClassOrigin.Program,
      owner.isInterface)
  }

  /** Supertypes, and associations to the classes the attributes' types refer to (not to the class itself). */
  private def relations(owner: Declaration): Vector[UmlRelation] =
    owner.supertypes.map(supertype => UmlRelation(owner.name, simpleName(supertype.name),
      if supertype.kind == SupertypeKind.Extends then UmlRelation.Kind.Inheritance else UmlRelation.Kind.Realization)) ++
      memberDeclarations(owner).filter(_.kind == StructureType.Variable).flatMap(field => field.typeReference.toVector.flatMap(reference =>
        reference.classNames.distinct.filterNot(_ == owner.name).map(target =>
          UmlRelation(owner.name, target, UmlRelation.Kind.Association, Some(field.name), reference.many))))

  /** A type's class without type arguments or package: `java.lang.Comparable<T>` is `Comparable`. */
  private def simpleName(text: String): String = text.takeWhile(_ != '<').split('.').last.trim

  private def visibility(value: DeclaredVisibility): UmlVisibility = value match {
    case DeclaredVisibility.Public => UmlVisibility.Public
    case DeclaredVisibility.Protected => UmlVisibility.Protected
    case DeclaredVisibility.Private => UmlVisibility.Private
    case DeclaredVisibility.Package => UmlVisibility.Package
  }
}
