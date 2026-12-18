package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{Origin, PatternInfo, PipelineLayer, PipelineLocation, PipelineMessage, StepResult}
import it.evadid.vm.conversion.layer.{Program, SourceProgram}
import it.evadid.vm.conversion.layer.PhaseRewrite
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized}
import it.evadid.vm.conversion.layer.AppliedPattern

/** The adjusting step for Python: a Normalized tree with every statement and expression without a shared form
  * ([[PythonUnsupported]]) replaced by [[PythonUnsupportedStatement]] or [[PythonUnsupportedExpression]] with its reason,
  * top-down, so the lowering reads only what the shared tree can represent. The nodes that exist up to Normalized cannot
  * reach the Adjusted tree: each of them has a reason. Unpacking is decided where it stands: an argument (`f(*args)`),
  * an item (`[*rest]`), several loop variables (`for i, x in …`). A function defined again with another number of
  * parameters replaces the earlier one in Python, while the shared tree keeps both as overloads, so it has no shared form.
  */
private[conversion] object AdjustPythonUnsupported extends PhaseRewrite[PythonModule[Normalized], PythonModule[Adjusted]] {
  override val id = "python-adjust-unsupported"

  override val layer: PipelineLayer = PipelineLayer.Adjusted

  override val description: LanguageMap[HumanLanguage] = PipelineMessage(
    "Python without a shared form becomes an unsupported part with its reason.",
    "Python ohne gemeinsame Form wird ein nicht unterstützter Teil mit seinem Grund.", "Le Python sans forme commune devient une partie non prise en charge, avec sa raison.")

  /** Relevant, as [[unsupportedExpression]]: only Python keeps the part, as its text; other languages, blocks and
    * diagrams lose it.
    */
  val unsupportedStatement: PatternInfo = PatternInfo("python-unsupported-statement", relevant = true,
    "A definition or statement without a shared form becomes an unsupported part.",
    "Eine Definition oder Anweisung ohne gemeinsame Form wird ein nicht unterstützter Teil.", "Une définition ou instruction sans forme commune devient une partie non prise en charge.")
  val unsupportedExpression: PatternInfo = PatternInfo("python-unsupported-expression", relevant = true,
    "An expression without a shared form becomes an unsupported part.", "Ein Ausdruck ohne gemeinsame Form wird ein nicht unterstützter Teil.", "Une expression sans forme commune devient une partie non prise en charge.")

  override val patterns: Vector[PatternInfo] = Vector(unsupportedStatement, unsupportedExpression)

  /** Each unsupported part, reported with its reason. */
  override def rewrite(read: SourceProgram[PythonModule[Normalized]]): StepResult[Program[PythonModule[Adjusted]]] = {
    val adjusted = read.program.map(module)

    def reported(pattern: PatternInfo, origin: Origin, reason: String) =
      AppliedPattern.diagnostic(pattern, PipelineMessage(s"Not supported: $reason", s"Nicht unterstützt: $reason", s"Non pris en charge : $reason"), PipelineLocation.of(origin))

    StepResult.Succeeded(adjusted, adjusted.subtree.toVector.collect {
      case node: PythonUnsupportedStatement => reported(unsupportedStatement, node.origin, node.reason)
      case node: PythonUnsupportedExpression => reported(unsupportedExpression, node.origin, node.reason)
    })
  }

  def module(value: PythonModule[Normalized]): PythonModule[Adjusted] = PythonModule(value.origin, statements(value.statements))

  private def block(value: PythonBlock[Normalized]): PythonBlock[Adjusted] = PythonBlock(value.origin, statements(value.statements))

  /** The statements of a module or block, each function that defines an earlier one's name again with another number of
    * parameters an unsupported part.
    */
  private def statements(values: Vector[PythonStatement[Normalized]]): Vector[PythonStatement[Adjusted]] = values.zipWithIndex.map {
    case (definition: PythonFunctionDef[Normalized], index) if values.take(index).exists {
      case earlier: PythonFunctionDef[Normalized] => earlier.name == definition.name && earlier.parameters.size != definition.parameters.size
      case _ => false
    } => PythonUnsupportedStatement(definition.origin.replacedBy(unsupportedStatement.id),
      s"Python replaces the function ${definition.name} defined before by this one; the shared form keeps functions of one name " +
        "and other numbers of parameters as overloads.", definition)
    case (other, _) => statement(other)
  }

  private def parameter(value: PythonParameter[Normalized]): PythonParameter[Adjusted] =
    PythonParameter(value.origin, value.name, value.typeHint, value.default.map(expression), value.kind)

  private def unsupported(value: PythonExpression[Normalized], reason: String): PythonExpression[Adjusted] =
    PythonUnsupportedExpression(value.origin.replacedBy(unsupportedExpression.id), reason, value)

  /** Items of a call or display, each unpacked one an unsupported part. */
  private def items(values: Vector[PythonExpression[Normalized]], reason: String): Vector[PythonExpression[Adjusted]] = values.map {
    case starred: PythonStarred[Normalized] => unsupported(starred, reason)
    case other => expression(other)
  }

  def statement(value: PythonStatement[Normalized]): PythonStatement[Adjusted] = PythonUnsupported.statement(value) match {
    case Some(reason) => PythonUnsupportedStatement(value.origin.replacedBy(unsupportedStatement.id), reason, value)
    case None => value match {
      case PythonComment(span, text) => PythonComment(span, text)
      case PythonUnparsable(span, reason) => PythonUnparsable(span, reason)
      case PythonPass(span) => PythonPass(span)
      case PythonDelete(span, target) => PythonDelete(span, expression(target))
      case PythonGlobal(span, names) => PythonGlobal(span, names)
      case PythonImport(span, module, alias, others) => PythonImport(span, module, alias, others)
      case PythonImportFrom(span, module, names, importAll, level, aliases) => PythonImportFrom(span, module, names, importAll, level, aliases)
      case PythonReturn(span, result) => PythonReturn(span, result.map(expression))
      case PythonIf(span, condition, thenBlock, elseBlock) => PythonIf(span, expression(condition), block(thenBlock), elseBlock.map(block))
      case PythonWhile(span, condition, body, elseBlock) => PythonWhile(span, expression(condition), block(body), elseBlock.map(block))
      case PythonFor(span, target, iterable, body, elseBlock, isAsync) => PythonFor(span, target match {
        case several: PythonTuple[Normalized] => unsupported(several, PythonUnsupported.severalLoopVariables)
        case one => expression(one)
      }, expression(iterable), block(body), elseBlock.map(block), isAsync)
      case PythonFunctionDef(span, name, parameters, returnType, body, isAsync, decorators, signature) =>
        PythonFunctionDef(span, name, parameters.map(parameter), returnType, block(body), isAsync, decorators, signature)
      case PythonClassDef(span, name, bases, body, isAsync, decorators) => PythonClassDef(span, name, bases.map(expression), block(body), isAsync, decorators)
      case PythonAssignment(span, target, hint, assigned) => PythonAssignment(span, expression(target), hint, assigned.map(expression))
      case PythonExpressionStatement(span, evaluated) => PythonExpressionStatement(span, expression(evaluated))
      // Constructs that never have a shared form; PythonUnsupported gives each a reason, so these are not reached.
      case other@(_: PythonWith[?] | _: PythonMatch[?] | _: PythonAssert[?] | _: PythonNonlocal[?] | _: PythonTypeAlias[?] |
                  _: PythonChainedAssignment[?] | _: PythonBreak[?] | _: PythonContinue[?] | _: PythonRaise[?] | _: PythonTry[?]) =>
        PythonUnsupportedStatement(other.origin.replacedBy(unsupportedStatement.id), UnsupportedReason.NoSharedStatement.english, other)
    }
  }

  def expression(value: PythonExpression[Normalized]): PythonExpression[Adjusted] = PythonUnsupported.expression(value) match {
    case Some(reason) => unsupported(value, reason)
    case None => value match {
      case PythonLiteral(span, kind, raw) => PythonLiteral(span, kind, raw)
      case PythonName(span, name) => PythonName(span, name)
      case PythonList(span, values) => PythonList(span, items(values, PythonUnsupported.unpackingItems))
      case PythonTuple(span, values) => PythonTuple(span, items(values, PythonUnsupported.unpackingItems))
      case PythonParenthesized(_, inner) => expression(inner)
      case PythonSet(span, values) => PythonSet(span, items(values, PythonUnsupported.unpackingItems))
      case PythonDict(span, entries, unpacked) => PythonDict(span, entries.map((key, item) => (expression(key), expression(item))), unpacked.map(expression))
      case PythonAttribute(span, receiver, name) => PythonAttribute(span, expression(receiver), name)
      case PythonSubscript(span, receiver, indices) => PythonSubscript(span, expression(receiver), indices.map(expression))
      // The one index of a list (`items[a:b]`); PythonUnsupported rejects steps and slices among several indices.
      case PythonSlice(span, lower, upper, step) => PythonSlice(span, lower.map(expression), upper.map(expression), step.map(expression))
      case PythonCall(span, callee, arguments) => PythonCall(span, expression(callee), items(arguments, PythonUnsupported.unpackingArguments))
      case PythonKeywordArgument(span, name, argument) => PythonKeywordArgument(span, name, expression(argument))
      case PythonBinary(span, left, operator, right) => PythonBinary(span, expression(left), operator, expression(right))
      case PythonUnary(span, operator, operand) => PythonUnary(span, operator, expression(operand))
      // Constructs that never have a shared form; PythonUnsupported gives each a reason, so these are not reached.
      case other@(_: PythonStarred[?] | _: PythonConditional[?] | _: PythonComprehension[?] | _: PythonLambda[?] | _: PythonAwait[?] |
                  _: PythonYield[?] | _: PythonAdjacentStrings[?] | _: PythonNamedExpression[?]) =>
        unsupported(other, UnsupportedReason.NoSharedExpression.english)
    }
  }
}
