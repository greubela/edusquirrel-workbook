package it.evadid.vm.conversion.binding

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.modules.SetFunctionality
import it.evadid.vm.types.BeDataType.SetType
import it.evadid.vm.types.BeUseValueReference

/** The set algebra in a block's bound statements: only the whole value of an assignment to a variable
  * ([[SetFunctionality.placed]]), the form Java writes as a copy and an in-place change.
  */
private[binding] object SetAlgebraStatements {
  /** A copy of a set followed by an in-place change of the copy (Java's `c = new LinkedHashSet<>(a); c.addAll(b);`, also
    * Python's `c = set(a)` and `c.update(b)`) is the one assignment `c = a | b` (`&` for `retainAll`, `-` for
    * `removeAll`) where that is placed.
    */
  def joined(statements: List[BeExpression]): List[BeExpression] = statements match {
    case (copy@BeAssignVariable(target, source: BeFunctionCall)) :: (change: BeFunctionCall) :: rest
      if source.funcDef.intrinsic.contains(BeIntrinsic.SetFrom) && changes(change, target.name.universalInterpretation()) =>
      SetFunctionality.algebra.collectFirst { case (operation, inPlace) if change.funcDef.intrinsic.contains(inPlace) => operation }
        .flatMap(operation => SetFunctionality.bound(operation, source.arguments.head, change.arguments).toOption)
        .filter(joint => source.arguments.head.staticInformationExpression.staticType.isInstanceOf[SetType] && SetFunctionality.placed(target, joint))
        .fold(copy :: joined(change :: rest))(joint => BeAssignVariable(target, joint) :: joined(rest))
    case first :: rest => first :: joined(rest)
    case Nil => Nil
  }

  /** Whether `call` is an in-place operation on the variable `name`. */
  private def changes(call: BeFunctionCall, name: String): Boolean = call.target.receiver.exists {
    case BeUseValue(BeUseValueReference(variable), _) => variable.name.universalInterpretation() == name
    case _ => false
  }

  /** `statements` with set algebra that is not [[SetFunctionality.placed]] unsupported, kept as `written`. */
  def placed(statements: List[BeExpression], language: ProgrammingLanguage, written: BeExpression => String): List[BeExpression] =
    statements.map { statement =>
      val operations = statement.subtree.count(SetFunctionality.isAlgebra)
      val assigned = statement.subtree.count {
        case BeAssignVariable(target, value) => SetFunctionality.placed(target, value)
        case _ => false
      }
      if operations == assigned then statement
      else BeExpression.rewritten(statement) {
        case assignment@BeAssignVariable(target, value) if SetFunctionality.placed(target, value) => assignment
        case call: BeFunctionCall if SetFunctionality.isAlgebra(call) =>
          BeExpressionUnsupported(written(call), Some(language), UnsupportedReason.SetAlgebraPlacement)
      }
    }
}
