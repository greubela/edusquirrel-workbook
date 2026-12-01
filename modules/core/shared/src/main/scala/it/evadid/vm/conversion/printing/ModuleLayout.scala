package it.evadid.vm.conversion.printing

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.errors.{BeSingleLineComment, BeSourcePlaceholder}
import it.evadid.vm.code.errors.BeSourcePlaceholder.Role
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.types.{BeDataValueLiteral, BeScope}

/** Where printers place the parts of a program around its entry point.
  *
  * Python prints a called `def main()` and Java a `Main` class with a static `main`; both use this
  * split so they agree. Startup's variables are the program's (module) variables; the locals of `main` belong to
  * the program's entry function ([[EntryFunction]]). Classes, functions and module variables whose first assignment
  * is a literal stay at module level (Python) or become static members (Java). All other statements run, in order,
  * in `main`. Each module variable they assign is declared with its type at module level (`x: float`,
  * `static double x;`) unless the module already declares it, so both languages keep their type hints; Python's
  * `main` then declares those names `global`. Comments stay with the item that follows them, and classes come first
  * because structured sources hoist class definitions.
  */
object ModuleLayout {
  final case class Layout(module: Seq[BeExpression], main: Seq[BeExpression], mainVariables: Seq[BeDefineVariable])

  def of(program: BeStartProgram): Layout = {
    val body = program.startSequence.map(_.body).getOrElse(Nil)
    // Module items keep their preceding comments; `seen` holds names assigned so far, which stops
    // later literal assignments from being hoisted.
    final case class State(module: Vector[Vector[BeExpression]] = Vector.empty, main: Vector[BeExpression] = Vector.empty,
        comments: Vector[BeExpression] = Vector.empty, seen: Set[String] = Set.empty, declared: Set[String] = Set.empty) {
      def toModule(item: BeExpression, names: Set[String] = Set.empty): State =
        copy(module = module :+ (comments :+ item), comments = Vector.empty, seen = seen ++ names, declared = declared ++ names)
    }
    val state = body.foldLeft(State()) { (state, statement) => statement match {
      case comment: BeSingleLineComment => state.copy(comments = state.comments :+ comment)
      case _: BeDefineFunction | _: BeDefineClass => state.toModule(statement)
      // Types and members kept as written stand with the module's classes and functions.
      case declaration if BeSourcePlaceholder.keptAs(declaration).exists(role => role == Role.TypeDeclaration || role == Role.MemberDeclaration) =>
        state.toModule(declaration)
      case declaration: BeDefineVariable => state.toModule(declaration, Set(name(declaration)))
      case assignment @ BeAssignVariable(target, BeUseValue(_: BeDataValueLiteral, _)) if !state.seen(name(target)) =>
        state.toModule(assignment, Set(name(target)))
      case other => state.copy(main = state.main ++ state.comments :+ other, comments = Vector.empty,
        seen = state.seen ++ assigned(other).map(name))
    } }
    val mainStatements = state.main ++ state.comments
    val mainVariables = mainStatements.flatMap(assigned).distinctBy(name)
    val declarations = mainVariables.filterNot(variable => state.declared(name(variable))).map(_.copy(initValue = None))
    // Classes come first, as structured sources hoist class definitions; then the module variables with a literal or
    // no value, as Java lists its fields before its methods (defining a function runs nothing, so such an assignment
    // may precede it). A value that calls a function keeps its place after that function's definition.
    val (classes, others) = state.module.partition(_.lastOption.exists(item => item.isInstanceOf[BeDefineClass] ||
      BeSourcePlaceholder.keptAs(item).contains(Role.TypeDeclaration)))
    val (variables, functions) = others.partition(_.lastOption.exists {
      case BeAssignVariable(_, BeUseValue(_: BeDataValueLiteral, _)) => true
      case BeDefineVariable(_, _, None, _) => true
      case BeDefineVariable(_, _, Some(BeUseValue(_: BeDataValueLiteral, _)), _) => true
      case _ => false
    })
    Layout(classes.flatten ++ declarations ++ variables.flatten ++ functions.flatten, mainStatements, mainVariables)
  }

  def name(variable: BeDefineVariable): String = variable.name.getNameIn(English, NamingStyle.SnakeCase)

  /** Variables a statement writes, in source order: assignment targets and the counters of loops. */
  def assigned(statement: BeExpression): Seq[BeDefineVariable] = statement.subtree.collect {
    case BeAssignVariable(target, _) => target
    case loop: it.evadid.vm.code.controlStructures.BeFor => loop.variable
    case loop: it.evadid.vm.code.controlStructures.BeForEach => loop.variable
  }
}
