package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.uml.*
import it.evadid.vm.code.defining.{BeDefineClass, BeDependency, BeFunctionKind, BeUnknownDependency}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.intrinsics.IntrinsicSpellings
import it.evadid.vm.types.BeDataType

/** Read-only boxes of what a program uses without defining it, as two separate diagrams: the `Library` boxes of the
  * state's own dependencies, and the `Unknown` boxes of what the program implies but nothing defines (its unknown
  * dependency, from the analysis), whose members are all [[UmlMember.implied]]. An unknown member of a library class
  * (`turtle.spin`) gets an `Unknown` box of that name next to the library's.
  */
private[conversion] object ExternalUmlClasses {
  /** The classes or modules of `dependencies` in registry order, as `language` calls them ([[LibraryUmlClasses]]).
    * Libraries may each add to a class of the same name (Java's `Math` for `sqrt` and `random`): one box holds them all.
    */
  def libraries(language: ProgrammingLanguage, dependencies: Set[BeDependency]): UmlClassDiagram =
    UmlClassDiagram(merged(KnownDependencies.all.filter(dependencies.contains).flatMap(LibraryUmlClasses(language, _))))

  /** The boxes of [[libraries]] with only the members a program using `paths` ([[it.evadid.vm.conversion.SourceUses]])
    * uses. A path starting at a box names its member, and what follows, members of the boxes that one leads to
    * (`System.out.println`: `out` and `println`); a single name is a function of a Python module. Another spelling of a
    * library's function (`Turtle.fd`) uses the member it means. A constant read by its name alone (Python's `pi`) is not
    * found.
    */
  def used(language: ProgrammingLanguage, dependencies: Set[BeDependency], paths: Set[Seq[String]]): UmlClassDiagram = {
    val all = libraries(language, dependencies)
    val modules = dependencies.flatMap(KnownDependencies.api(_, language)).flatMap(_.module)
    val written = paths ++ paths.flatMap(canonical(language, _))

    def uses(box: UmlClass, member: UmlMember) = written.exists {
      case Seq(name) => modules(box.name) && name == member.name
      case Seq(owner, name, further*) => (owner == box.name && name == member.name) ||
        (further.contains(member.name) && all.classes.exists(_.name == owner))
      case _ => false
    }

    all.copy(classes = all.classes.map(box => box.copy(attributes = box.attributes.filter(uses(box, _)), functions = box.functions.filter(uses(box, _)))))
  }

  /** How `language` writes the library function `path` names in any spelling. */
  private def canonical(language: ProgrammingLanguage, path: Seq[String]): Option[Seq[String]] =
    IntrinsicSpellings.named(path.mkString(".")).flatMap(_.definition).flatMap { function =>
      function.kind match {
        case BeFunctionKind.StaticMethod(owner, _) =>
          IntrinsicSpellings.spelling(language, Seq(owner.name.universalInterpretation(), function.universalName), function.inputs.size)
        case _ => None
      }
    }

  /** The classes `unknown` implies, one box per name. */
  def unknown(unknown: BeUnknownDependency): UmlClassDiagram =
    UmlClassDiagram(merged(unknown.rootClasses.map(unknownClass(_, static = true)) ++ unknown.memberClasses.map(unknownClass(_, static = false))))

  /** One box per class name, with the members of every box of that name in order. */
  private def merged(boxes: Seq[UmlClass]): Seq[UmlClass] =
    boxes.map(_.name).distinct.map(name => boxes.filter(_.name == name).reduce((known, more) => keyed(union(known, more))))

  /** `known` with the members of `more` it does not have: attributes by name, functions by their signature. */
  private def union(known: UmlClass, more: UmlClass): UmlClass = known.copy(
    attributes = known.attributes ++ more.attributes.filterNot(member => known.attributes.exists(_.name == member.name)),
    functions = known.functions ++ more.functions.filterNot(member => known.functions.exists(_.label == member.label)))

  /** Implied members have no known types: attributes show the class they lead to, functions their arguments. */
  private def unknownClass(definition: BeDefineClass, static: Boolean): UmlClass = {
    val name = definition.name.spelling()

    def member(kind: UmlEntityKind, memberName: String, label: String) =
      UmlMember(UmlEntityKey(name, Some(UmlMemberKey(kind, memberName, 0))), s"${UmlVisibility.Public.symbol}$label",
        UmlVisibility.Public, static, isAbstract = false, code = "", implied = true)

    val attributes = definition.attributes.map(_.signature).map { attribute =>
      val owner = attribute.attributeType match {
        case BeDataType.ClassType(owner) => s": ${owner.spelling()}"
        case _ => ""
      }
      member(UmlEntityKind.Attribute, attribute.name.spelling(), s"${attribute.name.spelling()}$owner")
    }
    val functions = definition.methods.map(_.signature).distinctBy(_.name.spelling()).map { method =>
      val methodName = method.name.spelling()
      member(UmlEntityKind.Function, methodName, s"$methodName(${method.inputs.map(_.name.spelling()).mkString(", ")})")
    }
    UmlClass(definition.name, name, "", isAbstract = false, attributes, functions, UmlClassOrigin.Unknown)
  }

  /** Overloads numbered by occurrence, so a library function and an implied one of the same name keep their own keys. */
  private def keyed(umlClass: UmlClass): UmlClass = {
    def number(members: Seq[UmlMember]) = members.foldLeft(Vector.empty[UmlMember]) { (done, member) =>
      val occurrence = done.count(_.name == member.name)
      done :+ member.copy(key = UmlEntityKey(umlClass.name, member.key.member.map(_.copy(occurrence = occurrence))))
    }

    umlClass.copy(attributes = number(umlClass.attributes), functions = number(umlClass.functions))
  }
}
