package it.evadid.vm.conversion.binding

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable, BeDependency}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.conversion.binding.ParsedProgramBuilder
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Java's binding: the neutral program of [[it.evadid.vm.conversion.javacode.JavaToNeutral]] → shared expression tree. */
private[conversion] object JavaToExpression {
  /** The expression tree of Java's neutral program, binding library calls to the libraries of `dependencies`.
    * Constructs without a shared form stay placeholders, as in Python; conversion to another language reports them with
    * their position ([[it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage]]).
    */
  def convert(neutral: NeutralProgram, dependencies: Set[BeDependency]): (ProgrammingStateBeExpression, ParsedProgramBuilder.Result) = {
    val built = ParsedProgramBuilder(Java).build(neutral, dependencies)
    val body = built.expression.body
    val methods = body.collect { case definition: BeDefineFunction => definition.functionTypeInfo.displayName }.toSet
    // Java initializes fields in order, with all static methods already in scope.
    val (beforeInitializer, fromInitializer) = body.span {
      case BeDefineVariable(_, _, Some(value), _) => !value.subtree.exists {
        case BeFunctionCall(BeCallTarget.Function(definition), _) => methods(definition.functionTypeInfo.displayName)
        case _ => false
      }
      case _ => true
    }
    val (functions, statements) = fromInitializer.partition(_.isInstanceOf[BeDefineFunction])
    val ordered = if functions.isEmpty then built else
      built.copy(expression = built.expression.copy(body = beforeInitializer ++ functions ++ statements))
    ProgrammingStateBeExpression.of(BeStartProgram(ordered.expression)) -> ordered
  }

}

