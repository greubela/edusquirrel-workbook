package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.layer.{SourceSpan, SourceText}
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.conversion.pythoncode.PythonWritingPatterns
import it.evadid.vm.execution.FunctionReference
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import it.evadid.vm.types.BeDataType

/** What a run that starts at a call of one of a program's functions ([[it.evadid.vm.execution.ProgramEntry.Call]])
  * executes before the call: the program's definitions in [[DefinitionOrder]], without its script statements, so that
  * the function finds the module variables, functions and classes it uses while the startup neither draws nor prints,
  * waits for input nor fails. Python as written is cut in its text ([[written]]), which both engines then read; any
  * other program in its shared tree ([[program]]), which the interpreter runs and Python is printed from.
  */
private[vm] object CallDefinitions {
  /** `state`, a program of Python modules only, with each script statement replaced by `pass`, so that the lines of the
    * rest keep their numbers. Its modules are read in the order the program runs them, as one namespace. `None` with a
    * line the grammar cannot read.
    */
  def written(state: ProgrammingStateTextBased): Option[ProgrammingStateTextBased] = {
    val modules = ProgrammingStateConverter.runOrder(state).map(module => state.copy(modules = Vector(module)))
    val read = modules.map(module => module.parsed.definitionStatements.map(_.map(statement =>
      statement.copy(value = module.modules.head.id -> statement.value))))
    Option.when(read.forall(_.nonEmpty)) {
      val scripted = DefinitionOrder.of(read.flatten.flatten).rest.groupMap(_._1)(_._2)
      state.copy(modules = state.modules.map(module =>
        module.copy(text = withoutStatements(module.text, scripted.getOrElse(module.id, Vector.empty)))))
    }
  }

  private def withoutStatements(text: String, statements: Vector[SourceSpan]): String =
    SourceText.replaced(text, statements.map(span =>
      (span.start, span.end, "pass" + "\n" * text.substring(span.start, span.end).count(_ == '\n'))))

  /** `state` with only the definitions of its startup, as printers place them at module level ([[ModuleLayout]]). */
  def program(state: ProgrammingStateBeExpression): ProgrammingStateBeExpression = state.expression match {
    case start: BeStartProgram =>
      val module = ModuleLayout.of(start).module
      // The statements themselves, whose places a reading knows; the layout also declares variables the script assigns.
      state.copy(expression = BeStartProgram(start.startSequence.map(sequence =>
        sequence.copy(body = sequence.body.filter(statement => module.exists(_ eq statement))))))
    case definition: BeDefineFunction => state.copy(expression = BeStartProgram(BeSequence.optionalBody(List(definition))))
    case _ => state
  }

  /** The Python expression by which a run calls `function` with `arity` values from module level, of `program`, the
    * definitions left: of overloads the one [[FunctionReference.definitionIn]] finds, a static method after its class
    * (`Zeichnung.koch`), named as `written` in the program, else as Python is printed, which names overloads apart.
    * `None` where the program does not define it.
    */
  def called(function: FunctionReference, arity: Int, program: BeExpression, written: Boolean): Option[String] = {
    def definitions(expression: BeExpression) = expression.subtree.collect { case definition: BeDefineFunction => definition }

    val defined = definitions(program)
    function.definitionIn(defined, arity).map { found =>
      // Renaming keeps the tree's shape, so the definitions stay in order.
      val signature = if written then found.signature
      else definitions(PythonWritingPatterns.OverloadsRenamed.rewrite(program, English).expression)(defined.indexWhere(_ eq found)).signature
      val name = if written then signature.name.spelling() else SourceNames.python(signature.name)
      signature.owner.fold(name) { owner =>
        val ownerName = if written then owner.name.spelling() else BeDataType.ClassType(owner.name).formatTypeForDisplay.getInLanguage(Python)
        s"$ownerName.$name"
      }
    }
  }
}
