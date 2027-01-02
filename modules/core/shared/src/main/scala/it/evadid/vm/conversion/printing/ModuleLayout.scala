package it.evadid.vm.conversion.printing

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeNamedFunction, BeDefineVariable}
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach}
import it.evadid.vm.code.errors.{BeSingleLineComment, BeExpressionUnsupported}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeObjectCreation, BeUseValue}
import it.evadid.vm.conversion.{ClassHierarchy, DefinitionOrder}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.types.{BeDataValueLiteral, BeUseValueReference}

/** Where printers place the parts of a program around its entry point.
  *
  * Python prints a called `def main()` and Java a `Main` class with a static `main`; both use this
  * split so they agree. Startup's variables are the program's (module) variables; the locals of `main` belong to
  * the program's entry function ([[EntryFunction]]). The module holds startup's definitions in the order of
  * [[DefinitionOrder]], in source order, a superclass before the classes deriving from it: classes, functions, variables declared with their value or first assigned a
  * literal; Python and Java place them at module level or as static members. All other statements run, in order, in
  * `main`, also a variable's value that needs one of them. Each module variable they assign is declared with its type
  * at module level (`x: float`, `static double x;`, after the classes) unless the module already declares it, so both
  * languages keep their type hints; Python's `main` then declares those names `global`. Comments stay with the item
  * that follows them.
  */
private[conversion] object ModuleLayout {
  /** A class definition, or the source of a class without a shared form. */
  def isClass(statement: BeExpression): Boolean = statement match {
    case _: BeDefineClass | BeExpressionUnsupported.OfClass(_) => true
    case _ => false
  }

  final case class Layout(module: Seq[BeExpression], main: Seq[BeExpression], mainVariables: Seq[BeDefineVariable])

  def of(program: BeStartProgram): Layout = {
    val body = program.startSequence.map(_.body).getOrElse(Nil)
    // Each statement with the comments before it; comments after the last statement run in `main`.
    val (items, trailing) = body.foldLeft((Vector.empty[Vector[BeExpression]], Vector.empty[BeExpression])) {
      case ((done, comments), comment: BeSingleLineComment) => (done, comments :+ comment)
      case ((done, comments), statement) => (done :+ (comments :+ statement), Vector.empty)
    }
    val statements = superclassesFirst(items, ClassHierarchy.of(program)).foldLeft((Vector.empty[DefinitionOrder.Statement[Vector[BeExpression]]], Set.empty[String])) {
      case ((done, assignedBefore), item) =>
        val statement = definitionOrderOf(item, assignedBefore)
        (done :+ statement, assignedBefore ++ assigned(item.last).map(name))
    }._1
    val ordered = DefinitionOrder.of(statements)
    // A definition that stays among the script statements: a variable's value runs in `main`; classes and functions
    // have no place there and keep theirs in the module.
    val (stayingDefinitions, mainItems) = ordered.rest.map(item => item.last match {
      case BeDefineVariable(_, _, None) | _: BeDefineFunction | _: BeDefineClass => Left(item)
      case source: BeExpressionUnsupported if source.definition.nonEmpty => Left(item)
      case variable@BeDefineVariable(_, _, Some(value)) => Right(item.init :+ BeAssignVariable(variable.copy(initValue = None), value))
      case _ => Right(item)
    }).partitionMap(identity)
    val module = ordered.definitions ++ stayingDefinitions
    val mainStatements = mainItems.flatten ++ trailing
    val declared = module.map(_.last).collect {
      case variable: BeDefineVariable => name(variable)
      case BeAssignVariable(target, _) => name(target)
    }.toSet
    val mainVariables = mainStatements.flatMap(assigned).distinctBy(name)
    val declarations = mainVariables.filterNot(variable => declared(name(variable))).map(_.copy(initValue = None))
    // The declarations follow the classes, which their types may name.
    val (classes, others) = module.splitAt(module.lastIndexWhere(_.lastOption.exists(isClass)) + 1)
    Layout(classes.flatten ++ declarations ++ others.flatten, mainStatements, mainVariables)
  }

  /** `items` with each class that follows one deriving from it moved before that one: Java's classes know each other in any
    * order, Python's only those before them.
    */
  private def superclassesFirst(items: Vector[Vector[BeExpression]], hierarchy: ClassHierarchy): Vector[Vector[BeExpression]] =
    items.foldLeft(Vector.empty[Vector[BeExpression]]) { (done, item) =>
      val superclasses = item.last match {
        case owner: BeDefineClass => hierarchy.lineage(owner).tail.reverse.flatMap(superclass => items.find(_.last == superclass))
        case _ => Vector.empty
      }
      done ++ (superclasses :+ item).filterNot(next => done.exists(_ eq next))
    }

  /** A statement of startup (with its comments) as [[DefinitionOrder]] reads it: definitions are classes, functions,
    * variables declared, and assignments of a literal to a variable `assignedBefore` does not hold; a class's
    * definition-time names are its superclass's and those its attributes' values use.
    */
  private def definitionOrderOf(item: Vector[BeExpression], assignedBefore: Set[String]): DefinitionOrder.Statement[Vector[BeExpression]] = {
    def used(expressions: Seq[BeExpression]) = expressions.flatMap(_.subtree).collect {
      case BeUseValue(BeUseValueReference(variable), _) => name(variable)
      case BeAssignVariable(target, _) => name(target)
      case call: BeFunctionCall => callName(call)
      case creation: BeObjectCreation => entityName(creation.owner.name)
    }.toSet

    def calls(expressions: Seq[BeExpression]) = expressions.flatMap(_.subtree).collect { case call: BeFunctionCall => callName(call) }.toSet

    item.last match {
      case owner: BeDefineClass =>
        val values = owner.allAttributes.flatMap(_.initValue)
        DefinitionOrder.Statement(item, DefinitionOrder.Kind.Definition, used(values) ++ owner.superclass.map(superclass => entityName(superclass.name)),
          Set(entityName(owner.name)), calls(values))
      case BeExpressionUnsupported.OfClass(className) =>
        DefinitionOrder.Statement(item, DefinitionOrder.Kind.Definition, Set.empty, Set(entityName(className)), opaque = true)
      case source: BeExpressionUnsupported if source.definition.nonEmpty =>
        DefinitionOrder.Statement(item, DefinitionOrder.Kind.Definition, Set.empty, source.definition.map(definition => entityName(definition.name)).toSet,
          opaque = true)
      case function: BeNamedFunction =>
        DefinitionOrder.Statement(item, DefinitionOrder.Kind.Definition, Set.empty, Set(entityName(function.signature.name)))
      case variable: BeDefineVariable =>
        val values = variable.initValue.toSeq
        DefinitionOrder.Statement(item, DefinitionOrder.Kind.Definition, used(values), Set(name(variable)), calls(values))
      case BeAssignVariable(target, BeUseValue(_: BeDataValueLiteral, _)) if !assignedBefore(name(target)) =>
        DefinitionOrder.Statement(item, DefinitionOrder.Kind.Definition, Set.empty, Set(name(target)))
      case other =>
        val names = used(Seq(other))
        DefinitionOrder.Statement(item, DefinitionOrder.Kind.Script, names, names)
    }
  }

  private def entityName(entity: BeEntityName): String = entity.getNameIn(English, NamingStyle.SnakeCase)

  private def callName(call: BeFunctionCall): String = entityName(call.signature.name)

  def name(variable: BeDefineVariable): String = variable.name.getNameIn(English, NamingStyle.SnakeCase)

  /** Variables a statement writes, in source order: assignment targets and the variables of loops. */
  def assigned(statement: BeExpression): Seq[BeDefineVariable] = statement.subtree.collect {
    case BeAssignVariable(target, _) => target
    case loop: BeFor => loop.variable
    case loop: BeForEach => loop.variable
  }
}
