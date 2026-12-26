package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.diagnostics.UnsupportedReason as Reason
import it.evadid.vm.conversion.layer.Phase.Normalized

/** Module 3: which valid Python has no shared form, and why. The adjusting step ([[AdjustPythonUnsupported]]) asks
  * here for each statement and expression of the Normalized tree, top-down, and keeps those with a reason as unsupported
  * parts. The constructs that never have a shared form (their nodes exist up to Normalized) always have a reason here.
  * Unpacking in a call (`f(*args)`) and several loop variables are the adjusting step's to decide where they stand.
  */
private[conversion] object PythonUnsupported {
  private val yieldReason = Reason.Construct("yield")

  /** A target the shared tree assigns: a name, a dotted name (`self.size`) or one subscript of either (`items[0]`). */
  private def assignable(target: PythonExpression[Normalized]): Boolean = target match {
    case PythonSubscript(_, receiver, Vector(index)) => dotted(receiver) && !index.isInstanceOf[PythonSlice[?]]
    case other => dotted(other)
  }

  private def dotted(expression: PythonExpression[Normalized]): Boolean = expression match {
    case _: PythonName[?] => true
    case PythonAttribute(_, receiver, _) => dotted(receiver)
    case _ => false
  }

  private def isYield(expression: PythonExpression[Normalized]): Boolean = expression.isInstanceOf[PythonYield[?]]

  private def readableHint(hint: PythonTypeHint): Boolean = !hint.isInstanceOf[PythonTypeHint.Other]

  /** Why a statement or definition has no shared form. */
  def statement(statement: PythonStatement[Normalized]): Option[Reason] = statement match {
    case _: PythonWith[?] => Some(Reason.Construct("with"))
    case _: PythonMatch[?] => Some(Reason.Construct("match"))
    case _: PythonAssert[?] => Some(Reason.Construct("assert"))
    case _: PythonNonlocal[?] => Some(Reason.Construct("nonlocal"))
    case _: PythonTypeAlias[?] => Some(Reason.TypeAliases)
    case PythonImport(_, _, alias, others) if alias.nonEmpty || others.nonEmpty => Some(Reason.ImportForm)
    case value: PythonImportFrom[Normalized] if value.level > 0 || value.aliases.nonEmpty => Some(Reason.ImportForm)
    case PythonDelete(_, target) if !(target match {
      case PythonSubscript(_, _, indices) => indices.forall(index => !index.isInstanceOf[PythonSlice[?]])
      case _ => false
    }) => Some(Reason.DeleteOneEntry)
    case PythonExpressionStatement(_, value) if isYield(value) => Some(yieldReason)
    case _: PythonTry[?] => Some(Reason.Construct("try"))
    case _: PythonRaise[?] => Some(Reason.Construct("raise"))
    case _: PythonBreak[?] => Some(Reason.Construct("break"))
    case _: PythonContinue[?] => Some(Reason.Construct("continue"))
    case PythonChainedAssignment(_, _, value) => Some(if isYield(value) then yieldReason else Reason.ChainedAssignments)
    case PythonAssignment(_, _, _, Some(value)) if isYield(value) => Some(yieldReason)
    case PythonAssignment(_, target, hint, _) if hint.nonEmpty && (!assignable(target) || !hint.forall(readableHint)) =>
      Some(Reason.TypeAnnotation)
    case PythonAssignment(_, target, _, _) if target match {
      case _: PythonTuple[?] | _: PythonList[?] | _: PythonStarred[?] => true
      case _ => false
    } => Some(Reason.UnpackingAssignments)
    case PythonAssignment(_, target, _, _) if !assignable(target) => Some(Reason.AssignmentTarget)
    case definition: PythonFunctionDef[Normalized] => function(definition)
    case definition: PythonClassDef[Normalized] =>
      Option.when(definition.decorators.nonEmpty)(Reason.ClassDecorators)
        .orElse(Option.when(!definition.bases.forall(base => base match {
          case _: PythonKeywordArgument[?] => true
          case other => assignable(other)
        }))(Reason.Inheritance))
    case _ => None
  }

  private def function(definition: PythonFunctionDef[Normalized]): Option[Reason] =
    Option.when(definition.decorators.exists(decorator => !decorator.forall(char => char.isLetterOrDigit || char == '_')))(Reason.DecoratorArguments)
      .orElse(Option.when(definition.parameters.exists(_.kind != PythonParameterKind.Plain))(Reason.SpecialParameters))
      .orElse(Option.when(!(definition.parameters.flatMap(_.typeHint) ++ definition.returnType).forall(readableHint))(Reason.TypeHints))

  /** Why an expression has no shared form, as far as its own syntax tells. */
  def expression(expression: PythonExpression[Normalized]): Option[Reason] = expression match {
    case _: PythonConditional[?] => Some(Reason.ConditionalExpressions)
    case _: PythonComprehension[?] => Some(Reason.Comprehensions)
    case _: PythonLambda[?] => Some(Reason.Lambdas)
    case _: PythonAwait[?] => Some(Reason.Construct("await"))
    case _: PythonYield[?] => Some(yieldReason)
    case PythonSlice(_, _, _, Some(_)) => Some(Reason.SliceStep)
    case PythonSubscript(_, _, indices) if indices.size > 1 && indices.exists(index => index.isInstanceOf[PythonSlice[?]]) => Some(Reason.Slices)
    case PythonLiteral(_, PythonLiteralKind.Ellipsis, _) => Some(Reason.Ellipsis)
    case PythonLiteral(_, PythonLiteralKind.Imaginary, _) => Some(Reason.ComplexNumbers)
    case PythonLiteral(_, PythonLiteralKind.PrefixedText, raw) if raw.toLowerCase.startsWith("f\"") || raw.toLowerCase.startsWith("f'") => Some(Reason.FStringFormat)
    case PythonLiteral(_, PythonLiteralKind.PrefixedText, _) => Some(Reason.StringPrefixes)
    case _: PythonAdjacentStrings[?] => Some(Reason.AdjacentStrings)
    case dict: PythonDict[Normalized] if dict.unpacked.nonEmpty => Some(Reason.UnpackingEntries)
    case _: PythonStarred[?] => Some(Reason.UnpackingItems)
    case PythonNamedExpression(_, name, _) => Some(Reason.Construct(s"$name := ..."))
    case _ => None
  }
}
