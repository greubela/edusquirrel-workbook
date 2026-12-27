package it.evadid.workbook.interactions.programming.feedbackdemo.rules

import it.evadid.vm.types.BeChildRole.ConditionInControlStructure
import it.evadid.vm.types.BeScope.GlobalScope
import it.evadid.core.datastructures.language.LanguageSelection
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.others.{BeReturn, BeStartProgram}
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.diagnostics.{CodeSmell, Diagnostic, Severity}
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.types.{BeChildInfo, BeUseValueReference}

/**
  * Static rules on the VM model (BeExpression), each finding a [[Diagnostic]] of kind
  * [[it.evadid.vm.diagnostics.DiagnosticKind.CodeSmell]]; the model holds no source places, so they name their code by
  * `subject` where they can.
  *
  * Goals:
  *  - validate program structure (empty vs. non-empty, nesting depth).
  *  - analyze variable definitions versus usage.
  *  - detect simple control-flow issues (unreachable code after return).
  */
object VmStaticRules {

  private val MaxNestingAllowed = 8

  /** The findings of every rule, names of variables in `humanLanguage`. */
  def runAll(root: BeExpression, humanLanguage: HumanLanguage = LanguageSelection.defaultHuman): Seq[Diagnostic] = {
    val allExprs: Seq[BeExpression] = root.subtree
    (emptyProgram(root) ++ deepNesting(root) ++ unusedVariables(allExprs, humanLanguage) ++ unreachableAfterReturn(allExprs)).toList
  }

  private def directChildrenWithPos(expr: BeExpression): Seq[(BeChildInfo, BeExpression)] =
    expr.structureInfo
      .getChildren(withExtensions = false, GlobalScope())
      .collect { case BeExpressionReference(pos, childExpr) => (pos, childExpr) }

  /** A program without a start sequence, or with an empty one. */
  private def emptyProgram(root: BeExpression): Option[Diagnostic] = root match {
    case BeStartProgram(None) =>
      Some(Diagnostic.codeSmell(CodeSmell.EmptyProgram, Severity.Error, Messages("CodeSmell-NoStart")))
    case BeStartProgram(Some(seq)) if seq.body.isEmpty =>
      Some(Diagnostic.codeSmell(CodeSmell.EmptyProgram, Severity.Error, Messages("CodeSmell-EmptyStart")))
    case _ => None
  }

  /**
    * Computes an approximation of the maximum nesting depth of the student's logic.
    *
    * The VM expression tree contains many structural wrapper nodes and (especially for parsed Python)
    * many nested [[BeSequence]] blocks. Counting raw tree depth or sequence depth produces noisy
    * false positives.
    *
    * Instead we count only true control structures ([[BeIfElse]], [[BeWhile]], [[BeRepeatNr]], [[BeForEach]]), which
    * better matches the intuition of “nested blocks”.
    */
  private def computeMaxNesting(root: BeExpression): Int = {
    def loop(expr: BeExpression, controlDepth: Int, inCondition: Boolean): Int = {
      val depth1 = expr match
        case _: BeIfElse if !inCondition => controlDepth + 1
        case _: BeWhile if !inCondition => controlDepth + 1
        case _: BeRepeatNr if !inCondition => controlDepth + 1
        case _: BeForEach if !inCondition => controlDepth + 1
        case _ => controlDepth

      val children = directChildrenWithPos(expr)
      if children.isEmpty then depth1
      else
        children
          .map { case (pos, childExpr) =>
            val childInCondition = inCondition || (pos.myRoleInParent == ConditionInControlStructure)
            loop(childExpr, depth1, childInCondition)
          }
          .max
    }

    loop(root, controlDepth = 0, inCondition = false)
  }

  private def deepNesting(root: BeExpression): Option[Diagnostic] = {
    val maxDepth = computeMaxNesting(root)
    Option.when(maxDepth > MaxNestingAllowed)(Diagnostic.codeSmell(CodeSmell.DeepNesting, Severity.Warning,
      Messages("CodeSmell-DeepNesting", Messages.number(maxDepth), Messages.number(MaxNestingAllowed))))
  }

  /** Defined variables that nothing uses, each by its name. */
  private def unusedVariables(allExprs: Seq[BeExpression], humanLanguage: HumanLanguage): Seq[Diagnostic] = {
    val defined = allExprs.collect { case d: BeDefineVariable => d }.distinct
    val used = allExprs.flatMap {
      case BeUseValue(_, Some(ctx)) => Some(ctx)
      case BeAssignVariable(target, _) => Some(target)
      case BeUseValue(BeUseValueReference(v), _) => Some(v)
      case _ => None
    }.toSet
    defined.filterNot(used).map { variable =>
      val name = variable.name.getNameIn(humanLanguage, NamingStyle.SnakeCase)
      Diagnostic.codeSmell(CodeSmell.UnusedVariable, Severity.Warning, Messages("CodeSmell-UnusedVariable", Messages.code(name)), name)
    }
  }

  /** Each sequence with statements after a 'return', which never run. */
  private def unreachableAfterReturn(allExprs: Seq[BeExpression]): Seq[Diagnostic] =
    allExprs.collect { case s: BeSequence => s.body }.flatMap { body =>
      val idx = body.indexWhere(_.isInstanceOf[BeReturn])
      Option.when(idx >= 0 && idx < body.size - 1)(Diagnostic.codeSmell(CodeSmell.UnreachableCode, Severity.Warning,
        Messages("CodeSmell-UnreachableCode", Messages.number(body.size - idx - 1))))
    }
}
