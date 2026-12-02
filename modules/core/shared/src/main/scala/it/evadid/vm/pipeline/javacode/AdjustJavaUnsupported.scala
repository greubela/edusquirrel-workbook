package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.pipeline.PipelineMessage
import it.evadid.vm.pipeline.ast.Program
import it.evadid.vm.pipeline.patterns.SameTypePattern

/** The adjusting step for Java: every declaration, statement and expression without a shared form
  * ([[JavaUnsupported]]) becomes [[JavaUnsupportedStatement]] or [[JavaUnsupportedExpression]] with its reason, so the
  * lowering reads only what the shared tree can represent. It runs after the normalizing patterns; the syntax tree
  * before it holds the program as written.
  *
  * A declaration in a typed place (a parameter, a loop or catch variable, a record component) stays: the method,
  * loop or clause around it decides for it.
  */
object AdjustJavaUnsupported extends SameTypePattern[Program[JavaCompilationUnit]] {
  override val id = "java-adjust-unsupported"

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "Java without a shared form becomes an unsupported part with its reason.",
    "Java ohne gemeinsame Form wird ein nicht unterstützter Teil mit seinem Grund.")

  override def matchesPattern(ast: Program[JavaCompilationUnit]): Boolean = ast.modules.exists(_._2.subtree.exists {
    case statement: JavaStatement => JavaUnsupported.statement(statement).nonEmpty
    case expression: JavaExpression => JavaUnsupported.expression(expression).nonEmpty
    case _ => false
  })

  override protected def astWithReplacement(in: Program[JavaCompilationUnit]): Program[JavaCompilationUnit] = in.map(adjusted)

  /** What has no shared form is not restored. */
  override val inverter: Option[it.evadid.vm.pipeline.patterns.ReplacementPattern[Program[JavaCompilationUnit], Program[JavaCompilationUnit]]] = None

  /** `unit` with its parts without a shared form replaced, the outermost ones last (bottom-up). */
  def adjusted(unit: JavaCompilationUnit): JavaCompilationUnit = JavaAstRewrite(unit) {
    case block: JavaBlock => block.copy(statements = block.statements.map(inList))
    case module: JavaCompilationUnit => module.copy(statements = module.statements.map(inList))
    case statement: JavaStatement if !statement.isInstanceOf[JavaVariableDeclaration] && JavaUnsupported.statement(statement).nonEmpty =>
      JavaUnsupportedStatement(statement.span, JavaUnsupported.statement(statement).get, statement)
    case expression: JavaExpression if JavaUnsupported.expression(expression).nonEmpty =>
      JavaUnsupportedExpression(expression.span, JavaUnsupported.expression(expression).get, expression)
  }

  /** A declaration of a statement list (a field or local) without a shared form. */
  private def inList(statement: JavaStatement): JavaStatement = statement match {
    case declaration: JavaVariableDeclaration => JavaUnsupported.statement(declaration)
      .fold[JavaStatement](declaration)(JavaUnsupportedStatement(declaration.span, _, declaration))
    case other => other
  }
}
