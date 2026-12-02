package it.evadid.vm.conversion.javaexpression

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.parsed.ParsedProgramBuilder
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Java's binding: the neutral program of [[it.evadid.vm.pipeline.javacode.JavaToNeutral]] → shared expression tree. */
object JavaToExpression {
  /** The expression tree of Java's neutral program, binding library calls to the libraries `environment` provides.
    * Constructs without a shared form stay placeholders, as in Python; conversion to another language reports them with
    * their position ([[it.evadid.vm.conversion.ProgrammingStateDerivations]]).
    */
  def convert(neutral: NeutralProgram, environment: ProgrammingEnvironment): (ProgrammingStateBeExpression, ParsedProgramBuilder.Result) = {
    val built = ParsedProgramBuilder(Java, environment).build(neutral)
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

