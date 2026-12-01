package it.evadid.vm.conversion.printing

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
object EntryFunction {
  private val mainName = BeEntityName.fromCodeString("main").universalInterpretation()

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
    * Java entry class read as a class (`Main` with `mainIsModule = false`), as Python's `class Main` + `Main.main()`.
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
    }).filter(_ => before.forall(isClassLike))
  }

  /** A class, a comment or a type declaration kept as written ([[declaresType]]): what a program of classes holds. */
  def isClassLike(node: it.evadid.vm.code.abstractions.BeExpression): Boolean = node match {
    case _: BeDefineClass | _: BeSingleLineComment => true
    case other => declaresType(other)
  }

  private val typeDeclaration = "(?s)\\s*((@\\w+(\\([^)]*\\))?|public|protected|private|abstract|final|static|sealed|non-sealed|strictfp)\\s+)*(class|interface|enum|record)\\s+\\w+.*".r

  /** Whether `node` is a type declaration without a shared form, kept as written: a class inheriting from another, an
    * interface or an enum. It stands where classes stand.
    */
  def declaresType(node: it.evadid.vm.code.abstractions.BeExpression): Boolean = node match {
    case placeholder: it.evadid.vm.code.errors.BeSourcePlaceholder => typeDeclaration.matches(placeholder.originalSource)
    case _ => false
  }

  private val methodDeclaration =
    "(?s)\\s*((@\\w+(\\([^)]*\\))?|public|protected|private|abstract|final|static|synchronized|native|default)\\s+)*(<[^>]*>\\s*)?[\\w.<>\\[\\], ?]+\\s+\\w+\\s*\\(.*\\}\\s*".r
  private val statementKeywords = Set("return", "new", "throw", "else", "case", "yield", "assert")

  /** Whether `node` is a Java method kept as written (varargs, overloads, generics): it stands where functions stand. */
  def declaresFunction(node: it.evadid.vm.code.abstractions.BeExpression): Boolean = node match {
    case placeholder: it.evadid.vm.code.errors.BeSourcePlaceholder =>
      placeholder.parsedFromLanguage.contains(it.evadid.core.datastructures.language.AppLanguage.Java) &&
        methodDeclaration.matches(placeholder.originalSource) && !statementKeywords(placeholder.originalSource.trim.takeWhile(_.isLetter))
    case _ => false
  }

  /** `program` without its entry function and the call of it, and that function's body: printers that start a program
    * with an entry point of their own (Java's `main(String[] args)`) run startup's other statements, then that body.
    */
  def split(program: BeStartProgram): (BeStartProgram, Seq[it.evadid.vm.code.abstractions.BeExpression]) =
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
