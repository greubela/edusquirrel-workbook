package it.evadid.vm.conversion.printing

import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.naming.BeEntityName

/** A program's entry function: a parameterless `main` that startup defines and calls once, as its last statement.
  *
  * Python's `def main()` + `main()`, Java's `main(String[] args)` and the `main` the Snap reader builds from the green
  * flag are this function, so its variables are locals of `main` and startup's are the program's (module) variables.
  * Snap has no functions to start a program: its writer dissolves the entry function into the green flag
  * ([[lowered]]), and its reader builds it again.
  */
object EntryFunction {
  private val mainName = BeEntityName.fromCodeString("main").universalInterpretation()

  def isMainName(name: BeEntityName): Boolean = name.universalInterpretation() == mainName

  /** The entry function of `program`, if it has one. */
  def of(program: BeStartProgram): Option[BeDefineFunction] = program.startSequence.flatMap { sequence =>
    val body = sequence.body
    body.lastOption.collect {
      case call: BeFunctionCall if call.funcDef.inputs.isEmpty && isMainName(call.funcDef.functionTypeInfo.displayName) => call.funcDef
    }.filter { main =>
      body.exists {
        case definition: BeDefineFunction => definition == main
        case _ => false
      } && sequence.subtree.count {
        case call: BeFunctionCall => call.funcDef == main
        case _ => false
      } == 1
    }
  }

  /** `program` without its entry function and the call of it, and that function's body: printers that start a program
    * with an entry point of their own (Java's `main(String[] args)`) run startup's other statements, then that body.
    */
  def split(program: BeStartProgram): (BeStartProgram, Seq[it.evadid.vm.code.abstractions.BeExpression]) =
    (program.startSequence, of(program)) match {
      case (Some(sequence), Some(main)) =>
        val rest = sequence.body.filterNot {
          case definition: BeDefineFunction => definition == main
          case _ => false
        }.dropRight(1)
        (BeStartProgram(Some(sequence.copy(body = rest))), main.body.body.filterNot {
          case pass: BeSequence => pass.body.isEmpty
          case _ => false
        })
      case _ => (program, Nil)
    }

  /** `program` without an entry function that does nothing (Python's `def main(): pass` + `main()`, the form of an
    * empty program), so an empty program stays empty.
    */
  def withoutEmpty(program: BeStartProgram): BeStartProgram = split(program) match {
    case (rest, Nil) if of(program).nonEmpty => rest
    case _ => program
  }

  /** `program` with its entry function's body run by startup in place of the call: the entry function's variables
    * become the program's, as Snap keeps a program's variables.
    */
  def lowered(program: BeStartProgram): BeStartProgram = split(program) match {
    case (rest, body) if of(program).nonEmpty => BeStartProgram(rest.startSequence.map(sequence => sequence.copy(body = sequence.body ++ body)))
    case _ => program
  }
}
