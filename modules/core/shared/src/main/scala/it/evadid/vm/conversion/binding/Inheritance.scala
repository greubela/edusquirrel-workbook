package it.evadid.vm.conversion.binding

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{Lineage, Messages, PatternInfo, StructureDefinition, StructureType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralStatement, NeutralType}
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.diagnostics.CodeLocation
import it.evadid.vm.naming.{BeEntityName, ErrorKind}

/** What inheriting means in every language, read before the shared tree is built: which classes have a shared form, that a
  * class declares only what it adds to its superclass, and that a constructor of a class with a superclass calls the
  * superclass's constructor first. A class that inherits otherwise is unsupported, and so are the classes deriving from it.
  */
private[binding] object Inheritance {
  /** `constructor` called no superclass constructor and now calls it first; `runs` is the superclass whose constructor runs by it. */
  final case class CompletedConstructor(constructor: CodeLocation, runs: Option[String])

  /** `statements` as read, with the constructors completed, by their class. */
  final case class Read(statements: Seq[NeutralStatement], completed: Map[String, CompletedConstructor])

  /** Every constructor of a subclass calls the superclass's first, also where its source leaves the call out; each language
    * reports it in its own words ([[WrittenForms.superConstructorCalled]]).
    */
  def read(statements: Seq[NeutralStatement]): Read = {
    val supported = withSupported(statements)(declarationReason)
    val classes = classesOf(supported)
    val completed = for {
      owner <- supported.collect { case owner: S.ClassDef if owner.superclass.nonEmpty => owner }
      constructor <- owner.methods if isConstructor(constructor) && !startsWithSuper(constructor)
      location <- constructor.origin
    } yield owner.name -> CompletedConstructor(location, constructing(lineage(owner, classes).tail).map(_._1.name))
    Read(supported.map {
      case owner: S.ClassDef if owner.superclass.nonEmpty =>
        val inheritedNames = inheritedFields(owner, classes).map(_.name).toSet
        owner.copy(fields = owner.fields.filterNot(field => inheritedNames(field.name)), methods = owner.methods.map(method =>
          if isConstructor(method) && !startsWithSuper(method) then method.copy(body = S.Evaluate(E.ConstructSuper(Nil)) +: method.body) else method))
      case other => other
    }, completed.toMap)
  }

  /** `statements`, whose types are inferred, without the classes that override a method with other types than it has. */
  def typesChecked(statements: Seq[NeutralStatement]): Seq[NeutralStatement] = withSupported(statements) { (owner, classes) =>
    overriding(owner, classes).collectFirst {
      case (own, overridden) if own.parameters.map(_.typeHint) != overridden.parameters.map(_.typeHint) || !resultFits(own, overridden, classes) =>
        UnsupportedReason.OverridesOtherwise(own.name)
    }
  }

  /** `owner` and the classes of `classes` it inherits from, nearest first. */
  def lineage(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Vector[S.ClassDef] =
    Lineage.of(owner, _.name, _.superclass.flatMap(classes.get).toSeq)

  /** The methods of `owner` that override one of a superclass, each with the nearest one it overrides. */
  def overriding(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Seq[(S.FunctionDef, S.FunctionDef)] =
    for {
      own <- owner.methods if own.kind == NeutralFunctionKind.Method
      overridden <- Lineage.overridden(lineage(owner, classes), _.methods.filterNot(isConstructor), _.visibility, methodKey)(own)
    } yield own -> overridden

  private def classesOf(statements: Seq[NeutralStatement]): Map[String, S.ClassDef] =
    statements.collect { case owner: S.ClassDef => owner.name -> owner }.toMap

  /** The constructor making objects of the first class of `lineage`, with the class declaring it. */
  def constructing(lineage: Vector[S.ClassDef]): Option[(S.ClassDef, S.FunctionDef)] =
    lineage.flatMap(holder => holder.methods.find(isConstructor).map(holder -> _)).headOption

  private def methodKey(method: S.FunctionDef) = (method.name, method.parameters.size)

  private def isConstructor(method: S.FunctionDef): Boolean = method.kind == NeutralFunctionKind.Constructor

  private def inheritedFields(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Seq[S.Field] =
    Lineage.inherited(lineage(owner, classes), _.fields, _.visibility)

  private def inheritedMethods(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Seq[S.FunctionDef] =
    Lineage.inherited(lineage(owner, classes), _.methods.filterNot(isConstructor), _.visibility)

  /** `statements` with each class `reason` names a reason for, or whose superclass is none of the supported classes, as
    * unsupported source; `reason` sees the classes supported so far.
    */
  private def withSupported(statements: Seq[NeutralStatement])(reason: (S.ClassDef, Map[String, S.ClassDef]) => Option[UnsupportedReason])
  : Seq[NeutralStatement] = {
    val classes = classesOf(statements)
    val reasons = classes.values.flatMap(owner =>
      unknownSuperclass(owner, classes).orElse(reason(owner, classes)).map(owner.name -> _)).toMap
    if reasons.isEmpty then statements else withSupported(statements.map {
      case owner: S.ClassDef if reasons.contains(owner.name) => S.Unsupported(owner.source, reasons(owner.name), unparsable = false, owner.origin,
        Some(StructureDefinition(StructureType.Class, owner.name)))
      case other => other
    })(reason)
  }

  /** The superclass of `owner` that is no supported class of the program, or that inherits from `owner` itself. */
  private def unknownSuperclass(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Option[UnsupportedReason] =
    lineage(owner, classes).last.superclass.map(superclass =>
      if ErrorKind.named(BeEntityName.fromCodeString(superclass)).nonEmpty then UnsupportedReason.OwnErrorClass
      else UnsupportedReason.SuperclassUnknown(owner.superclass.mkString))

  private def declarationReason(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Option[UnsupportedReason] = {
    val fields = inheritedFields(owner, classes).map(_.name)
    val inherited = fields.toSet
    val redeclared = owner.fields.find(field => field.assigned.isEmpty && inherited(field.name)).map(field => UnsupportedReason.AttributeRedeclared(field.name))
    val methods = inheritedMethods(owner, classes)
    val added = owner.methods.filterNot(isConstructor)
    val alike = spelledAlike(owner.name, owner.fields.map(_.name), fields).orElse(spelledAlike(owner.name, added.map(_.name), methods.map(_.name)))
      .orElse(attributeAndMethod(owner, classes))
    val otherwise = added.find { own =>
        val named = methods.filter(_.name == own.name)
        named.nonEmpty && !named.find(_.parameters.size == own.parameters.size).exists(other =>
          other.kind == own.kind && shown(other.visibility) == shown(own.visibility))
      }
      .map(own => UnsupportedReason.OverridesOtherwise(own.name))
    val nothing = owner.methods.find(own => own.marksOverriding && !methods.exists(_.name == own.name)).map(own => UnsupportedReason.OverridesNothing(own.name))
    val open = Option.unless(lineage(owner, classes).takeWhile(_.abstraction != S.Abstraction.Concrete).exists(_.abstraction == S.Abstraction.Declared))(
        Lineage.effective(lineage(owner, classes), _.methods.filterNot(isConstructor), _.visibility, methodKey).find(_.isAbstract)).flatten
      .map(method => UnsupportedReason.AbstractMethodOpen(owner.name, method.name))
    alike.orElse(redeclared).orElse(otherwise).orElse(nothing).orElse(open).orElse(Option.when(owner.superclass.nonEmpty)(constructorReason(owner, classes)).flatten)
  }

  /** The first of the names `added` by `owner` that the shared tree takes for another one among the `inherited` ones, as it
    * tells names apart by their words alone.
    */
  private def spelledAlike(owner: String, added: Seq[String], inherited: Seq[String]): Option[UnsupportedReason] =
    added.flatMap(own => inherited.find(other => other != own && words(other) == words(own)).map(other =>
      UnsupportedReason.MembersSpelledAlike(owner, other, own))).headOption

  private def words(name: String): String = BeEntityName.fromCodeString(name).universalInterpretation()

  /** An attribute and a method of `owner`, its own or inherited, of one name, which Python keeps in one place unless their
    * visibility gives them different names there ([[shown]]).
    */
  private def attributeAndMethod(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Option[UnsupportedReason] = {
    val attributes = (owner.fields ++ inheritedFields(owner, classes)).map(field => (words(field.name), shown(field.visibility)) -> field.name).toMap
    (owner.methods.filterNot(isConstructor) ++ inheritedMethods(owner, classes)).flatMap(method =>
      attributes.get((words(method.name), shown(method.visibility))).map(UnsupportedReason.MembersSpelledAlike(owner.name, _, s"${method.name}()"))).headOption
  }

  /** Python writes package-visible members as public ones, and another visibility as another name. */
  private def shown(visibility: BeVisibility): BeVisibility = if visibility == BeVisibility.Package then BeVisibility.Public else visibility

  private def constructorReason(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Option[UnsupportedReason] = {
    val constructor = owner.methods.find(isConstructor)
    val starts = constructor.exists(startsWithSuper)
    val calls = owner.methods.flatMap(_.subtree).count(_.isInstanceOf[E.ConstructSuper])
    if calls != (if starts then 1 else 0) then Some(UnsupportedReason.SuperConstructorFirst)
    else Option.when(constructor.nonEmpty && !starts && constructing(lineage(owner, classes).tail).exists(_._2.parameters.nonEmpty))(
      UnsupportedReason.SuperConstructorMissing)
  }

  private def startsWithSuper(constructor: S.FunctionDef): Boolean =
    constructor.body.dropWhile(_.isInstanceOf[S.Comment]).headOption.exists {
      case S.Evaluate(_: E.ConstructSuper, _) => true
      case _ => false
    }

  /** Whether what `own` returns is what `overridden` promises: the same type, or a class deriving from it. */
  private def resultFits(own: S.FunctionDef, overridden: S.FunctionDef, classes: Map[String, S.ClassDef]): Boolean = {
    def result(method: S.FunctionDef) = method.returnType.filterNot(_ == NeutralType.Unit)

    (result(own), result(overridden)) match {
      case (Some(NeutralType.Named(actual)), Some(NeutralType.Named(wanted))) =>
        actual == wanted || classes.get(actual).exists(lineage(_, classes).exists(_.name == wanted))
      case (actual, wanted) => actual == wanted
    }
  }
}
