package it.evadid.vm.pipeline.pythoncode

/** Module 3: which valid Python has no shared form, and why. The syntax tree holds the program as written; the adjusting
  * step ([[AdjustPythonUnsupported]]) asks here for each statement and expression and keeps those with a reason as
  * unsupported parts. Children may already be adjusted, so decisions look through unsupported children
  * ([[unwrapped]]). Unpacking (`*items`, `**options`) is decided by the call or display that holds it.
  */
object PythonUnsupported {
  val unpackingArguments = "Unpacking arguments with * or ** is not supported."
  val unpackingItems = "Unpacking with * is not supported."
  val severalLoopVariables = "Loops over several variables are not supported."
  private val yieldReason = "yield is not supported."
  private val sliceReason = "Slices are not supported."

  /** The node an adjusted child replaced, or the child itself. */
  def unwrapped(expression: PythonExpression): PythonExpression = expression match {
    case PythonUnsupportedExpression(_, _, original) => original
    case other => other
  }

  /** A target the shared tree assigns: a name, a dotted name (`self.size`) or one subscript of either (`items[0]`). */
  private def assignable(target: PythonExpression): Boolean = unwrapped(target) match {
    case PythonSubscript(_, receiver, Vector(index)) => dotted(receiver) && !unwrapped(index).isInstanceOf[PythonSlice]
    case other => dotted(other)
  }

  private def dotted(expression: PythonExpression): Boolean = unwrapped(expression) match {
    case _: PythonName => true
    case PythonAttribute(_, receiver, _) => dotted(receiver)
    case _ => false
  }

  private def isYield(expression: PythonExpression): Boolean = unwrapped(expression).isInstanceOf[PythonYield]

  private def readableHint(hint: PythonTypeHint): Boolean = !hint.isInstanceOf[PythonTypeHint.Other]

  /** Why a statement or definition has no shared form. */
  def statement(statement: PythonStatement): Option[String] = statement match {
    case _: PythonWith => Some("with statements are not supported.")
    case _: PythonMatch => Some("match statements are not supported.")
    case _: PythonAssert => Some("assert statements are not supported.")
    case _: PythonNonlocal => Some("nonlocal is not supported.")
    case _: PythonTypeAlias => Some("Type aliases are not supported.")
    case PythonImport(_, _, alias, others) if alias.nonEmpty || others.nonEmpty => Some("This form of import is not supported.")
    case value: PythonImportFrom if value.level > 0 || value.aliases.nonEmpty => Some("This form of import is not supported.")
    case PythonDelete(_, target) if !(unwrapped(target) match {
        case PythonSubscript(_, _, indices) => indices.forall(index => !unwrapped(index).isInstanceOf[PythonSlice])
        case _ => false
      }) => Some("Only del of one entry (del d[k]) is supported.")
    case PythonExpressionStatement(_, value) if isYield(value) => Some(yieldReason)
    case PythonChainedAssignment(_, _, value) => Some(if isYield(value) then yieldReason else "Chained assignments (a = b = c) are not supported.")
    case PythonAssignment(_, _, _, Some(value)) if isYield(value) => Some(yieldReason)
    case PythonAssignment(_, target, hint, _) if hint.nonEmpty && (!assignable(target) || !hint.forall(readableHint)) =>
      Some("This type annotation is not supported.")
    case PythonAssignment(_, target, _, _) if unwrapped(target) match {
        case _: PythonTuple | _: PythonList | _: PythonStarred => true
        case _ => false
      } => Some("Unpacking assignments are not supported.")
    case PythonAssignment(_, target, _, _) if !assignable(target) => Some("This assignment target is not supported.")
    case PythonAugmentedAssignment(_, _, _, value) if isYield(value) => Some(yieldReason)
    case PythonAugmentedAssignment(_, target, _, _) if !assignable(target) => Some("This assignment target is not supported.")
    case definition: PythonFunctionDef => function(definition)
    case definition: PythonClassDef =>
      Option.when(definition.decorators.nonEmpty)("Class decorators are not supported.")
        .orElse(Option.when(!definition.bases.forall(base => unwrapped(base) match {
          case _: PythonKeywordArgument => true
          case other => assignable(other)
        }))("Inheritance is not supported."))
    case _ => None
  }

  private def function(definition: PythonFunctionDef): Option[String] =
    Option.when(definition.decorators.exists(decorator => !decorator.forall(char => char.isLetterOrDigit || char == '_')))(
      "Decorators with arguments or dotted names are not supported.")
      .orElse(Option.when(definition.parameters.exists(_.kind != PythonParameterKind.Plain))("Parameters with *, ** or / are not supported."))
      .orElse(Option.when(!(definition.parameters.flatMap(_.typeHint) ++ definition.returnType).forall(readableHint))(
        "These type hints are not supported."))

  /** Why an expression has no shared form, as far as its own syntax tells. */
  def expression(expression: PythonExpression): Option[String] = expression match {
    case _: PythonConditional => Some("Conditional expressions (a if c else b) are not supported.")
    case _: PythonComprehension => Some("Comprehensions and generator expressions are not supported.")
    case _: PythonLambda => Some("Lambdas are not supported.")
    case _: PythonAwait => Some("await is not supported.")
    case _: PythonYield => Some(yieldReason)
    case _: PythonSlice => Some(sliceReason)
    case PythonSubscript(_, _, indices) if indices.exists(index => unwrapped(index).isInstanceOf[PythonSlice]) => Some(sliceReason)
    case PythonLiteral(_, PythonLiteralKind.Ellipsis, _) => Some("The ellipsis ... is not supported.")
    case PythonLiteral(_, PythonLiteralKind.Imaginary, _) => Some("Complex numbers are not supported.")
    case PythonLiteral(_, PythonLiteralKind.PrefixedText, _) => Some("String prefixes such as f, r and b are not supported.")
    case _: PythonAdjacentStrings => Some("Adjacent strings without + between them are not supported.")
    case dict: PythonDict if dict.unpacked.nonEmpty => Some("Unpacking with ** is not supported.")
    case _ => None
  }
}
