package it.evadid.homepage.ultrichdemo.rules

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, BeUseValueReference}
import munit.FunSuite

final class VmStaticRulesSpec extends FunSuite {

  private def mkVar(name: String): BeDefineVariable = {
    val nameMap: LanguageMap[HumanLanguage] =
      LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(AppLanguage.English -> name))
    BeDefineVariable(BeEntityName.fromMapInCodeNotation(nameMap), BeDataType.AnyType)
  }

  test("VM_EMPTY_PROGRAM rule should fail for completely empty program") {
    val prog    = BeStartProgram()
    val results = VmStaticRules.runAll(prog)

    val emptyRuleOpt = results.find(_.id == "VM_EMPTY_PROGRAM")
    assert(emptyRuleOpt.nonEmpty, "VM_EMPTY_PROGRAM rule should be present.")
    assert(!emptyRuleOpt.get.passed, "VM_EMPTY_PROGRAM should not pass for empty program.")
  }

  test("VM_UNUSED_VARIABLES should detect unused variable") {
    val v    = mkVar("x")
    val seq  = BeSequence.optionalBody(List(v))
    val prog = BeStartProgram(seq)

    val results = VmStaticRules.runAll(prog)
    val ruleOpt = results.find(_.id == "VM_UNUSED_VARIABLES").getOrElse(
      fail("Expected VM_UNUSED_VARIABLES rule.")
    )

    assert(!ruleOpt.passed, "VM_UNUSED_VARIABLES should fail when variable is never used.")
  }

  test("VM_UNUSED_VARIABLES should pass when variable is used") {
    val v       = mkVar("x")
    val useExpr = BeUseValue(BeUseValueReference(v), Some(v))
    val seq     = BeSequence.optionalBody(List(v, useExpr))
    val prog    = BeStartProgram(seq)

    val results = VmStaticRules.runAll(prog)
    val ruleOpt = results.find(_.id == "VM_UNUSED_VARIABLES").getOrElse(
      fail("Expected VM_UNUSED_VARIABLES rule.")
    )

    assert(ruleOpt.passed, "VM_UNUSED_VARIABLES should pass when variable is used at least once.")
  }
  test("statements after return are unreachable but a final return is valid") {
    val variable = mkVar("unreachable")
    val unreachable = BeStartProgram(BeSequence.optionalBody(List(BeReturn(None), variable)))
    val warning = VmStaticRules.runAll(unreachable, English).find(_.id == "VM_UNREACHABLE_AFTER_RETURN")
      .getOrElse(fail("Expected unreachable-code warning."))
    assert(!warning.passed)
    assertEquals(warning.severity, RuleSeverity.Warning)

    val finalReturn = BeStartProgram(BeSequence.optionalBody(List(variable, BeReturn(None))))
    val rules = VmStaticRules.runAll(finalReturn, English)
    assert(!rules.exists(_.id == "VM_UNREACHABLE_AFTER_RETURN"))
    assert(rules.exists(rule => rule.id == "VM_NO_UNREACHABLE_AFTER_RETURN" && rule.passed))
  }


  test("empty startup sequences and deeply nested control structures receive useful diagnostics") {
    import it.evadid.vm.code.abstractions.BeExpression
    import it.evadid.vm.code.controlStructures.{BeIfElse, BeRepeatNr, BeWhile}
    val empty = VmStaticRules.runAll(BeStartProgram(Some(BeExpression.pass)), German)
    assert(empty.exists(r => r.id == "VM_EMPTY_PROGRAM" && !r.passed))
    val truth = BeSequence.optionalBody(List(BeUseValue(BeDataValueLiteral("True"), None)))
    val nested = (1 to 9).foldLeft[BeExpression](BeReturn(None)) { (child, index) =>
      val body = BeSequence.optionalBody(List(child))
      index % 3 match {
        case 0 => BeIfElse(truth, body, BeExpression.pass)
        case 1 => BeWhile(truth, body)
        case _ => BeRepeatNr.times(2, body)
      }
    }
    val rule = VmStaticRules.runAll(nested, German).find(_.id == "VM_MAX_NESTING").get
    assert(!rule.passed)
    assertEquals(rule.details, Some("9"))
    assert(rule.message.contains("9"))
  }

  test("source placeholders and type errors keep their distinct diagnostic categories") {
    import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
    import it.evadid.vm.code.controlStructures.{BeRepeatNr, BeWhile}
    val examples = Seq(
      BeExpressionUnparsable("?", "cannot read source") -> "VM_UNPARSABLE_BLOCK",
      BeExpressionUnsupported("special") -> "VM_UNSUPPORTED_BLOCK",
      BeWhile(BeSequence.optionalBody(List(BeUseValue(BeDataValueLiteral("42"), None))), BeSequence.optionalBody(Nil)) -> "VM_TYPE_MISMATCH",
      BeRepeatNr.times(-1, BeSequence.optionalBody(Nil)) -> "VM_SYNTAX_ERROR")
    examples.foreach { (expression, expected) =>
      val results = VmStaticRules.runAll(expression, English)
      val diagnostic = results.find(_.id == expected).getOrElse(fail(results.toString))
      assert(!diagnostic.passed)
      assertEquals(diagnostic.severity, RuleSeverity.Warning)
      assert(diagnostic.message.nonEmpty)
      assert(diagnostic.details.nonEmpty)
      assert(!results.exists(_.id == "VM_NO_SYNTAX_ERRORS"))
    }
  }

  test("assignment targets and context-free references count as uses of their declarations") {
    import it.evadid.vm.code.usage.BeAssignVariable
    val variable = mkVar("value")
    val uses = Seq(BeAssignVariable(variable, BeUseValue(BeDataValueLiteral("1"), None)),
      BeUseValue(BeUseValueReference(variable), None))
    uses.foreach { use =>
      val results = VmStaticRules.runAll(BeSequence.optionalBody(List(variable, use)), English)
      assert(results.find(_.id == "VM_UNUSED_VARIABLES").exists(_.passed))
    }
  }
}
