package it.evadid.workbook.interactions.programming.feedbackdemo.rules

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference}
import it.evadid.core.datastructures.language.MapTexts.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.diagnostics.{CodeSmell, Diagnostic, DiagnosticKind, Severity}
import munit.FunSuite

final class VmStaticRulesSpec extends FunSuite {

  private def mkVar(name: String): BeDefineVariable = {
    val nameMap: LanguageMap[HumanLanguage] =
      LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(AppLanguage.English -> name))
    BeDefineVariable(BeEntityName.fromMapInCodeNotation(nameMap), BeDataType.AnyType)
  }

  private def found(program: BeExpression, rule: CodeSmell): Seq[Diagnostic] =
    VmStaticRules.runAll(program, English).filter(_.kind == DiagnosticKind.CodeSmell(rule))

  test("an empty program fails, and a variable is unused until something reads it") {
    assertEquals(found(BeStartProgram(), CodeSmell.EmptyProgram).map(_.severity), Seq(Severity.Error))
    val variable = mkVar("x")
    assertEquals(found(BeStartProgram(BeSequence.optionalBody(List(variable))), CodeSmell.UnusedVariable).map(_.subject), Seq("x"))
    val read = BeUseValue(BeUseValueReference(variable), Some(variable))
    assertEquals(found(BeStartProgram(BeSequence.optionalBody(List(variable, read))), CodeSmell.UnusedVariable), Nil)
  }

  test("statements after return are unreachable but a final return is valid") {
    val variable = mkVar("unreachable")
    val unreachable = BeStartProgram(BeSequence.optionalBody(List(BeReturn(None), variable)))
    val warnings = found(unreachable, CodeSmell.UnreachableCode)
    assertEquals(warnings.map(_.severity), Seq(Severity.Warning))
    assertEquals(warnings.map(_.english), Seq("1 statement(s) after a 'return' will never run."))

    val finalReturn = BeStartProgram(BeSequence.optionalBody(List(variable, BeReturn(None))))
    assertEquals(found(finalReturn, CodeSmell.UnreachableCode), Nil)
  }


  test("empty startup sequences and deeply nested control structures receive useful diagnostics") {
    import it.evadid.vm.code.controlStructures.{BeIfElse, BeRepeatNr, BeWhile}
    assertEquals(found(BeStartProgram(Some(BeExpression.pass)), CodeSmell.EmptyProgram).size, 1)
    val truth = BeSequence.optionalBody(List(BeUseValue(BeDataValueLiteral("True"), None)))
    val nested = (1 to 9).foldLeft[BeExpression](BeReturn(None)) { (child, index) =>
      val body = BeSequence.optionalBody(List(child))
      index % 3 match {
        case 0 => BeIfElse(truth, body, BeExpression.pass)
        case 1 => BeWhile(truth, body)
        case _ => BeRepeatNr.times(2, body)
      }
    }
    assertEquals(found(nested, CodeSmell.DeepNesting).map(_.english),
      Seq("The nesting depth (9) exceeds the recommended limit of 8 levels."))
  }


  test("assignment targets and context-free references count as uses of their declarations") {
    import it.evadid.vm.code.usage.BeAssignVariable
    val variable = mkVar("value")
    val uses = Seq(BeAssignVariable(variable, BeUseValue(BeDataValueLiteral("1"), None)),
      BeUseValue(BeUseValueReference(variable), None))
    uses.foreach { use =>
      assertEquals(found(BeSequence.optionalBody(List(variable, use)), CodeSmell.UnusedVariable), Nil)
    }
  }
}
