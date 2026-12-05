package it.evadid.vm.conversion.unittest

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import it.evadid.workbook.interactions.programming.state.ProgrammingStateSnapStructured
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

import it.evadid.vm.conversion.WritingSteps
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.naming.BeEntityName
import scala.util.control.NonFatal

private[evadid] final case class UnitTestConversionError(message: String)

private[evadid] final case class ProgramForUnitTestExecution(pythonSource: String,
    sharedModule: Option[ProgramForUnitTestExecution.SharedModule] = None)

private[evadid] object ProgramForUnitTestExecution {
  final case class SharedModule(startup: String, functions: Set[String])

  private[evadid] def fromState(state: ProgrammingState): Either[UnitTestConversionError, ProgramForUnitTestExecution] =
    convertedFromState(state).left.map(UnitTestConversionError.apply)

  private[evadid] def fromSharedExpression(state: ProgrammingState)
      : Either[UnitTestConversionError, ProgramForUnitTestExecution] = try {
    val expression = state.toBeExpression.expression
    if expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]) then
      Left(UnitTestConversionError("The program contains code that cannot be translated for unit-test execution."))
    else {
      // An entry class of static members only (Java's class Main) is the module whose functions tests call.
      val program = it.evadid.vm.conversion.printing.StaticClassModule.asModule(expression match {
        case start: BeStartProgram => start
        case sequence: BeSequence => BeStartProgram(sequence)
        case other => BeStartProgram(BeSequence.optionalBody(List(other)))
      })
      // Tests run the whole program as startup: the entry function is the program, not a function they call.
      val layout = ModuleLayout.of(it.evadid.vm.conversion.printing.EntryFunction.lowered(program))
      val functionNames = layout.module.collect {
        case definition: BeDefineFunction if !it.evadid.vm.BeProgram.isUnusedCode(definition) =>
          SnapExpressionSupport.pythonNameOf(definition)
      }
      val functions = functionNames.toSet
      if functions.size != functionNames.size then
        Left(UnitTestConversionError("Two functions have the same name after conversion to Python."))
      else {
        val variables = layout.module.collect { case variable: BeDefineVariable => ModuleLayout.name(variable) } ++
          layout.module.flatMap(ModuleLayout.assigned).map(ModuleLayout.name)
        val occupied = functions ++ variables
        val startupBody = BeSequence.optionalBody(layout.main.toList)
        val startup = Iterator.from(0).map(index => BeEntityName.fromCodeString(s"workbook_test_startup_$index"))
          .map(name => BeDefineFunction(Nil, None, startupBody, BeDefineFunction.functionInfo(name)))
          .find(definition => !occupied(SnapExpressionSupport.pythonNameOf(definition))).get
        val module = BeStartProgram(BeSequence.optionalBody((layout.module :+ startup).toList))
        Right(ProgramForUnitTestExecution(WritingSteps.pythonForExecution(module).orThrow,
          sharedModule = Some(SharedModule(SnapExpressionSupport.pythonNameOf(startup), functions))))
      }
    }
  } catch {
    case NonFatal(_) => Left(UnitTestConversionError("This program cannot be converted for unit-test execution."))
  }

  private def convertedFromState(state: ProgrammingState): Either[String, ProgramForUnitTestExecution] =
    try state match {
      case value: ProgrammingStateTextBased => value.singleModules match {
        case Vector(only) if only.associatedLanguage == it.evadid.core.datastructures.language.AppLanguage.Python =>
          Right(ProgramForUnitTestExecution(only.text))
        // Java and programs of several modules run as the Python printed from their BeExpression, the shared semantics
        // of every language.
        case _ => fromSharedExpression(value).left.map(_.message)
      }
      // Snap runs as the Python printed from its BeExpression, read by the one Snap reading (converter 2).
      case value: ProgrammingStateSnapStructured => it.evadid.vm.conversion.ProgrammingStateConverter.toBeExpression(value).toEither
        .left.map(_.getMessage).flatMap(program => fromExpression(program.expression))
      case ProgrammingStateBeExpression(expression, _) => fromExpression(expression)
      // A pseudo answer runs as its conversion, which it does not write.
      case value: it.evadid.workbook.interactions.programming.state.PseudoProgrammingState =>
        value.converted.toEither.left.map(_.getMessage).flatMap(converted => convertedFromState(converted.state))
    } catch {
      case NonFatal(_) => Left("This program cannot be converted for unit-test execution.")
    }

  private def fromExpression(expression: BeExpression): Either[String, ProgramForUnitTestExecution] =
    SnapExpressionSupport.validateSubset(expression)
      .map(_ => ProgramForUnitTestExecution(WritingSteps.pythonForExecution(expression).orThrow))
}
