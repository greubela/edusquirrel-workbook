package it.evadid.vm.conversion.printing

import it.evadid.vm.naming.SourceNames
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction}
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.naming.BeEntityName

/** A program's entry function: a parameterless `main` that startup defines and calls once, as its last statement.
  *
  * Python's `def main()` + `main()`, Java's `main(String[] args)` and the `main` the Snap reader builds from the green
  * flag are this function, so its variables are locals of `main` and startup's are the program's (module) variables.
  * Snap has no functions to start a program: its writer dissolves the entry function into the green flag
  * ([[lowered]]), and its reader builds it again.
  */
private[conversion] object EntryFunction {
  private val mainName = BeEntityName.fromCodeString(SourceNames.entryFunction).universalInterpretation()

  def isMainName(name: BeEntityName): Boolean = name.universalInterpretation() == mainName

  private def isEntry(definition: BeDefineFunction): Boolean =
    definition.inputs.isEmpty && definition.functionTypeInfo.funcType == BeDefineFunction.Function &&
      isMainName(definition.functionTypeInfo.displayName)

  /** The entry function of `program`, if it has one. Calls bind by name, so the definition is found by its name: a
    * rewritten program may hold another copy of it in its call.
    */
  def of(program: BeStartProgram): Option[BeDefineFunction] = program.startSequence.flatMap { sequence =>
    val body = sequence.body
    val calledLast = body.lastOption.exists {
      case call: BeFunctionCall => call.target.isInstanceOf[BeCallTarget.Function] && isEntry(call.funcDef)
      case _ => false
    }
    // A redefined main (Python's later `def main()` replacing an earlier one) is no single entry function.
    Option(body.collect { case definition: BeDefineFunction if isEntry(definition) => definition }).collect { case Seq(only) => only }.filter { _ =>
      calledLast && sequence.subtree.count {
        case call: BeFunctionCall => call.target.isInstanceOf[BeCallTarget.Function] && isEntry(call.funcDef)
        case _ => false
      } == 1
    }
  }

  /** The class whose static, parameterless `main` startup calls last, when startup defines only classes before it: a
    * class started by its static `main`, as Python's `class Main` + `Main.main()`.
    */
  def entryClass(program: BeStartProgram): Option[BeDefineClass] = program.startSequence.flatMap { sequence =>
    val before = sequence.body.dropRight(1)
    sequence.body.lastOption.collect {
      case BeFunctionCall(BeCallTarget.StaticMethod(main), arguments) if arguments.isEmpty && main.inputs.isEmpty &&
        isMainName(main.functionTypeInfo.displayName) => main
    }.flatMap(main => before.collectFirst {
      case owner: BeDefineClass if main.functionTypeInfo.isMethodInClass.exists(_.name == owner.name) &&
        owner.methods.exists(method => method.functionTypeInfo.funcType == BeDefineFunction.StaticMethod &&
          method.inputs.isEmpty && isMainName(method.functionTypeInfo.displayName)) => owner
    }).filter(_ => before.forall {
      case _: BeDefineClass | _: BeSingleLineComment => true
      case _ => false
    })
  }

  /** `program` started at its startup function named `start` instead of at its first start, a function named one of
    * `first` (Java's later global scripts' starts `main2`, `main3`, … instead of the first one's, the entry function
    * `main` or `main1`): startup no longer calls `first` and calls `start` last, after all its definitions, so only that
    * function's main runs; the first start stays defined, uncalled. Without such a function (an empty start), startup
    * calls no main.
    */
  def startingAt(program: BeStartProgram, start: BeEntityName, first: Seq[BeEntityName]): BeStartProgram =
    if isMainName(start) then program
    else program.startSequence.fold(program) { sequence =>
      val replaced = first.map(_.universalInterpretation()).toSet
      val started = sequence.body.collect {
        case definition: BeDefineFunction if definition.universalName == start.universalInterpretation() => definition
      }.lastOption
      val rest = sequence.body.filterNot {
        case call: BeFunctionCall => call.target.isInstanceOf[BeCallTarget.Function] && call.arguments.isEmpty &&
          replaced(call.funcDef.universalName)
        case _ => false
      }
      BeStartProgram(Some(sequence.copy(body = rest ++ started.map(BeFunctionCall.fromDefinition(_, Map.empty)))))
    }

  /** `program` whose startup ends with a call of its function `name` (its last definition of that name): a main
    * method the program itself does not call ([[it.evadid.vm.conversion.MainEntry.called]]); unchanged without one.
    */
  def calling(program: BeStartProgram, name: BeEntityName): BeStartProgram = program.startSequence.fold(program) { sequence =>
    sequence.body.collect { case definition: BeDefineFunction if definition.universalName == name.universalInterpretation() => definition }
      .lastOption.fold(program)(main => BeStartProgram(Some(sequence.copy(body = sequence.body :+ BeFunctionCall.fromDefinition(main, Map.empty)))))
  }

  /** `program` without its entry function and the call of it, and that function's body: printers that start a program
    * with an entry point of their own (Java's `main(String[] args)`) run startup's other statements, then that body.
    */
  def split(program: BeStartProgram): (BeStartProgram, Seq[BeExpression]) =
    (program.startSequence, of(program)) match {
      case (Some(sequence), Some(main)) =>
        val rest = sequence.body.filterNot {
          case definition: BeDefineFunction => definition eq main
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

  /** `edited`, an edit of `original`'s [[lowered]] form (as Snap and the block editor show it), with `original`'s entry
    * function again: while the edit keeps the statements before the entry function's body, the statements after them
    * are that function's body, so its variables stay its locals. Otherwise the edit is startup code as it is.
    */
  def raised(original: BeStartProgram, edited: BeStartProgram): BeStartProgram = (of(original), split(original)._1.startSequence, edited.startSequence) match {
    case (Some(main), Some(before), Some(sequence)) if sequence.body.startsWith(before.body) =>
      val entry = main.copy(body = main.body.copy(body = sequence.body.drop(before.body.size)))
      BeStartProgram(Some(sequence.copy(body = before.body :+ entry :+ BeFunctionCall.fromDefinition(entry, Map.empty))))
    case (Some(main), None, Some(sequence)) =>
      val entry = main.copy(body = main.body.copy(body = sequence.body))
      BeStartProgram(Some(sequence.copy(body = List(entry, BeFunctionCall.fromDefinition(entry, Map.empty)))))
    case _ => edited
  }
}
