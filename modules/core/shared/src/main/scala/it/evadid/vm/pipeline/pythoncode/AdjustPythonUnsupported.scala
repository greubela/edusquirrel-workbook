package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.pipeline.PipelineMessage
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.patterns.{ReplacementPattern, SameTypePattern}

/** The adjusting step for Python: every statement and expression without a shared form ([[PythonUnsupported]]) becomes
  * [[PythonUnsupportedStatement]] or [[PythonUnsupportedExpression]] with its reason, so the lowering reads only what the
  * shared tree can represent. It runs after the normalizing patterns; the syntax tree before it holds the program as
  * written. Unpacking is decided where it stands: an argument (`f(*args)`), an item (`[*rest]`), several loop
  * variables (`for i, x in …`).
  */
object AdjustPythonUnsupported extends SameTypePattern[Program[PythonModule]] {
  override val id = "python-adjust-unsupported"

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "Python without a shared form becomes an unsupported part with its reason.",
    "Python ohne gemeinsame Form wird ein nicht unterstützter Teil mit seinem Grund.")

  override def matchesPattern(ast: Program[PythonModule]): Boolean = ast.modules.exists((_, module) => adjusted(module) != module)

  override protected def astWithReplacement(in: Program[PythonModule]): Program[PythonModule] = in.map(adjusted)

  /** What has no shared form is not restored. */
  override val inverter: Option[ReplacementPattern[Program[PythonModule], Program[PythonModule]]] = None

  private def unsupported(expression: PythonExpression, reason: String): PythonExpression =
    PythonUnsupportedExpression(expression.span, reason, expression)

  /** Unpacked items of a display or call, each an unsupported part. */
  private def items(values: Vector[PythonExpression], reason: String): Vector[PythonExpression] = values.map {
    case starred: PythonStarred => unsupported(starred, reason)
    case other => other
  }

  /** `module` with its parts without a shared form replaced, inner ones first (bottom-up). */
  def adjusted(module: PythonModule): PythonModule = PythonAstRewrite(module) {
    case call: PythonCall if call.arguments.exists(_.isInstanceOf[PythonStarred]) =>
      call.copy(arguments = items(call.arguments, PythonUnsupported.unpackingArguments))
    case list: PythonList if list.items.exists(_.isInstanceOf[PythonStarred]) => list.copy(items = items(list.items, PythonUnsupported.unpackingItems))
    case tuple: PythonTuple if tuple.items.exists(_.isInstanceOf[PythonStarred]) => tuple.copy(items = items(tuple.items, PythonUnsupported.unpackingItems))
    case set: PythonSet if set.items.exists(_.isInstanceOf[PythonStarred]) => set.copy(items = items(set.items, PythonUnsupported.unpackingItems))
    case loop: PythonFor if loop.target.isInstanceOf[PythonTuple] => loop.copy(target = unsupported(loop.target, PythonUnsupported.severalLoopVariables))
    case statement: PythonStatement if PythonUnsupported.statement(statement).nonEmpty =>
      PythonUnsupportedStatement(statement.span, PythonUnsupported.statement(statement).get, statement)
    case expression: PythonExpression if PythonUnsupported.expression(expression).nonEmpty =>
      unsupported(expression, PythonUnsupported.expression(expression).get)
  }
}
