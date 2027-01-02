package it.evadid.vm.conversion.printing

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeSequence, BeTry}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.{BeReturn, BeThrow}
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.conversion.writing.WritingPattern
import it.evadid.vm.modules.ListFunctionality
import it.evadid.vm.types.{BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}

/** The variables of a program in a language whose blocks end what they declare (Java, Scala), while the shared tree, as
  * Python, keeps a function's variables until its end: which ones must be declared before a block, and whether they have a
  * value there. Variables are told apart by their names as the language spells them.
  */
private[conversion] final class BlockVariables(spelled: BeDefineVariable => String) {
  /** The undeclared variables the blocks of `statement` make that are needed outside the block that makes them: by
    * `later` statements, or by `statement` itself, in another block of it or in a loop's next pass.
    */
  def neededOutside(statement: BeExpression, later: Seq[BeExpression], declared: Set[String]): Seq[BeDefineVariable] = statement match {
    case _: BeDefineClass | _: BeDefineFunction => Nil
    case _ => setInside(statement).distinctBy(spelled).filter(variable => !declared(spelled(variable)) &&
      (needs(statement, spelled(variable)) || needs(BeSequence.optionalBody(later.toList), spelled(variable))))
  }

  /** The variables the blocks of `statement` set, a loop's own too. */
  def setInside(statement: BeExpression): Seq[BeDefineVariable] = statement.subtree.collect {
    case inner: BeSequence => inner.body.flatMap(assigned)
    case loop: BeFor => Seq(loop.variable)
    case loop: BeForEach => Seq(loop.variable)
  }.flatten.toSeq

  /** Whether every way through `expression` gives the variable `name` a value or leaves what stands around it. */
  def always(expression: BeExpression, name: String): Boolean = expression match {
    case sequence: BeSequence => sequence.body.exists(always(_, name))
    case BeIfElse(_, thenBody, elseBody) => always(thenBody, name) && always(elseBody, name)
    case BeTry(body, handlers) => always(body, name) && handlers.forall(handler => always(handler.body, name))
    case _: BeReturn | _: BeThrow => true
    case BeDefineVariable(_, _, None) => false
    case other => assigned(other).exists(spelled(_) == name)
  }

  def assigned(statement: BeExpression): Option[BeDefineVariable] = statement match {
    case BeAssignVariable(target, _) => Some(target)
    case defined: BeDefineVariable => Some(defined)
    case _ => None
  }

  /** Whether `expression` uses the variable `name` before giving it a value itself. */
  def needs(expression: BeExpression, name: String): Boolean = expression match {
    case BeUseValue(BeUseValueReference(variable), _) => spelled(variable) == name
    case sequence: BeSequence => sequence.body.find(statement => needs(statement, name) || gives(statement, name)).exists(needs(_, name))
    case loop: BeFor if spelled(loop.variable) == name => needs(loop.start, name) || needs(loop.end, name)
    case loop: BeForEach if spelled(loop.variable) == name => needs(loop.collection, name)
    case BeTry(body, handlers) => needs(body, name) || handlers.exists(handler => !handler.variable.exists(spelled(_) == name) && needs(handler.body, name))
    case other => other.children.exists(needs(_, name))
  }

  /** Whether a statement after `statement` finds the variable `name` with a value, or made by `statement`; a loop's
    * variable is, as [[keepingLoopVariables]] makes it before the loop.
    */
  private def gives(statement: BeExpression, name: String): Boolean = always(statement, name) || (statement match {
    case loop: BeFor => spelled(loop.variable) == name
    case loop: BeForEach => spelled(loop.variable) == name
    case other => assigned(other).exists(spelled(_) == name)
  })

  /** The statements of `sequence`, each loop whose variable later ones read, which Python keeps after the loop, after that
    * variable with a default, as such a language requires a value; the writer copies into it at each pass.
    */
  def keepingLoopVariables(sequence: BeSequence, declared: Set[String]): Seq[BeExpression] = {
    def usedAfter(loopVariable: BeDefineVariable, index: Int) = {
      val name = spelled(loopVariable)
      !declared(name) && !sequence.body.take(index).exists {
        case BeAssignVariable(assigned, _) => spelled(assigned) == name
        case defined: BeDefineVariable => spelled(defined) == name
        case _ => false
      } && sequence.body.drop(index + 1).exists(WritingPattern.mentions(_, name, spelled))
    }

    sequence.body.zipWithIndex.flatMap {
      case (loop: BeFor, index) if usedAfter(loop.variable, index) => Seq(BeAssignVariable(loop.variable, BeUseValue(BeDataValueLiteral("0"), None)), loop)
      case (loop: BeForEach, index) if usedAfter(loop.variable, index) =>
        val default = ListFunctionality.defaultItem(loop.variable.variableType).fold(BeUseValue(BeDataValueUnit(), None))(raw =>
          BeUseValue(BeDataValueLiteral(raw), None))
        Seq(BeAssignVariable(loop.variable, default), loop)
      case (statement, _) => Seq(statement)
    }
  }
}
