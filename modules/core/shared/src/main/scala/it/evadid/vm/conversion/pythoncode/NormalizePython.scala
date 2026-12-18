package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PatternInfo, PipelineLayer, PipelineLocation, PipelineMessage, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.PhaseRewrite
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.layer.AppliedPattern
import it.evadid.vm.types.StringLiteral

/** The normalizing step for Python: a Python tree as Parsed in its canonical form, with unchanged behaviour. Augmented
  * assignments, comparison chains and f-strings are Parsed only: `x op= y` becomes `x = x op y` (an operator without a
  * shared meaning stays explicit in the value), `a < b < c` becomes `a < b and b < c`, and `f"Hi {name}!"` becomes
  * `"Hi " + str(name) + "!"`. The other normalizing patterns run on the Normalized tree ([[PythonTreePattern]]).
  */
private[conversion] object NormalizePython extends PhaseRewrite[PythonModule[Parsed], PythonModule[Normalized]] {
  override val id = "python-normalize"

  override val layer: PipelineLayer = PipelineLayer.Normalized

  override val description: LanguageMap[HumanLanguage] = PipelineMessage(
    "Python's shorthand assignments, comparison chains and f-strings become their plain forms.",
    "Pythons Kurzformen von Zuweisungen, Vergleichsketten und f-Strings werden ihre einfachen Formen.",
    "Les affectations abrégées, les chaînes de comparaisons et les f-strings de Python prennent leur forme simple.")

  /** Relevant: written back, `x += y` reads `x = x + y`. */
  val augmentedAssignment: PatternInfo = PatternInfo("python-augmented-assignment", relevant = true,
    "An augmented assignment x op= y becomes x = x op y.", "Eine Zuweisung x op= y wird x = x op y.", "Une affectation augmentée x op= y devient x = x op y.")
  /** Relevant: written back, `a < b < c` reads `a < b and b < c`. */
  val comparisonChain: PatternInfo = PatternInfo("python-comparison-chain", relevant = true,
    "A chained comparison a < b < c becomes a < b and b < c.", "Ein Vergleich a < b < c wird a < b and b < c.", "Une comparaison chaînée a < b < c devient a < b and b < c.")

  /** Relevant: written back, `f"Hi {name}!"` reads `"Hi " + str(name) + "!"`. */
  val formattedText: PatternInfo = PatternInfo("python-f-string-to-concatenation", relevant = true,
    "An f-string f\"Hi {name}!\" becomes \"Hi \" + str(name) + \"!\".",
    "Ein f-String f\"Hallo {name}!\" wird \"Hallo \" + str(name) + \"!\".",
    "Une f-string f\"Salut {name} !\" devient \"Salut \" + str(name) + \" !\".")

  override val patterns: Vector[PatternInfo] = Vector(augmentedAssignment, comparisonChain, formattedText)

  override def rewrite(read: SourceProgram[PythonModule[Parsed]]): StepResult[Program[PythonModule[Normalized]]] =
    StepResult.Succeeded(read.program.map(module), read.program.subtree.toVector.collect {
      case node: PythonAugmentedAssignment => AppliedPattern.diagnostic(augmentedAssignment, PipelineLocation.of(node.origin))
      case node: PythonComparison => AppliedPattern.diagnostic(comparisonChain, PipelineLocation.of(node.origin))
      case node: PythonFormattedText => AppliedPattern.diagnostic(formattedText, PipelineLocation.of(node.origin))
    })

  def module(value: PythonModule[Parsed]): PythonModule[Normalized] = PythonModule(value.origin, value.statements.map(statement))

  private def block(value: PythonBlock[Parsed]): PythonBlock[Normalized] = PythonBlock(value.origin, value.statements.map(statement))

  private def parameter(value: PythonParameter[Parsed]): PythonParameter[Normalized] =
    PythonParameter(value.origin, value.name, value.typeHint, value.default.map(expression), value.kind)

  def statement(value: PythonStatement[Parsed]): PythonStatement[Normalized] = value match {
    case PythonComment(span, text) => PythonComment(span, text)
    case PythonUnparsable(span, reason) => PythonUnparsable(span, reason)
    case PythonWith(span, items, body, isAsync) =>
      PythonWith(span, items.map(item => PythonWithItem(item.origin, expression(item.context), item.target.map(expression))), block(body), isAsync)
    case PythonMatch(span, subject, cases) => PythonMatch(span, expression(subject), cases.map(clause =>
      PythonMatchCase(clause.origin, expression(clause.pattern), clause.alias, clause.guard.map(expression), block(clause.body))))
    case PythonAssert(span, condition, message) => PythonAssert(span, expression(condition), message.map(expression))
    case PythonNonlocal(span, names) => PythonNonlocal(span, names)
    case PythonTypeAlias(span, name, typeParameters, aliased) => PythonTypeAlias(span, name, typeParameters, expression(aliased))
    case PythonChainedAssignment(span, targets, assigned) => PythonChainedAssignment(span, targets.map(expression), expression(assigned))
    case PythonPass(span) => PythonPass(span)
    case PythonBreak(span) => PythonBreak(span)
    case PythonContinue(span) => PythonContinue(span)
    case PythonDelete(span, target) => PythonDelete(span, expression(target))
    case PythonGlobal(span, names) => PythonGlobal(span, names)
    case PythonImport(span, module, alias, others) => PythonImport(span, module, alias, others)
    case PythonImportFrom(span, module, names, importAll, level, aliases) => PythonImportFrom(span, module, names, importAll, level, aliases)
    case PythonRaise(span, raised, cause) => PythonRaise(span, raised.map(expression), cause.map(expression))
    case PythonReturn(span, result) => PythonReturn(span, result.map(expression))
    case PythonIf(span, condition, thenBlock, elseBlock) => PythonIf(span, expression(condition), block(thenBlock), elseBlock.map(block))
    case PythonWhile(span, condition, body, elseBlock) => PythonWhile(span, expression(condition), block(body), elseBlock.map(block))
    case PythonFor(span, target, iterable, body, elseBlock, isAsync) =>
      PythonFor(span, expression(target), expression(iterable), block(body), elseBlock.map(block), isAsync)
    case PythonTry(span, body, handlers, elseBlock, finallyBlock) => PythonTry(span, block(body), handlers.map(handler =>
      PythonExceptHandler(handler.origin, handler.exception.map(expression), handler.name, handler.isGroup, block(handler.body))),
      elseBlock.map(block), finallyBlock.map(block))
    case PythonFunctionDef(span, name, parameters, returnType, body, isAsync, decorators, signature) =>
      PythonFunctionDef(span, name, parameters.map(parameter), returnType, block(body), isAsync, decorators, signature)
    case PythonClassDef(span, name, bases, body, isAsync, decorators) => PythonClassDef(span, name, bases.map(expression), block(body), isAsync, decorators)
    case PythonAssignment(span, target, hint, assigned) => PythonAssignment(span, expression(target), hint, assigned.map(expression))
    case PythonAugmentedAssignment(origin, target, operator, assigned) => PythonAssignment(origin.replacedBy(augmentedAssignment.id), expression(target), None,
      Some(PythonBinary(origin.replacedBy(augmentedAssignment.id), expression(target), operator, expression(assigned))))
    case PythonExpressionStatement(span, evaluated) => PythonExpressionStatement(span, expression(evaluated))
  }

  def expression(value: PythonExpression[Parsed]): PythonExpression[Normalized] = value match {
    case PythonLiteral(span, kind, raw) => PythonLiteral(span, kind, raw)
    case PythonName(span, name) => PythonName(span, name)
    case PythonList(span, items) => PythonList(span, items.map(expression))
    case PythonTuple(span, items) => PythonTuple(span, items.map(expression))
    case PythonParenthesized(span, inner) => PythonParenthesized(span, expression(inner))
    case PythonSet(span, items) => PythonSet(span, items.map(expression))
    case PythonDict(span, entries, unpacked) => PythonDict(span, entries.map((key, item) => (expression(key), expression(item))), unpacked.map(expression))
    case PythonAttribute(span, receiver, name) => PythonAttribute(span, expression(receiver), name)
    case PythonSubscript(span, receiver, indices) => PythonSubscript(span, expression(receiver), indices.map(expression))
    case PythonCall(span, callee, arguments) => PythonCall(span, expression(callee), arguments.map(expression))
    case PythonKeywordArgument(span, name, argument) => PythonKeywordArgument(span, name, expression(argument))
    case PythonNamedExpression(span, name, assigned) => PythonNamedExpression(span, name, expression(assigned))
    case PythonBinary(span, left, operator, right) => PythonBinary(span, expression(left), operator, expression(right))
    case PythonComparison(origin, first, comparisons) =>
      val lefts = first +: comparisons.map(_._2)
      comparisons.zip(lefts).map { case ((operator, right), left) => PythonBinary(origin.replacedBy(comparisonChain.id), expression(left), operator, expression(right)) }
        .reduceLeft[PythonExpression[Normalized]]((left, right) => PythonBinary(origin.replacedBy(comparisonChain.id), left, PythonBinaryOperator.And, right))
    case PythonFormattedText(origin, parts) =>
      val replaced = origin.replacedBy(formattedText.id)
      val pieces = parts.collect {
        case Left(text) if text.nonEmpty => PythonLiteral[Normalized](replaced, PythonLiteralKind.Text, StringLiteral.quote(text))
        case Right(field) => PythonCall[Normalized](replaced, PythonName(replaced, "str"), Vector(expression(field)))
      }
      pieces.reduceLeftOption[PythonExpression[Normalized]](PythonBinary(replaced, _, PythonBinaryOperator.Plus, _))
        .getOrElse(PythonLiteral(replaced, PythonLiteralKind.Text, StringLiteral.quote("")))
    case PythonUnary(span, operator, operand) => PythonUnary(span, operator, expression(operand))
    case PythonStarred(span, starred, double) => PythonStarred(span, expression(starred), double)
    case PythonConditional(span, condition, whenTrue, whenFalse) =>
      PythonConditional(span, expression(condition), expression(whenTrue), expression(whenFalse))
    case PythonComprehension(span, kind, element, entryValue, clauses) => PythonComprehension(span, kind, expression(element),
      entryValue.map(expression), clauses.map(clause => PythonComprehensionClause(clause.origin, expression(clause.target), expression(clause.iterable),
        clause.conditions.map(expression), clause.isAsync)))
    case PythonLambda(span, parameters, body) => PythonLambda(span, parameters.map(parameter), expression(body))
    case PythonAwait(span, awaited) => PythonAwait(span, expression(awaited))
    case PythonYield(span, yielded, from) => PythonYield(span, yielded.map(expression), from)
    case PythonSlice(span, lower, upper, step) => PythonSlice(span, lower.map(expression), upper.map(expression), step.map(expression))
    case PythonAdjacentStrings(span, pieces) => PythonAdjacentStrings(span, pieces)
  }
}
