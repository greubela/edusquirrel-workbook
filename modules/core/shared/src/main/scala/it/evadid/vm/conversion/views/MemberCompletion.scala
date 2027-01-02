package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.{BeVisibility, LibraryFile}
import it.evadid.vm.conversion.binding.TypeEvidence
import it.evadid.vm.conversion.intrinsics.SharedOperations
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.neutral.NeutralType
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.conversion.views.MemberAccess.Step
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.types.BeDataType

import scala.annotation.tailrec

/** A name that can be written at the cursor ([[it.evadid.vm.conversion.ProgrammingStateConverter.completions]]): a
  * member after the receiver before it, or a name in scope or a keyword where no receiver precedes it; its name, what it
  * names, and its type or signature as its language writes it (`int`, `(String key): V`), empty for a class, module or
  * keyword.
  */
final case class CodeCompletion(name: String, kind: CodeCompletion.Kind, detail: String)

object CodeCompletion {
  enum Kind {
    /** A field or attribute of an object, a class or a module. */
    case Field
    /** A method, or a function of a module. */
    case Method
    /** A local or parameter. */
    case Variable
    /** A function called by its name alone: the program's, a library's built-in one or a shared built-in. */
    case Function
    case Class
    /** A library module, by the name a program imports it as. */
    case Module
    case Keyword
  }
}

/** The members of the receiver a [[MemberAccess]] writes at a place, or where none does, the names in scope there
  * ([[names]]), read as written: the receiver's type follows its
  * steps through the declared types of locals ([[Scopes.locals]]), fields, method results and classes of the program's
  * texts and its libraries' files, as their declarations read them ([[ParameterDeclaration.declaredType]]). A
  * class's members are those its declarations hold, its bases' included; a built-in value's are the methods the binder
  * reads for its type ([[SharedOperations.methodsOf]]), so only operations with a shared form are offered. A receiver
  * whose type is not declared has none: nothing is guessed.
  *
  * Binding resolves members too ([[it.evadid.vm.conversion.binding.CallBinding.memberAccess]]); completion resolves
  * them here, over the declarations, because the code at the cursor is still being written and does not bind, and
  * the rest of the program need not read completely either.
  */
private[conversion] object MemberCompletion {
  /** A text in reach, as written: its language, its declarations and how they read. */
  final case class Reach(language: ProgrammingLanguage, declarations: ProgramDeclarations, scopes: Scopes[Nothing])

  /** A library's file, read. */
  final case class Library(file: LibraryFile, reach: Reach)

  /** The place completed: its text's [[Reach]], the offset in it and the locals there, the program's texts (the
    * place's among them) and its libraries' files, and those of the libraries the program does not depend on, whose names
    * it cannot write.
    */
  final case class Place(here: Reach, offset: Int, locals: Vector[(String, Option[NeutralType])], program: Vector[Reach],
      libraries: Vector[Library], unavailable: Vector[Library])

  /** The members of the receiver `access` writes at `place`, each once, fields first. */
  def apply(access: MemberAccess, place: Place): Vector[CodeCompletion] = {
    val resolving = Resolving(place)
    access.receiver match {
      case first +: rest => rest.foldLeft(resolving.start(first))((found, step) => found.flatMap(resolving.next(_, step)))
        .toVector.flatMap(resolving.members)
      case _ => Vector.empty
    }
  }

  /** The names that can be written at `place` without a receiver ([[MemberAccess.writesName]]), each once, nearest
    * first: the locals and parameters there (innermost first), the members of the classes it is in where the language
    * names them alone (Java), the program's functions, variables and classes, its libraries' classes and modules and the
    * functions Python has without an import (its `builtins`), the shared built-ins the language calls by a name alone
    * or through a class (`len`, `Math`) that no library the program lacks declares, and the language's keywords
    * ([[it.evadid.vm.naming.SourceNames.reservedWords]]). The name being typed is left to the editor to
    * filter by.
    */
  def names(place: Place): Vector[CodeCompletion] = Resolving(place).names

  private final case class Owner(declaration: ClassDeclaration, reach: Reach)

  /** What a receiver is: a value of a type, a class by its name (its static members) or a library module by its name. */
  private enum Receiver {
    case Value(dataType: BeDataType)
    case OfClass(owner: Owner)
    case OfModule(reach: Reach)
  }

  private final class Resolving(place: Place) {
    private val here = place.here
    private val texts = here +: place.program.filterNot(_ == here)
    private val reaches = texts ++ place.libraries.map(_.reach)

    /** The functions and variables of a library's module a program writes through its name (`math.sqrt`), by that name. */
    private def module(library: Library): Option[(String, Reach)] = Option.when(SourceKind.holdsModuleCode(library.reach.language) && library.file.origin != LibraryFile.Origin.Always &&
      (library.reach.declarations.functions.nonEmpty || library.reach.declarations.attributes.nonEmpty))(library.file.name -> library.reach)

    private val modules: Map[String, Reach] = place.libraries.flatMap(module).toMap

    private def holds(span: SourceSpan) = span.start < place.offset && place.offset <= span.end

    /** The classes the place is in, innermost first. */
    private val enclosing: Vector[Owner] = here.declarations.classes.filter(found => holds(found.span)).sortBy(-_.span.start).map(Owner(_, here))

    /** The innermost function the place is in. */
    private val function: Option[FunctionDeclaration] = here.declarations.allFunctions.filter(found => holds(found.span)).maxByOption(_.span.start)

    private def typed(declared: Option[NeutralType]): Option[BeDataType] = declared.map(TypeEvidence.dataType)

    private def instance(owner: Owner): Receiver = Receiver.Value(BeDataType.ClassType(BeEntityName.fromCodeString(owner.declaration.name)))

    /** The class a value of `dataType` is an object of, the program's before its libraries'. */
    private def ofClass(dataType: BeDataType): Option[Owner] = dataType match {
      case BeDataType.ClassType(name) => reaches.iterator.flatMap(reach =>
        reach.declarations.classes.find(found => BeEntityName.fromCodeString(found.name) == name).map(Owner(_, reach))).nextOption()
      case _ => None
    }

    private def named(name: String): Option[Owner] = ofClass(BeDataType.ClassType(BeEntityName.fromCodeString(name)))

    /** A class and the classes it extends and implements, nearest first, each once. */
    private def lineage(owner: Owner): Vector[Owner] = Lineage.of(owner, _.declaration.name,
      _.declaration.supertypes.collect { case NeutralType.Named(name) => name }.flatMap(named))

    /** The outermost class of the place's text that holds `owner`'s class. */
    private def outermost(owner: Owner): ClassDeclaration = {
      @tailrec def up(current: ClassDeclaration): ClassDeclaration =
        current.outer.flatMap(name => owner.reach.declarations.classes.find(_.name == name)) match {
          case Some(outer) => up(outer)
          case None => current
        }

      up(owner.declaration)
    }

    /** Whether `member` of `owner` can be named at the place: a private one only within its outermost class. */
    private def visible(owner: Owner, member: MemberDeclaration): Boolean =
      member.modifiers.visibility != BeVisibility.Private || owner.reach == here && holds(outermost(owner).span)

    private def fields(owner: Owner, static: Boolean): Vector[(Reach, AttributeDeclaration)] = lineage(owner).flatMap(of =>
      of.declaration.attributes.filter(field => (!static || field.modifiers.isStatic) && visible(of, field)).map(of.reach -> _))

    private def methods(owner: Owner, static: Boolean): Vector[(Reach, FunctionDeclaration)] = lineage(owner).flatMap(of =>
      of.declaration.functions.filter(method => !method.isConstructor && (!static || method.modifiers.isStatic) && visible(of, method)).map(of.reach -> _))

    /** Lookups give the receiver a name gives when they find one: none for a declaration without a type, which hides
      * the later lookups.
      */
    private type Found = Option[Option[Receiver]]

    private def field(fields: Vector[(Reach, AttributeDeclaration)], name: String): Found =
      fields.find(_._2.name == name).map((_, found) => typed(found.declaredType).map(Receiver.Value(_)))

    private def result(methods: Vector[(Reach, FunctionDeclaration)], name: String): Found =
      methods.find(_._2.name == name).map((_, found) => typed(found.returnedType).map(Receiver.Value(_)))

    private def ofEnclosing[A](members: Owner => Vector[A]): Vector[A] =
      if here.scopes.implicitMembers then enclosing.flatMap(members) else Vector.empty

    private def global[A](members: ProgramDeclarations => Vector[A]): Vector[(Reach, A)] =
      texts.flatMap(reach => members(reach.declarations).map(reach -> _))

    /** The receiver the first step names at the place. */
    def start(step: Step): Option[Receiver] = step match {
      case Step.Name(name) =>
        val self: Found = function.filter(found => here.scopes.receiver(found).contains(name)).flatMap(_.owner).flatMap(named).map(owner => Some(instance(owner)))
        self.orElse(place.locals.findLast(_._1 == name).map(_._2.map(declared => Receiver.Value(TypeEvidence.dataType(declared)))))
          .orElse(field(ofEnclosing(fields(_, static = false)), name))
          .orElse(field(global(_.attributes), name))
          .orElse(named(name).map(owner => Some(Receiver.OfClass(owner))))
          .orElse(modules.get(name).map(reach => Some(Receiver.OfModule(reach))))
          .flatten
      case Step.Call(name) =>
        named(name).map(owner => Some(instance(owner)))
          .orElse(result(ofEnclosing(methods(_, static = false)), name))
          .orElse(result(global(_.functions), name))
          .flatten
      case Step.Index => None
    }

    /** The receiver `step` gives after `receiver`. */
    def next(receiver: Receiver, step: Step): Option[Receiver] = (receiver, step) match {
      case (Receiver.Value(BeDataType.ListType(element)), Step.Index) => Some(Receiver.Value(element))
      case (Receiver.Value(BeDataType.DictType(_, value)), Step.Index) => Some(Receiver.Value(value))
      case (_, Step.Index) => None
      case (Receiver.Value(dataType), _) => ofClass(dataType) match {
        case Some(owner) => member(fields(owner, static = false), methods(owner, static = false), step)
        case None => step match {
          case Step.Name(name) => SharedOperations.attributesOf(here.language, dataType).find(_._1 == name).flatMap(_._2.output)
            .map(output => Receiver.Value(output.variableType))
          case Step.Call(name) => SharedOperations.methodsOf(here.language, dataType).find(_._1 == name).flatMap(_._2.output)
            .map(output => Receiver.Value(output.variableType))
          case Step.Index => None
        }
      }
      case (Receiver.OfClass(owner), _) => member(fields(owner, static = true), methods(owner, static = true), step)
      case (Receiver.OfModule(reach), _) =>
        member(reach.declarations.attributes.map(reach -> _), reach.declarations.functions.map(reach -> _), step)
    }

    private def member(fields: Vector[(Reach, AttributeDeclaration)], methods: Vector[(Reach, FunctionDeclaration)], step: Step): Option[Receiver] =
      step match {
        case Step.Name(name) => field(fields, name).flatten
        case Step.Call(name) => result(methods, name).flatten
        case Step.Index => None
      }

    /** The members of `receiver`, each once, fields first. */
    def members(receiver: Receiver): Vector[CodeCompletion] = (receiver match {
      case Receiver.Value(dataType) => ofClass(dataType).fold(builtIn(dataType))(owner =>
        listed(fields(owner, static = false), methods(owner, static = false)))
      case Receiver.OfClass(owner) => listed(fields(owner, static = true),
        if texts.contains(owner.reach) then methods(owner, static = true) else shown(owner.declaration.name, methods(owner, static = true)))
      case Receiver.OfModule(reach) => listed(reach.declarations.attributes.map(reach -> _),
        modules.collectFirst { case (name, `reach`) => name }.fold(Vector.empty)(shown(_, reach.declarations.functions.map(reach -> _))))
    }).distinct

    /** The functions of a library's class or module `owner` without further names of an operation ([[SharedOperations.isShown]]). */
    private def shown(owner: String, functions: Vector[(Reach, FunctionDeclaration)]): Vector[(Reach, FunctionDeclaration)] =
      functions.filter((_, found) => SharedOperations.isShown(here.language, Seq(owner, found.name)))

    private def listed(fields: Vector[(Reach, AttributeDeclaration)], methods: Vector[(Reach, FunctionDeclaration)]): Vector[CodeCompletion] =
      fields.map((_, found) => CodeCompletion(found.name, CodeCompletion.Kind.Field, found.typeText.getOrElse(""))) ++
        methods.map((reach, found) => CodeCompletion(found.name, CodeCompletion.Kind.Method, signature(reach, found)))

    /** A method's parameters as written, without the one naming its object (Python's `self`), and its result type. */
    private def signature(reach: Reach, method: FunctionDeclaration): String = {
      val parameters = method.parameters.filterNot(_.isMarker) match {
        case first +: rest if reach.scopes.receiver(method).contains(first.name) => rest
        case all => all
      }
      s"(${parameters.map(_.text).mkString(", ")})" + method.returnType.fold("")(written => s": $written")
    }

    def names: Vector[CodeCompletion] = {
      import CodeCompletion.Kind
      def typeText(declared: Option[NeutralType]) = typed(declared).fold("")(here.scopes.typeName)

      val locals = place.locals.reverse.map((name, declared) => CodeCompletion(name, Kind.Variable, typeText(declared)))
      val members = ofEnclosing(owner => listed(fields(owner, static = false), methods(owner, static = false)))
      val program = global(_.functions).filterNot(_._2.isConstructor).map((reach, found) => CodeCompletion(found.name, Kind.Function, signature(reach, found))) ++
        global(_.attributes).map((_, found) => CodeCompletion(found.name, Kind.Variable, found.typeText.getOrElse("")))
      val classes = (texts.flatMap(_.declarations.classes) ++ place.libraries.flatMap(_.reach.declarations.topLevelClasses))
        .map(found => CodeCompletion(found.name, Kind.Class, ""))
      val always = place.libraries.filter(_.file.origin == LibraryFile.Origin.Always).flatMap(library => library.reach.declarations.functions
        .map(found => CodeCompletion(found.name, Kind.Function, signature(library.reach, found))))
      val imported = modules.keys.toVector.sorted.map(CodeCompletion(_, Kind.Module, ""))
      val lacking = place.unavailable.flatMap(library => module(library).map(_._1) ++ library.reach.declarations.classes.map(_.name) ++
        library.reach.declarations.functions.map(_.name)).toSet
      // Java calls a shared built-in through a class it always has (`Math.abs`), Python through a module it imports.
      val shared = SharedOperations.calls(here.language).collect {
        case Seq(function) if function.headOption.exists(_.isLetter) => CodeCompletion(function, Kind.Function, "")
        case Seq(owner, _) if here.language == AppLanguage.Java && owner.headOption.exists(_.isUpper) => CodeCompletion(owner, Kind.Class, "")
      }.filterNot(found => lacking(found.name))
      val keywords = SourceNames.reservedWords.getOrElse(here.language, Set.empty).toVector.filter(_.length > 1).sorted
        .map(CodeCompletion(_, Kind.Keyword, ""))
      (locals ++ members ++ program ++ classes ++ always ++ imported ++ shared ++ keywords).distinctBy(_.name)
    }

    /** A built-in value's attributes and methods, spelled as the place's language writes them. */
    private def builtIn(dataType: BeDataType): Vector[CodeCompletion] = {
      val scopes = here.scopes
      SharedOperations.attributesOf(here.language, dataType).map((name, attribute) => CodeCompletion(name, CodeCompletion.Kind.Field,
        attribute.output.fold("")(output => scopes.typeName(output.variableType)))) ++
        SharedOperations.methodsOf(here.language, dataType).map((name, method) => CodeCompletion(name, CodeCompletion.Kind.Method,
          s"(${method.inputs.map(scopes.parameter).mkString(", ")})" + method.output.fold("")(output => s": ${scopes.typeName(output.variableType)}")))
    }
  }
}
