package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.pipeline.PipelineMessage
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.patterns.{ReplacementPattern, SameTypePattern}

/** Module 4: a pattern on every module of a Python program, rewriting its tree bottom-up ([[PythonAstRewrite]]). */
sealed abstract class PythonTreePattern(override val id: String, english: String, german: String)
    extends SameTypePattern[Program[PythonModule]] {
  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(english, german)

  /** The rewrite of one node; nodes it does not match stay as they are. */
  protected def rewrite: PartialFunction[PythonAstElement, PythonAstElement]

  override def matchesPattern(ast: Program[PythonModule]): Boolean = ast.subtree.exists {
    case node: PythonAstElement => rewrite.isDefinedAt(node)
    case _ => false
  }

  override protected def astWithReplacement(in: Program[PythonModule]): Program[PythonModule] =
    in.map(module => PythonAstRewrite(module)(rewrite))

  override def replacedSpans(ast: Program[PythonModule]): Seq[SourceSpan] =
    ast.subtree.collect { case node: PythonAstElement if rewrite.isDefinedAt(node) => node.span }.toSeq

  /** Printers write Python's own spelling ([[it.evadid.vm.conversion.expressionpython]]); the write pipeline will. */
  override val inverter: Option[ReplacementPattern[Program[PythonModule], Program[PythonModule]]] = None
}

/** `if __name__ == "__main__":` holds whenever the program runs, so its body is module code; a final `main()` in it is
  * then the usual entry point. Only a guard without `else` at module level.
  */
object RemoveMainGuard extends PythonTreePattern("python-remove-main-guard",
    "The main guard if __name__ == \"__main__\": becomes module code.", "Die Abfrage if __name__ == \"__main__\": wird Modulcode.") {
  private def guarded(statement: PythonStatement): Option[Vector[PythonStatement]] = statement match {
    case PythonIf(_, PythonBinary(_, PythonName(_, "__name__"), PythonBinaryOperator.Equal, PythonLiteral(_, PythonLiteralKind.Text, raw)),
        thenBlock, elseBlock) if Set("\"__main__\"", "'__main__'")(raw) && elseBlock.forall(_.statements.isEmpty) => Some(thenBlock.statements)
    case _ => None
  }

  /** The guard itself, not the whole module it is rewritten in. */
  override def replacedSpans(ast: Program[PythonModule]): Seq[SourceSpan] =
    ast.globalCode.flatMap(_.statements.filter(guarded(_).nonEmpty).map(_.span))

  override protected val rewrite: PartialFunction[PythonAstElement, PythonAstElement] = {
    case module: PythonModule if module.statements.exists(guarded(_).nonEmpty) =>
      module.copy(statements = module.statements.flatMap(statement => guarded(statement).getOrElse(Vector(statement))))
  }
}

/** `x op= y` is `x = x op y`; an operator without a shared meaning stays explicit in the expanded value. */
object ExpandAugmentedAssignments extends PythonTreePattern("python-expand-augmented-assignments",
    "An augmented assignment x op= y becomes x = x op y.", "Eine Zuweisung x op= y wird x = x op y.") {
  override protected val rewrite: PartialFunction[PythonAstElement, PythonAstElement] = {
    case PythonAugmentedAssignment(span, target, operator, value) =>
      PythonAssignment(span, target, None, Some(PythonBinary(span, target, operator, value)))
  }
}

/** A chain of comparisons `a < b < c` is `a < b and b < c`. */
object ExpandChainedComparisons extends PythonTreePattern("python-expand-chained-comparisons",
    "A chained comparison a < b < c becomes a < b and b < c.", "Ein Vergleich a < b < c wird a < b and b < c.") {
  override protected val rewrite: PartialFunction[PythonAstElement, PythonAstElement] = {
    case PythonComparison(span, first, comparisons) =>
      val lefts = first +: comparisons.map(_._2)
      comparisons.zip(lefts).map { case ((operator, right), left) => PythonBinary(span, left, operator, right) }
        .reduceLeft[PythonExpression]((left, right) => PythonBinary(span, left, PythonBinaryOperator.And, right))
  }
}

/** Python counts a negative index from the end: `xs[-1]` is `xs[len(xs) - 1]`, the form Java and Snap share. A
  * computed negative index keeps the shared meaning, as does one on a receiver that would have to be computed twice.
  */
object NegativeIndicesFromEnd extends PythonTreePattern("python-negative-indices-from-end",
    "A negative index xs[-1] becomes xs[len(xs) - 1].", "Ein negativer Index xs[-1] wird xs[len(xs) - 1].") {
  private def repeatable(value: PythonExpression): Boolean = value match {
    case _: PythonName => true
    case PythonAttribute(_, receiver, _) => repeatable(receiver)
    case _ => false
  }

  private def wholeNumber(value: PythonExpression): Option[Int] = value match {
    case PythonLiteral(_, PythonLiteralKind.Integer, raw) => raw.toIntOption
    case PythonUnary(_, PythonUnaryOperator.Negate, operand) => wholeNumber(operand).map(-_)
    case PythonUnary(_, PythonUnaryOperator.Plus, operand) => wholeNumber(operand)
    case _ => None
  }

  override protected val rewrite: PartialFunction[PythonAstElement, PythonAstElement] = {
    case PythonSubscript(span, receiver, Vector(index)) if repeatable(receiver) && wholeNumber(index).exists(_ < 0) =>
      val length = PythonCall(span, PythonName(span, "len"), Vector(receiver))
      PythonSubscript(span, receiver, Vector(PythonBinary(index.span, length, PythonBinaryOperator.Minus,
        PythonLiteral(index.span, PythonLiteralKind.Integer, (-wholeNumber(index).get).toString))))
  }
}

/** `print(..., file=sys.stderr)` prints to the error stream: the shared `print_to_err(...)`. */
object PrintToErrorStream extends PythonTreePattern("python-print-to-error-stream",
    "print(..., file=sys.stderr) becomes print_to_err(...).", "print(..., file=sys.stderr) wird print_to_err(...).") {
  override protected val rewrite: PartialFunction[PythonAstElement, PythonAstElement] = {
    case PythonCall(span, callee @ PythonName(_, "print"), arguments) if arguments.exists(isErrorStream) =>
      PythonCall(span, PythonName(callee.span, "print_to_err"), arguments.filterNot(isErrorStream))
  }

  private def isErrorStream(argument: PythonExpression): Boolean = argument match {
    case PythonKeywordArgument(_, "file", PythonAttribute(_, PythonName(_, "sys"), "stderr")) => true
    case _ => false
  }
}

object PythonSourcePatterns {
  /** In order: the main guard first, augmented assignments before the indices they may repeat. */
  val all: Seq[PythonTreePattern] =
    Seq(RemoveMainGuard, ExpandAugmentedAssignments, ExpandChainedComparisons, NegativeIndicesFromEnd, PrintToErrorStream)
}
