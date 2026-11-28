package it.evadid.vm.conversion.unittest

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.elements.interactionElements.programming.state.ProgrammingState
import it.evadid.workbook.elements.interactionElements.programming.state.ProgrammingStateBeExpression
import it.evadid.workbook.elements.interactionElements.programming.state.ProgrammingStateSnapScalaModel
import it.evadid.workbook.elements.interactionElements.programming.state.ProgrammingStateRaw
import it.evadid.workbook.elements.interactionElements.programming.state.{ProgrammingStateJavaStructured, ProgrammingStatePythonStructured}

import it.evadid.vm.conversion.expressionpython.ExpressionToPython
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.conversion.snapexpression.SnapStateConversion

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.expressionpython.JavaTurtlePythonExport
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.naming.BeEntityName
import scala.util.control.NonFatal

private[evadid] final case class UnitTestConversionError(message: String)

private[evadid] final case class ProgramForUnitTestExecution(pythonSource: String,
    commandEntryPoint: Option[ProgramForUnitTestExecution.CommandEntryPoint] = None,
    sharedModule: Option[ProgramForUnitTestExecution.SharedModule] = None)

private[evadid] object ProgramForUnitTestExecution {
  final case class CommandEntryPoint(functionName: String, methodIdsByName: Map[String, Int])
  final case class SharedModule(startup: String, functions: Set[String])

  private[evadid] def fromState(state: ProgrammingState): Either[UnitTestConversionError, ProgramForUnitTestExecution] =
    convertedFromState(state).left.map(UnitTestConversionError.apply)

  private[evadid] def fromSharedExpression(state: ProgrammingState, environment: ProgrammingEnvironment)
      : Either[UnitTestConversionError, ProgramForUnitTestExecution] = try {
    val expression = state.inEnvironment(environment).expression.expression
    if expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]) then
      Left(UnitTestConversionError("The program contains code that cannot be translated for unit-test execution."))
    else {
      val program = expression match {
        case start: BeStartProgram => start
        case sequence: BeSequence => BeStartProgram(sequence)
        case other => BeStartProgram(BeSequence.optionalBody(List(other)))
      }
      val layout = ModuleLayout.of(program)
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
        Right(ProgramForUnitTestExecution(ExpressionToPython.printedPython(module),
          sharedModule = Some(SharedModule(SnapExpressionSupport.pythonNameOf(startup), functions))))
      }
    }
  } catch {
    case NonFatal(_) => Left(UnitTestConversionError("This program cannot be converted for unit-test execution."))
  }

  private def convertedFromState(state: ProgrammingState): Either[String, ProgramForUnitTestExecution] =
    try state match {
      case value: ProgrammingStateJavaStructured => convertedFromState(value.toJava)
      case value: ProgrammingStatePythonStructured => Right(ProgramForUnitTestExecution(value.toString))
      case value @ ProgrammingStateRaw(Java, _) =>
        value.compileForExecution.left.map(_.message).map { program =>
          val exported = JavaTurtlePythonExport.render(program)
          ProgramForUnitTestExecution(exported.source, Some(CommandEntryPoint(JavaTurtlePythonExport.EntryPoint,
            exported.methods.view.mapValues(_.index).toMap)))
        }
      case ProgrammingStateRaw(Python, code) => Right(ProgramForUnitTestExecution(code))
      case value @ ProgrammingStateRaw(SnapLanguage, _) => it.evadid.vm.parsing.source.SourceParsing.parse(value.code, it.evadid.vm.parsing.source.SourceParsing.SourceLanguage.Snap)
        .syntax.left.map(_.message).flatMap(SnapStateConversion.expressionForExecution).flatMap(fromExpression)
      case value: ProgrammingStateSnapScalaModel => SnapStateConversion.expressionForExecution(value.model).flatMap(fromExpression)
      case ProgrammingStateBeExpression(expression) => fromExpression(expression)
      case ProgrammingStateRaw(language, _) => Left(s"Unit-test execution does not support $language source.")
    } catch {
      case NonFatal(_) => Left("This program cannot be converted for unit-test execution.")
    }

  private def fromExpression(expression: BeExpression): Either[String, ProgramForUnitTestExecution] =
    SnapExpressionSupport.validateSubset(expression)
      .map(_ => ProgramForUnitTestExecution(ExpressionToPython.printedPython(expression)))
}
