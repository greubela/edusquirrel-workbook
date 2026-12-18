package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.UnsupportedReason
import it.evadid.vm.conversion.neutral.{NeutralStatement, NeutralTree}
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType

/** Snap's source type constraints on a custom block's script variables, checked once its variables are typed: an
  * assignment that breaks one becomes an unsupported part with its reason, so it is reported where it is and a run stops
  * there ([type inference](../../../../../../../../../docs/type-inference.md), step 2).
  */
private[vm] object SnapTypeConstraints {

  import SnapValueTypes.key

  /** `function` (a custom block's) with each assignment that breaks a constraint replaced by an unsupported part:
    *  - a declared `int` takes only whole numbers: values Snap computes as whole, or loop counters with whole bounds;
    *  - an inferred type must fit every assignment.
    */
  def checked(function: S.FunctionDef, locals: Seq[(String, BeDataType)], headerTypes: Map[String, BeDataType],
      scope: SnapValueTypes): S.FunctionDef = {
    val localKeys = locals.map((name, _) => key(name)).toSet
    val declaredIntegers = locals.collect { case (name, _) if headerTypes.get(name).contains(BeDataType.Int) => key(name) }.toSet
    val nodes = function.body.flatMap(_.subtree)
    val counters = if declaredIntegers.isEmpty then Set.empty[String] else {
      val assigned = nodes.collect { case S.Assign(target, _, _, _) => key(target) }.toSet
      nodes.foldLeft(Set.empty[String]) {
        case (known, loop: S.For) if !assigned(key(loop.variable)) && scope.isWholeNumber(loop.start, known) && scope.isWholeNumber(loop.endInclusive, known) =>
          known + key(loop.variable)
        case (known, _) => known
      }
    }

    def broken(assignment: S.Assign): Option[UnsupportedReason] = assignment match {
      case S.Assign(target, _, value, _) if declaredIntegers(key(target)) && !scope.isWholeNumber(value, counters) =>
        Some(UnsupportedReason.WholeNumberVariable)
      case S.Assign(target, _, value, _) if localKeys(key(target)) && !headerTypes.contains(target) &&
        (scope.variable(target) == BeDataType.AnyType || !scope.variable(target).canTakeValuesFrom(scope.reported(value)).possibleWithoutSyntaxErrors) =>
        Some(UnsupportedReason.VariableTypeChanged)
      case _ => None
    }

    def statements(body: Seq[NeutralStatement]): Seq[NeutralStatement] = body.map {
      case assignment: S.Assign => broken(assignment).fold(assignment)(reason =>
        S.Unsupported(s"set ${assignment.name}", reason.english, unparsable = false, assignment.origin))
      case other => NeutralTree.withBodies(other)(statements)
    }

    function.copy(body = statements(function.body))
  }
}
