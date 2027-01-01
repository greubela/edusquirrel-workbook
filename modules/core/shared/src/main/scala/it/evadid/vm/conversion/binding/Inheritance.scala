package it.evadid.vm.conversion.binding

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{Lineage, Messages, PatternInfo, StructureDefinition, StructureType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.neutral.{NeutralFunctionKind, NeutralStatement, NeutralType}
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.diagnostics.CodeLocation

/** What inheriting means in every language, read before the shared tree is built: which classes have a shared form, that a
  * class declares only what it adds to its superclass, and that a constructor of a class with a superclass calls the
  * superclass's constructor first. A class that inherits otherwise is unsupported, and so are the classes deriving from it.
  */
private[binding] object Inheritance {
  /** Relevant: written back, a Python constructor without `super().__init__()` has it first. Where a superclass has a
    * constructor, that one now runs too, which its message says.
    */
  val superConstructorWritten: PatternInfo = PatternInfo("super-constructor-written", relevant = true)
  /** The added call as the messages show it: an argument, since a template reads each `_` as a place for one. */
  private val addedCall = Messages.code("super().__init__()")

  /** `statements` as read, with the `reported` patterns and where they apply. */
  final case class Read(statements: Seq[NeutralStatement], reported: Seq[(PatternInfo, CodeLocation)])

  def read(statements: Seq[NeutralStatement]): Read = {
    val supported = withSupported(statements)(declarationReason)
    val classes = classesOf(supported)
    val called = for {
      owner <- supported.collect { case owner: S.ClassDef if owner.superclass.nonEmpty => owner }
      constructor <- owner.methods if isConstructor(constructor) && !startsWithSuper(constructor)
      span <- constructor.origin
    } yield superConstructorWritten.copy(description = inheritedConstructor(owner, classes).fold(
      Messages("SuperConstructorWritten", Messages.code(owner.name), addedCall))((holder, _) =>
      Messages("SuperConstructorRuns", Messages.code(owner.name), addedCall, Messages.code(holder.name)))) -> span
    Read(supported.map {
      case owner: S.ClassDef if owner.superclass.nonEmpty =>
        val inheritedNames = inheritedFields(owner, classes).map(_.name).toSet
        owner.copy(fields = owner.fields.filterNot(field => inheritedNames(field.name)), methods = owner.methods.map(method =>
          if isConstructor(method) && !startsWithSuper(method) then method.copy(body = S.Evaluate(E.ConstructSuper(Nil)) +: method.body) else method))
      case other => other
    }, called)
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
      overridden <- inheritedMethods(owner, classes).find(_.name == own.name)
    } yield own -> overridden

  private def classesOf(statements: Seq[NeutralStatement]): Map[String, S.ClassDef] =
    statements.collect { case owner: S.ClassDef => owner.name -> owner }.toMap

  private def isConstructor(method: S.FunctionDef): Boolean = method.kind == NeutralFunctionKind.Constructor

  private def inheritedFields(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Seq[S.Field] =
    lineage(owner, classes).tail.flatMap(_.fields).filter(_.visibility != BeVisibility.Private)

  private def inheritedMethods(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Seq[S.FunctionDef] =
    lineage(owner, classes).tail.flatMap(_.methods).filter(method => !isConstructor(method) && method.visibility != BeVisibility.Private)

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
    lineage(owner, classes).last.superclass.map(_ => UnsupportedReason.SuperclassUnknown(owner.superclass.mkString))

  private def declarationReason(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Option[UnsupportedReason] = {
    val inherited = inheritedFields(owner, classes).map(_.name).toSet
    val redeclared = owner.fields.find(field => field.assigned.isEmpty && inherited(field.name)).map(field => UnsupportedReason.AttributeRedeclared(field.name))
    val methods = inheritedMethods(owner, classes)
    val otherwise = owner.methods.filterNot(isConstructor).find(own => methods.exists(other => other.name == own.name &&
        (other.kind != own.kind || other.parameters.size != own.parameters.size || shown(other.visibility) != shown(own.visibility))))
      .map(own => UnsupportedReason.OverridesOtherwise(own.name))
    val nothing = owner.methods.find(own => own.marksOverriding && !methods.exists(_.name == own.name)).map(own => UnsupportedReason.OverridesNothing(own.name))
    redeclared.orElse(otherwise).orElse(nothing).orElse(Option.when(owner.superclass.nonEmpty)(constructorReason(owner, classes)).flatten)
  }

  /** Python writes package-visible members as public ones, and another visibility as another name. */
  private def shown(visibility: BeVisibility): BeVisibility = if visibility == BeVisibility.Package then BeVisibility.Public else visibility

  private def constructorReason(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Option[UnsupportedReason] = {
    val constructor = owner.methods.find(isConstructor)
    val starts = constructor.exists(startsWithSuper)
    val calls = owner.methods.flatMap(_.subtree).count(_.isInstanceOf[E.ConstructSuper])
    if calls != (if starts then 1 else 0) then Some(UnsupportedReason.SuperConstructorFirst)
    else Option.when(constructor.nonEmpty && !starts && inheritedConstructor(owner, classes).exists(_._2.parameters.nonEmpty))(
      UnsupportedReason.SuperConstructorMissing)
  }

  /** The constructor calling the superclass's runs, with the class declaring it. */
  private def inheritedConstructor(owner: S.ClassDef, classes: Map[String, S.ClassDef]): Option[(S.ClassDef, S.FunctionDef)] =
    lineage(owner, classes).tail.flatMap(holder => holder.methods.find(isConstructor).map(holder -> _)).headOption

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
