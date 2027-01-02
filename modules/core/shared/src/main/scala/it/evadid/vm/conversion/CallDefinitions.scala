package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSourcePlaceholder}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.BeAssignVariable
import it.evadid.vm.conversion.layer.{SourceSpan, SourceText}
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.conversion.pythoncode.PythonWritingPatterns
import it.evadid.vm.execution.FunctionReference
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import it.evadid.vm.types.BeDataType

/** What a run that starts at a call of one of a program's functions ([[it.evadid.vm.execution.ProgramEntry.Call]])
  * executes before the call: the program's definitions, as [[DefinitionOrder]] tells them from its script statements, so
  * that the function finds the module variables, functions and classes it uses without the startup's drawing, printing
  * and waiting for input. Definitions do run: the values of module variables and the bodies of classes. Python as written is cut in its text ([[written]]), which both engines then read; any
  * other program in its shared tree ([[program]]), which the interpreter runs and Python is printed from.
  */
private[vm] object CallDefinitions {
  /** `state`, a program of Python modules only, with each statement [[DefinitionOrder.leftOut]] names replaced by `pass`, so
    * that the lines of the rest keep their numbers. Its modules are read in the order the program runs them, as one namespace. `None` with a
    * line the grammar cannot read.
    */
  def written(state: ProgrammingStateTextBased): Option[ProgrammingStateTextBased] = {
    val modules = ProgrammingStateConverter.runOrder(state).map(module => state.copy(modules = Vector(module)))
    val read = modules.map(module => module.parsed.definitionStatements.map(_.map(statement =>
      statement.copy(value = module.modules.head.id -> statement.value))))
    Option.when(read.forall(_.nonEmpty)) {
      val leftOut = DefinitionOrder.leftOut(read.flatten.flatten).groupMap(_._1)(_._2)
      state.copy(modules = state.modules.map(module =>
        module.copy(text = withoutStatements(module.text, leftOut.getOrElse(module.id, Vector.empty)))))
    }
  }

  /** `pass` stands after the lines of its statement, as another one may follow on the last of them (`penup(); goto(0, 0)`). */
  private def withoutStatements(text: String, statements: Vector[SourceSpan]): String =
    SourceText.replaced(text, statements.map(span =>
      (span.start, span.end, "\n" * text.substring(span.start, span.end).count(_ == '\n') + "pass")))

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

  /** `state`, the definitions left ([[program]]), without the module variables and static attributes whose value has no
    * shared form (`static Random random = new Random()`): Python raises for such a value where the module runs, a call
    * only where it uses the variable, as the interpreter does.
    */
  def printed(state: ProgrammingStateBeExpression): ProgrammingStateBeExpression = {
    def unsupported(value: BeExpression) = value.subtree.exists(_.isInstanceOf[BeSourcePlaceholder])

    state.expression match {
      case start: BeStartProgram => state.copy(expression = BeStartProgram(start.startSequence.map(sequence => sequence.copy(body = sequence.body.flatMap {
        case BeDefineVariable(_, _, Some(value)) if unsupported(value) => None
        case BeAssignVariable(_, value) if unsupported(value) => None
        case owner: BeDefineClass if owner.staticAttributes.exists(_.initValue.exists(unsupported)) =>
          Some(owner.copy(staticAttributes = owner.staticAttributes.filterNot(_.initValue.exists(unsupported))))
        case definition => Some(definition)
      }))))
      case _ => state
    }
  }

  /** The Python expression by which a run calls `function` with `arity` values from module level, of `program`, the
    * definitions left: of overloads the one [[FunctionReference.definitionIn]] finds, a static method after its class
    * (`Zeichnung.koch`), named as `written` in the program, else as Python is printed, which names overloads apart.
    * Python as written also names a function of its module that has no shared form (`@lru_cache`). `None` where the
    * program does not define it.
    */
  def called(function: FunctionReference, arity: Int, program: BeExpression, written: Boolean): Option[String] = {
    def definitions(expression: BeExpression) = expression.subtree.collect { case definition: BeDefineFunction => definition }

    function.definitionIn(program, arity).map { found =>
      // Renaming keeps the tree's shape, so the definitions stay in order.
      val signature = if written then found.signature
      else definitions(PythonWritingPatterns.OverloadsRenamed.rewrite(program, English).expression)(definitions(program).indexWhere(_ eq found)).signature
      val name = if written then signature.name.spelling() else SourceNames.python(signature.name)
      signature.owner.fold(name) { owner =>
        val ownerName = if written then owner.name.spelling() else BeDataType.ClassType(owner.name).formatTypeForDisplay.getInLanguage(Python)
        s"$ownerName.$name"
      }
    }.orElse(Some(program).filter(_ => written).collect { case BeStartProgram(Some(module)) => module }.flatMap(_.body.collectFirst {
      case BeExpressionUnsupported.OfFunction(name) if name.universalInterpretation() == function.universalName => name.spelling()
    }))
  }
}
