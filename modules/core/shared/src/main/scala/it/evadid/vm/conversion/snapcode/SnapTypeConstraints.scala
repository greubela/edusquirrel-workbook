package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.neutral.NeutralStatement
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType

/** Snap's source type constraints, checked at binding after project-variable inference has settled. */
private[vm] object SnapTypeConstraints {

  import SnapValueTypes.key

  final case class Definition(function: S.FunctionDef, locals: Seq[(String, BeDataType)],
      declaredTypes: Map[String, BeDataType], scope: SnapValueTypes) {
    def validate(): Unit = SnapTypeConstraints.validate(function.body, locals, declaredTypes, scope)
  }

  /** A declared `int` takes only whole numbers: values Snap computes as whole, or loop counters with whole bounds; an
    * inferred type must fit every assignment.
    */
  def validate(body: Seq[NeutralStatement], locals: Seq[(String, BeDataType)], headerTypes: Map[String, BeDataType], scope: SnapValueTypes): Unit = {
    val localKeys = locals.map((name, _) => key(name)).toSet
    val declaredIntegers = locals.collect { case (name, _) if headerTypes.get(name).contains(BeDataType.Int) => key(name) }.toSet
    val nodes = body.flatMap(_.subtree)
    val counters = if declaredIntegers.isEmpty then Set.empty[String] else {
      val assigned = nodes.collect { case S.Assign(target, _, _, _) => key(target) }.toSet
      nodes.foldLeft(Set.empty[String]) {
        case (known, loop: S.For) if !assigned(key(loop.variable)) && scope.isWholeNumber(loop.start, known) && scope.isWholeNumber(loop.endInclusive, known) =>
          known + key(loop.variable)
        case (known, _) => known
      }
    }
    nodes.foreach {
      case S.Assign(target, _, value, _) if declaredIntegers(key(target)) && !scope.isWholeNumber(value, counters) =>
        throw ProgrammingConversionException.unsupported(s"The script variable '${key(target)}' needs a whole-number value.")
      case S.Assign(target, _, value, _) if localKeys(key(target)) && !headerTypes.contains(target) &&
        (scope.variable(target) == BeDataType.AnyType || !scope.variable(target).canTakeValuesFrom(scope.reported(value)).possibleWithoutSyntaxErrors) =>
        throw ProgrammingConversionException.unsupported(s"The script variable '${key(target)}' has no single supported type.")
      case _ => ()
    }
  }

}
