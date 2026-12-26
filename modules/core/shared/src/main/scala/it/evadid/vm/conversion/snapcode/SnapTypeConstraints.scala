package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.UnsupportedReason
import it.evadid.vm.conversion.neutral.{NeutralStatement, NeutralTree}
import it.evadid.vm.conversion.neutral.NeutralStatement as S

/** Snap's source type constraint on a custom block's script variables declared `int`: an assignment that breaks it
  * becomes an unsupported part with its reason, so it is reported where it is and a run stops there. It needs Snap's
  * knowledge of whole numbers ([[SnapValueTypes.isWholeNumber]]); a variable whose values disagree is reported by binding
  * ([type inference](../../../../../../../../../docs/architecture/type-inference.md), steps 2 and 4).
  */
private[vm] object SnapTypeConstraints {

  import SnapValueTypes.key

  /** `function` (a custom block's) with each assignment to one of its `declaredIntegers` (keys) that is not a whole
    * number replaced by an unsupported part: whole numbers are values Snap computes as whole, or loop counters with
    * whole bounds, read with the types `scope` declares.
    */
  def checked(function: S.FunctionDef, declaredIntegers: Set[String], scope: SnapValueTypes): S.FunctionDef =
    if declaredIntegers.isEmpty then function else {
      val nodes = function.body.flatMap(_.subtree)
      val assigned = nodes.collect { case S.Assign(target, _, _, _) => key(target) }.toSet
      val counters = nodes.foldLeft(Set.empty[String]) {
        case (known, loop: S.For) if !assigned(key(loop.variable)) && scope.isWholeNumber(loop.start, known) && scope.isWholeNumber(loop.endInclusive, known) =>
          known + key(loop.variable)
        case (known, _) => known
      }

      def statements(body: Seq[NeutralStatement]): Seq[NeutralStatement] = body.map {
        case S.Assign(target, _, value, origin) if declaredIntegers(key(target)) && !scope.isWholeNumber(value, counters) =>
          S.Unsupported(s"set $target", UnsupportedReason.WholeNumberVariable.english, unparsable = false, origin)
        case other => NeutralTree.withBodies(other)(statements)
      }

      function.copy(body = statements(function.body))
    }
}
