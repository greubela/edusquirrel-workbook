package it.evadid.vm.conversion.scalacode

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{Lineage, Program}

/** An attribute or a method of a class: its type or result type, as far as the source shows it, whether it belongs to the
  * class itself (a member of its companion object) and who sees it.
  */
private[conversion] final case class ScalaMemberFacts(scalaType: Option[ScalaType], isStatic: Boolean, visibility: BeVisibility)

/** A class with its companion object: its superclass, attributes by name and methods by name and number of parameters. */
private[conversion] final case class ScalaClassFacts(name: String, superclass: Option[String], attributes: Map[String, ScalaMemberFacts],
    methods: Map[(String, Int), ScalaMemberFacts])

/** What a Scala program declares, for the lowering's lookups: its classes, and the functions and variables of its module
  * code with their types. A variable or function without a written type has the one of its value, where
  * [[ScalaExpressionTypes]] shows it.
  */
private[conversion] final case class ScalaProgramFacts(classes: Map[String, ScalaClassFacts], functions: Map[(String, Int), Option[ScalaType]],
    variables: Map[String, Option[ScalaType]]) {
  /** These facts and those of the program's `other` modules. */
  def ++(other: ScalaProgramFacts): ScalaProgramFacts = ScalaProgramFacts(classes ++ other.classes, functions ++ other.functions, variables ++ other.variables)

  /** The class `name` and those it inherits from, nearest first. */
  private def lineage(name: String): Vector[ScalaClassFacts] =
    Lineage.of[String](name, identity, classes.get(_).flatMap(_.superclass).toSeq).flatMap(classes.get)

  private def member(owner: String)(of: ScalaClassFacts => Option[ScalaMemberFacts]): Option[(String, ScalaMemberFacts)] =
    Lineage.members(lineage(owner), (holder: ScalaClassFacts) => of(holder).map(holder.name -> _).toSeq, _._2.visibility).headOption

  /** The attribute `name` of the class `owner`, its own or an inherited one, with the class that has it. */
  def attribute(owner: String, name: String): Option[(String, ScalaMemberFacts)] = member(owner)(_.attributes.get(name))

  /** The method `name` of the class `owner` with `arity` parameters, else any of that name. */
  def method(owner: String, name: String, arity: Int): Option[(String, ScalaMemberFacts)] =
    member(owner)(_.methods.get(name -> arity)).orElse(member(owner)(_.methods.collectFirst { case ((`name`, _), found) => found }))

  /** Whether some class has an attribute `name`. */
  def isAttribute(name: String): Boolean = classes.values.exists(_.attributes.contains(name))

  /** Whether some class has a method `name` with `arity` parameters. */
  def isMethod(name: String, arity: Int): Boolean = classes.values.exists(_.methods.contains(name -> arity))

  def isFunction(name: String): Boolean = functions.keysIterator.exists(_._1 == name)
}

private[conversion] object ScalaProgramFacts {
  val empty: ScalaProgramFacts = ScalaProgramFacts(Map.empty, Map.empty, Map.empty)

  def visibility(modifiers: Vector[ScalaModifier]): BeVisibility =
    if modifiers.contains(ScalaModifier.Private) then BeVisibility.Private
    else if modifiers.contains(ScalaModifier.Protected) then BeVisibility.Protected else BeVisibility.Public

  /** A class without an access modifier is the program's own, as Python's classes are. */
  def classVisibility(modifiers: Vector[ScalaModifier]): BeVisibility = visibility(modifiers) match {
    case BeVisibility.Public => BeVisibility.Package
    case other => other
  }

  /** The parameters of `owner`'s constructor its methods read, which the class keeps as attributes of its own. */
  def kept[P](owner: ScalaClassDef[P]): Vector[ScalaParameter[P]] = owner.parameters.filter(parameter => parameter.attribute.isEmpty && owner.members.exists {
    case method: ScalaFunctionDef[P] => !method.parameters.exists(_.name == parameter.name) && method.body.exists(_.subtree.exists {
      case ScalaName(_, name) => name == parameter.name
      case ScalaCall(_, None, name, _, _, _) => name == parameter.name
      case _ => false
    })
    case _ => false
  })

  /** The declarations of `program`, read in source order, so that a type may follow from the ones before it. */
  def of[P](program: Program[ScalaUnit[P]]): ScalaProgramFacts = {
    val statements = program.globalCode.flatMap(_.statements)
    val definitions = statements.collect { case owner: ScalaClassDef[P] => owner }.groupBy(_.name)
    val written = definitions.map((name, parts) => name -> ScalaClassFacts(name,
      parts.filter(_.kind == ScalaClassKind.Class).flatMap(_.parents.headOption).headOption.map(_.scalaType.spelling), Map.empty, Map.empty))
    val named = ScalaProgramFacts(written, statements.collect { case function: ScalaFunctionDef[P] => (function.name, function.parameters.size) -> function.returnType }.toMap,
      statements.collect { case variable: ScalaVariableDef[P] => variable.name -> variable.scalaType }.toMap)

    def typed(facts: ScalaProgramFacts, owner: Option[String], parameters: Seq[ScalaParameter[P]], declared: Option[ScalaType], value: Option[ScalaExpression[P]]) =
      declared.orElse(value.flatMap(ScalaExpressionTypes(facts).of(_, parameters.map(parameter => parameter.name -> parameter.scalaType).toMap, owner)))

    /** A function's result: as written, else what its one returned value shows. */
    def result(facts: ScalaProgramFacts, owner: Option[String], function: ScalaFunctionDef[P]) = typed(facts, owner, function.parameters, function.returnType,
      function.statements.filterNot(_.isTrivia) match {
        case Vector(ScalaReturn(_, value)) => value
        case _ => None
      })

    def member(facts: ScalaProgramFacts, owner: ScalaClassDef[P], statement: ScalaStatement[P]): ScalaProgramFacts = {
      val isStatic = owner.kind == ScalaClassKind.Object

      def updated(change: ScalaClassFacts => ScalaClassFacts) = facts.copy(classes = facts.classes.updatedWith(owner.name)(_.map(change)))

      statement match {
        case variable: ScalaVariableDef[P] =>
          val found = ScalaMemberFacts(typed(facts, Some(owner.name), owner.parameters, variable.scalaType, variable.value), isStatic, visibility(variable.modifiers))
          updated(holder => holder.copy(attributes = holder.attributes.updated(variable.name, found)))
        case function: ScalaFunctionDef[P] =>
          val found = ScalaMemberFacts(result(facts, Some(owner.name), function), isStatic, visibility(function.modifiers))
          updated(holder => holder.copy(methods = holder.methods.updated(function.name -> function.parameters.size, found)))
        case _ => facts
      }
    }

    statements.foldLeft(named) {
      case (facts, owner: ScalaClassDef[P]) =>
        val parameters = (owner.parameters.filter(_.attribute.nonEmpty).map(parameter => parameter -> visibility(parameter.modifiers)) ++ kept(owner).map(_ -> BeVisibility.Private))
          .map((parameter, seen) => parameter.name -> ScalaMemberFacts(Some(parameter.scalaType), isStatic = false, seen))
        val constructed = facts.copy(classes = facts.classes.updatedWith(owner.name)(_.map(holder => holder.copy(attributes = holder.attributes ++ parameters))))
        // Methods may be called before they are defined, so those with a written result are known first.
        val (methods, others) = owner.members.partition(_.isInstanceOf[ScalaFunctionDef[?]])
        (methods ++ others ++ methods).foldLeft(constructed)(member(_, owner, _))
      case (facts, variable: ScalaVariableDef[P]) => facts.copy(variables = facts.variables.updated(variable.name, typed(facts, None, Nil, variable.scalaType, variable.value)))
      case (facts, function: ScalaFunctionDef[P]) => facts.copy(functions = facts.functions.updated(function.name -> function.parameters.size, result(facts, None, function)))
      case (facts, _) => facts
    }
  }
}
