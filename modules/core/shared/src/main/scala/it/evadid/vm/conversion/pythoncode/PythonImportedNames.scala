package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.dependencies.PythonLibraryModule
import it.evadid.vm.conversion.layer.Phase.Normalized
import it.evadid.vm.conversion.layer.{Origin, PatternId}

/** A module whose library imports are in the form Eva writes ([[PythonLibraryModule.importLine]]) and which calls what
  * they give it by its full name: with `from math import sqrt`, `from math import *` or `import math as m`, `sqrt(2)` and
  * `m.sqrt(2)` are `math.sqrt(2)` after `import math`. A name the program binds itself is its own, in the scope it does.
  */
private[pythoncode] object PythonImportedNames {
  private type Node = PythonAstElement[Normalized]
  private type Statement = PythonStatement[Normalized]

  /** The libraries' modules `statement` imports, each with the names it gives the program and their full names; none for
    * a statement that imports other modules, too.
    */
  private def imported(statement: Node): Option[Vector[(PythonLibraryModule, Vector[(String, Seq[String])])]] = statement match {
    case PythonImport(_, first, alias, others) =>
      val modules = ((first -> alias) +: others).map((name, as) =>
        PythonLibraryModule.of(name).map(module => module -> Vector(as.getOrElse(name) -> Seq(name))))
      Option.when(modules.forall(_.nonEmpty))(modules.flatten)
    case statement: PythonImportFrom[Normalized] if statement.level == 0 => PythonLibraryModule.of(statement.module).map(module =>
      Vector(module -> (if statement.importAll then module.offered.toVector.map(name => name -> module.written(name))
      else statement.written.map((written, name) => written -> module.written(name)))))
    case _ => None
  }

  /** Whether `statement` imports `modules` in the form Eva writes. */
  private def canonical(statement: Node, modules: Vector[PythonLibraryModule]): Boolean = (statement, modules) match {
    case (PythonImport(_, _, None, Vector()), Vector(module)) => module.classes.isEmpty
    case (PythonImportFrom(_, _, names, false, _, aliases), Vector(module)) => aliases.isEmpty && module.classes.nonEmpty && names == module.classes
    case _ => false
  }

  private def written(module: PythonLibraryModule, origin: Origin): Statement =
    if module.classes.isEmpty then PythonImport(origin, module.file.name) else PythonImportFrom(origin, module.file.name, module.classes, importAll = false)

  private def subtree(node: Node): Iterator[Node] =
    Iterator.single(node) ++ node.children.iterator.collect { case child: PythonAstElement[Normalized] @unchecked => child }.flatMap(subtree)

  /** The import statements of `module` in another form. */
  def others(module: PythonModule[Normalized]): Vector[Node] =
    subtree(module).filter(statement => imported(statement).exists(found => !canonical(statement, found.map(_._1)))).toVector

  /** What names mean at a place: the full names of imported ones, and the names the program binds itself there. */
  private final case class Scope(names: Map[String, Seq[String]], own: Set[String] = Set.empty) {
    def binding(more: Set[String]): Scope = copy(own = own ++ more)

    /** The full name of `name`; none where the program binds it, or the module it would be written with. */
    def full(name: String): Option[Seq[String]] = names.get(name).filterNot(path => own(name) || own(path.head))
  }

  def apply(module: PythonModule[Normalized], step: PatternId): PythonModule[Normalized] = {
    val found = subtree(module).toVector.flatMap(imported).flatten
    val scope = Scope(found.flatMap(_._2).toMap,
      PythonBindings.inScope(module.statements.filter(imported(_).isEmpty)) ++ PythonBindings.globalAnywhere(module.statements))
    module.copy(statements = statements(module.statements, scope)(using step))
  }

  /** `all` rewritten, each library imported once. */
  private def statements(all: Vector[Statement], scope: Scope)(using step: PatternId): Vector[Statement] =
    all.foldLeft((Vector.empty[Statement], Set.empty[String])) { case ((done, known), statement) =>
      imported(statement) match {
        case Some(found) =>
          val modules = found.map(_._1).filterNot(module => known(module.file.name)).distinct
          val kept = if canonical(statement, modules) then Vector(statement) else modules.map(written(_, statement.origin.replacedBy(step)))
          (done ++ kept, known ++ modules.map(_.file.name))
        case None => (done :+ node(statement, scope).asInstanceOf[Statement], known)
      }
    }._1

  private def node(value: Node, scope: Scope)(using step: PatternId): Node = {
    def inside(scope: Scope): Node => Node = node(_, scope)

    value match {
      case block: PythonBlock[Normalized] => block.copy(statements = statements(block.statements, scope))
      case function: PythonFunctionDef[Normalized] =>
        val body = function.body.statements
        val local = scope.binding(function.parameters.map(_.name).toSet ++ (PythonBindings.inScope(body) -- PythonBindings.global(body)))
        PythonAstRewrite.children(function, {
          case parameter: PythonParameter[Normalized] => node(parameter, scope)
          case other => node(other, local)
        })
      case owner: PythonClassDef[Normalized] =>
        val own = scope.binding(PythonBindings.inScope(owner.body.statements))
        PythonAstRewrite.children(owner, {
          // A method does not see the names of its class.
          case body: PythonBlock[Normalized] => body.copy(statements = body.statements.map(member =>
            node(member, if member.isInstanceOf[PythonFunctionDef[?]] then scope else own).asInstanceOf[Statement]))
          case other => node(other, scope)
        })
      case lambda: PythonLambda[Normalized] => PythonAstRewrite.children(lambda, inside(scope.binding(lambda.parameters.map(_.name).toSet)))
      case comprehension: PythonComprehension[Normalized] => PythonAstRewrite.children(comprehension, inside(scope.binding(PythonBindings.inClauses(comprehension))))
      case PythonAttribute(origin, PythonName(_, owner), name) if scope.full(owner).exists(path => path.size == 1 && PythonLibraryModule.of(path.head).exists(_.classes.contains(name))) =>
        PythonName(origin.replacedBy(step), name)
      case PythonName(origin, name) => scope.full(name).filter(_ != Seq(name)).fold(value) {
        case Seq(alone) => PythonName(origin.replacedBy(step), alone)
        case path => path.tail.foldLeft[PythonExpression[Normalized]](PythonName(origin.replacedBy(step), path.head))(PythonAttribute(origin.replacedBy(step), _, _))
      }
      case other => PythonAstRewrite.children(other, inside(scope))
    }
  }
}
