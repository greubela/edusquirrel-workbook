package it.evadid.vm.conversion.writing

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeTry}
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeUseValueReference

/** Gives variables of a function's body the names a writer needs them under, where they are read and set. */
private[conversion] object VariableRenaming {
  def named(variable: BeDefineVariable, renamed: Map[BeEntityName, BeEntityName]): BeDefineVariable =
    renamed.get(variable.name).fold(variable)(name => variable.copy(name = name))

  /** `node` with the variables of the names `renamed` under their new ones. */
  def apply(node: BeExpression, renamed: Map[BeEntityName, BeEntityName]): BeExpression = {
    def rename(variable: BeDefineVariable) = named(variable, renamed)

    BeExpression.withChildren(node)(apply(_, renamed)) match {
      case BeUseValue(BeUseValueReference(variable), context) => BeUseValue(BeUseValueReference(rename(variable)), context.map(rename))
      case assignment: BeAssignVariable => assignment.copy(target = rename(assignment.target))
      case loop: BeFor => loop.copy(variable = rename(loop.variable))
      case loop: BeForEach => loop.copy(variable = rename(loop.variable))
      case attempt: BeTry => attempt.copy(handlers = attempt.handlers.map(handler => handler.copy(variable = handler.variable.map(rename))))
      case other => other
    }
  }
}
