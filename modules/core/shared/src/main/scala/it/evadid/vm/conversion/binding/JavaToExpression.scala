package it.evadid.vm.conversion.binding

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}

/** Java's part of binding ([[ParsedProgramBuilder.arranged]]): the neutral program of
  * [[it.evadid.vm.conversion.javacode.JavaToNeutral]] bound as Java runs it. Constructs without a shared form stay
  * placeholders, as in Python; conversion to another language reports them with their position
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage]]).
  */
private[conversion] object JavaToExpression {
  /** The bound top-level `statements` of a Java part in the order Java runs them: Java initializes fields in order, with
    * all static methods already in scope, so the methods come before the first field whose initializer calls one.
    */
  def arranged(statements: List[BeExpression]): List[BeExpression] = {
    val methods = statements.collect { case definition: BeDefineFunction => definition.functionTypeInfo.displayName }.toSet
    val (beforeInitializer, fromInitializer) = statements.span {
      case BeDefineVariable(_, _, Some(value), _) => !value.subtree.exists {
        case BeFunctionCall(BeCallTarget.Function(definition), _) => methods(definition.functionTypeInfo.displayName)
        case _ => false
      }
      case _ => true
    }
    val (functions, rest) = fromInitializer.partition(_.isInstanceOf[BeDefineFunction])
    beforeInitializer ++ functions ++ rest
  }
}
