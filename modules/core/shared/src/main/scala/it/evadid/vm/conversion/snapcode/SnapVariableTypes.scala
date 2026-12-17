package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.binding.ParsedProgramBuilder
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.conversion.neutral.{NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType

/** Types of the project variables the meta information does not type, from the values the program assigns them (its
  * saved values included): numbers make a float, as in Snap; only truth values a bool, only text a str. A variable given
  * values of different types stays untyped, and a value that reads a variable still untyped gives no evidence yet.
  */
private[vm] object SnapVariableTypes {

  import SnapValueTypes.key

  /** The types `program` (lowered from `project` with `types`) gives the project's variables without a type in `typed`
    * (the meta information's), by Snap name.
    */
  def assigned(program: NeutralProgram, project: TurtleStitchProgramModel.Project, typed: Map[String, BeDataType],
      types: SnapValueTypes): Map[String, BeDataType] = {
    val names = project.variables.map(_.name.trim).filter(_.nonEmpty).distinct
    val untyped = names.filterNot(typed.contains).map(key).toSet

    def evidence(statements: Seq[NeutralStatement], scope: SnapValueTypes): Seq[(String, BeDataType)] = statements.flatMap {
      case function: S.FunctionDef => evidence(function.body, scope.withVariables(locals(function)))
      case assignment: S.Assign =>
        Option.when(!SnapScopes.names(assignment.value).exists(untyped))(key(assignment.name) -> scope.assigned(assignment.value)).toSeq
      case loop: S.For => (key(loop.variable) -> BeDataType.Numeric) +: evidence(loop.body, scope)
      case loop: S.ForEach => evidence(loop.body, scope)
      case branch: S.If => evidence(branch.thenBody, scope) ++ evidence(branch.elseBody, scope)
      case loop: S.While => evidence(loop.body, scope)
      case loop: S.Repeat => evidence(loop.body, scope)
      case _ => Nil
    }

    val found = evidence(program.statements, types).groupMap(_._1)(_._2)
    names.filterNot(typed.contains).flatMap { name =>
      found.get(key(name)).map(_.distinct).collect {
        case assignedTypes if assignedTypes.forall(SnapValueTypes.numbers) => name -> BeDataType.Numeric
        case Seq(single) if single == BeDataType.Boolean || single == BeDataType.String => name -> single
      }
    }.toMap
  }

  /** A function's parameters and the locals it declares, with their types. */
  private def locals(function: S.FunctionDef): Seq[(String, BeDataType)] = {
    def typed(hint: Option[NeutralType]) = hint.fold(BeDataType.AnyType)(ParsedProgramBuilder.dataType)

    val globals = function.body.collect { case S.Global(names) => names }.flatten.map(key).toSet
    function.parameters.map(parameter => parameter.name -> typed(parameter.typeHint)) ++ function.body.flatMap(_.subtree).collect {
      case S.Declare(name, hint, _, _) => name -> typed(Some(hint))
      case S.Assign(name, hint@Some(_), _, _) if !globals(key(name)) => name -> typed(hint)
    }
  }
}
