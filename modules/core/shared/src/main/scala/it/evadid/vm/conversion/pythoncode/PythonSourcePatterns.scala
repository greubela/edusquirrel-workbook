package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.vm.conversion.layer.{PipelineLocation, PipelineMessage, PipelineStepId}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.layer.Phase.Normalized
import it.evadid.vm.conversion.layer.{ReplacementPattern, SameTypePattern}

/** Module 4: a pattern on every module of a Normalized Python program, rewriting its tree bottom-up ([[PythonAstRewrite]]).
  * Normalizing itself ([[NormalizePython]]) runs before.
  */
sealed abstract class PythonTreePattern(override val id: String, english: String, german: String)
    extends SameTypePattern[Program[PythonModule[Normalized]]] {
  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(english, german)

  /** The step that applies this pattern: the origin of the nodes it creates. */
  protected val step: PipelineStepId = PipelineStepId(id)

  /** The rewrite of one node; nodes it does not match stay as they are. */
  protected def rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]]

  override def matchesPattern(ast: Program[PythonModule[Normalized]]): Boolean = ast.subtree.exists {
    case node: PythonAstElement[Normalized] @unchecked => rewrite.isDefinedAt(node)
    case _ => false
  }

  override protected def astWithReplacement(in: Program[PythonModule[Normalized]]): Program[PythonModule[Normalized]] =
    in.map(module => PythonAstRewrite[Normalized, PythonModule[Normalized]](module)(rewrite))

  override def replacedLocations(ast: Program[PythonModule[Normalized]]): Seq[PipelineLocation] =
    ast.subtree.collect { case node: PythonAstElement[Normalized] @unchecked if rewrite.isDefinedAt(node) => PipelineLocation.of(node.origin) }.toSeq

  /** Printers write Python's own spelling ([[it.evadid.vm.conversion.expressionpython]]); the write pipeline will. */
  override val inverter: Option[ReplacementPattern[Program[PythonModule[Normalized]], Program[PythonModule[Normalized]]]] = None
}

/** `if __name__ == "__main__":` holds whenever the program runs, so its body is module code; a final `main()` in it is
  * then the usual entry point. Only a guard without `else` at module level.
  */
object RemoveMainGuard extends PythonTreePattern("python-remove-main-guard",
    "The main guard if __name__ == \"__main__\": becomes module code.", "Die Abfrage if __name__ == \"__main__\": wird Modulcode.") {
  private def guarded(statement: PythonStatement[Normalized]): Option[Vector[PythonStatement[Normalized]]] = statement match {
    case PythonIf(_, PythonBinary(_, PythonName(_, "__name__"), PythonBinaryOperator.Equal, PythonLiteral(_, PythonLiteralKind.Text, raw)),
        thenBlock, elseBlock) if Set("\"__main__\"", "'__main__'")(raw) && elseBlock.forall(_.statements.isEmpty) => Some(thenBlock.statements)
    case _ => None
  }

  /** The guard itself, not the whole module it is rewritten in. */
  override def replacedLocations(ast: Program[PythonModule[Normalized]]): Seq[PipelineLocation] =
    ast.globalCode.flatMap(_.statements.filter(guarded(_).nonEmpty).map(statement => PipelineLocation.of(statement.origin)))

  override protected val rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]] = {
    case module: PythonModule[Normalized] if module.statements.exists(guarded(_).nonEmpty) =>
      module.copy(statements = module.statements.flatMap(statement => guarded(statement).getOrElse(Vector(statement))))
  }
}

/** `print(..., file=sys.stderr)` prints to the error stream: the shared `print_to_err(...)`. */
object PrintToErrorStream extends PythonTreePattern("python-print-to-error-stream",
    "print(..., file=sys.stderr) becomes print_to_err(...).", "print(..., file=sys.stderr) wird print_to_err(...).") {
  override protected val rewrite: PartialFunction[PythonAstElement[Normalized], PythonAstElement[Normalized]] = {
    case PythonCall(origin, callee @ PythonName(_, "print"), arguments) if arguments.exists(isErrorStream) =>
      PythonCall(origin.replacedBy(step), PythonName(callee.origin.replacedBy(step), "print_to_err"), arguments.filterNot(isErrorStream))
  }

  private def isErrorStream(argument: PythonExpression[Normalized]): Boolean = argument match {
    case PythonKeywordArgument(_, "file", PythonAttribute(_, PythonName(_, "sys"), "stderr")) => true
    case _ => false
  }
}

object PythonSourcePatterns {
  /** In order: the main guard first. Negative indices count from the end of lists only, which the binder decides from
    * the receiver's type ([[NeutralExpression.Index]]).
    */
  val all: Seq[PythonTreePattern] =
    Seq(RemoveMainGuard, PrintToErrorStream)
}
