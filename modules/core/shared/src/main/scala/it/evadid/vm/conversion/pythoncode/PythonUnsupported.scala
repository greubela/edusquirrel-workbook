package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.diagnostics.UnsupportedReason as Reason
import it.evadid.vm.conversion.layer.Phase.Normalized
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.naming.SourceNames

/** Module 3: which valid Python has no shared form, and why. The adjusting step ([[AdjustPythonUnsupported]]) asks
  * here for each statement and expression of the Normalized tree, top-down, and keeps those with a reason as unsupported
  * parts. The constructs that never have a shared form (their nodes exist up to Normalized) always have a reason here.
  * Unpacking in a call (`f(*args)`) and several loop variables are the adjusting step's to decide where they stand.
  *
  * Everything a node cannot do on its own is decided here. The lowering ([[PythonToNeutral]]) adds only reasons that
  * need more than the node: where it stands (a function inside a function, `@staticmethod` outside a class, a slice or
  * keyword argument outside a subscript or call), what its names refer to (an import of a module neither known nor the
  * program's, `turtle.Turtle()` where the program has no such class, a function hiding a module variable, a callee),
  * what its operands are known to be (a range's step), and a loop over a counter the body assigns.
  */
private[conversion] object PythonUnsupported {
  /** Python's module for abstract classes, its class that marks one and its decorator that marks a method without code. */
  val abstractModule: String = "abc"
  val abstractBase: String = "ABC"
  val abstractDecorator: String = "abstractmethod"

  private val yieldReason = Reason.Construct("yield")

  /** A target the shared tree assigns: a name, a dotted name (`self.size`) or one entry of either (`items[0]`), also
    * inside another one (`grid[0][1]`).
    */
  private def assignable(target: PythonExpression[Normalized]): Boolean = target match {
    case PythonSubscript(_, receiver, Vector(index)) => assignable(receiver) && !index.isInstanceOf[PythonSlice[?]]
    case other => dotted(other)
  }

  private def dotted(expression: PythonExpression[Normalized]): Boolean = expression match {
    case _: PythonName[?] => true
    case PythonAttribute(_, receiver, _) => dotted(receiver)
    case _ => false
  }

  private def isYield(expression: PythonExpression[Normalized]): Boolean = expression.isInstanceOf[PythonYield[?]]

  private def readableHint(hint: PythonTypeHint): Boolean = !hint.isInstanceOf[PythonTypeHint.Other]

  /** The names a statement defines ([[PythonBindings.byItself]]) and the attribute of the current object it assigns. */
  private def defined(statement: PythonStatement[Normalized]): Seq[String] = PythonBindings.byItself(statement).toSeq ++ (statement match {
    case PythonAssignment(_, PythonAttribute(_, PythonName(_, "self"), name), _, _) => Seq(name)
    case _ => Nil
  })

  /** Why a statement or definition has no shared form, one that defines a name Python has itself included. */
  def statement(statement: PythonStatement[Normalized]): Option[Reason] =
    shape(statement).orElse(SourceNames.taken(defined(statement), AppLanguage.Python))

  private def shape(statement: PythonStatement[Normalized]): Option[Reason] = statement match {
    case _: PythonWith[?] => Some(Reason.Construct("with"))
    case _: PythonMatch[?] => Some(Reason.Construct("match"))
    case _: PythonAssert[?] => Some(Reason.Construct("assert"))
    case _: PythonNonlocal[?] => Some(Reason.Construct("nonlocal"))
    case _: PythonTypeAlias[?] => Some(Reason.TypeAliases)
    case PythonImport(_, _, alias, others) if alias.nonEmpty || others.nonEmpty => Some(Reason.ImportForm)
    case value: PythonImportFrom[Normalized] if value.level > 0 || value.aliases.nonEmpty => Some(Reason.ImportForm)
    case PythonDelete(_, target) if !(target match {
      case PythonSubscript(_, _, Vector(index)) => !index.isInstanceOf[PythonSlice[?]]
      case _ => false
    }) => Some(Reason.DeleteOneEntry)
    case PythonWhile(_, _, _, Some(_)) => Some(Reason.Construct("while ... else"))
    case loop: PythonFor[Normalized] if loop.elseBlock.nonEmpty || loop.isAsync => Some(Reason.Construct("for ... else"))
    case loop: PythonFor[Normalized] if !loop.target.isInstanceOf[PythonName[?]] => Some(Reason.LoopVariable)
    case PythonExpressionStatement(_, value) if isYield(value) => Some(yieldReason)
    case attempt: PythonTry[Normalized] =>
      Option.when(attempt.finallyBlock.nonEmpty)(Reason.Construct("finally"))
        .orElse(Option.when(attempt.elseBlock.nonEmpty)(Reason.Construct("try ... else")))
        .orElse(attempt.handlers.flatMap(handler).headOption)
    case PythonRaise(_, None, _) => Some(Reason.Construct("raise"))
    case PythonRaise(_, _, Some(_)) => Some(Reason.Construct("raise ... from"))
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
    // A declaration without a value declares a name.
    case PythonAssignment(_, target, _, None) if !target.isInstanceOf[PythonName[?]] => Some(Reason.TypeAnnotation)
    case definition: PythonFunctionDef[Normalized] => function(definition)
    case definition: PythonClassDef[Normalized] =>
      Option.when(definition.decorators.nonEmpty)(Reason.ClassDecorators)
        .orElse(Option.when(definition.bases.filterNot(marksAbstract).size > 1 ||
          definition.bases.dropRight(1).exists(marksAbstract) || !definition.bases.forall(_.isInstanceOf[PythonName[?]]))(Reason.OneSuperclass))
        .orElse(classShape(definition))
    case _ => None
  }

  private def handler(handler: PythonExceptHandler[Normalized]): Option[Reason] = handler.exception match {
    case _ if handler.isGroup => Some(Reason.Construct("except*"))
    case None => Some(Reason.CatchWithoutClass)
    case Some(_: PythonName[?]) => None
    case Some(_) => Some(Reason.MultiCatch)
  }

  /** Why a class has no shared form for its methods and body: special methods other than `__init__`, a method without
    * `self` that is not static, or statements other than methods and attributes, which have no reason of their own.
    */
  private def classShape(definition: PythonClassDef[Normalized]): Option[Reason] = {
    val members = definition.members.filter {
      case _: PythonPass[?] | _: PythonComment[?] => false
      case PythonExpressionStatement(_, _: PythonLiteral[?]) => false
      case _ => true
    }
    val methods = members.collect { case method: PythonFunctionDef[Normalized] => method }
    Option.when(methods.exists(method => method.name != "__init__" && method.name.startsWith("__") && method.name.endsWith("__")))(Reason.SpecialMethods)
      .orElse(Option.when(methods.exists(method => !method.decorators.contains("staticmethod") && !method.parameters.headOption.exists(_.name == "self")))(
        Reason.ConstructorSelf))
      .orElse(Option.when(members.exists {
        case _: PythonFunctionDef[?] => false
        case PythonAssignment(_, PythonName(_, _) | PythonSubscript(_, PythonName(_, _), _), _, _) => false
        case member => statement(member).isEmpty
      })(Reason.PythonClassBody))
  }

  /** Whether the base `base` of a class marks it as abstract (`ABC`), which Python wants last; no program has a class of
    * this name ([[SourceNames.taken]]).
    */
  def marksAbstract(base: PythonExpression[?]): Boolean = base match {
    case PythonName(_, name) => name == abstractBase
    case _ => false
  }

  def isAbstract(method: PythonFunctionDef[?]): Boolean = method.decorators.contains(abstractDecorator)

  /** Why an abstract method has no shared form: none has code (a `...` or text in its place is none), and a subclass
    * overrides it.
    */
  private def abstractMethod(method: PythonFunctionDef[Normalized]): Option[Reason] =
    Option.when(method.body.statements.exists {
        case _: PythonPass[?] | _: PythonComment[?] | PythonExpressionStatement(_, _: PythonLiteral[?]) => false
        case _ => true
      })(Reason.AbstractMethodWithBody(method.name))
      .orElse(Option.when(method.name == "__init__" || method.decorators.contains("staticmethod") ||
        PythonMemberVisibility.of(method.name).exists(_._2 == BeVisibility.Private))(Reason.AbstractNotOverridable(method.name)))

  /** Why a function or method has no shared form. Decorators other than `@staticmethod` and `@abstractmethod` and `async` have none; Java and
    * Snap have no default parameter values, so dropping them would change calls that omit them.
    */
  private def function(definition: PythonFunctionDef[Normalized]): Option[Reason] =
    Option.when(definition.decorators.exists(decorator => !decorator.forall(char => char.isLetterOrDigit || char == '_')))(Reason.DecoratorArguments)
      .orElse(Option.when(definition.decorators.exists(!Set("staticmethod", abstractDecorator)(_)) || definition.isAsync)(Reason.FunctionDecorators))
      .orElse(Option.when(isAbstract(definition))(abstractMethod(definition)).flatten)
      .orElse(Option.when(definition.parameters.exists(_.kind != PythonParameterKind.Plain))(Reason.SpecialParameters))
      .orElse(Option.when(!(definition.parameters.flatMap(_.typeHint) ++ definition.returnType).forall(readableHint))(Reason.TypeHints))
      .orElse(Option.when(definition.parameters.exists(_.default.nonEmpty))(Reason.DefaultParameters(definition.name)))

  /** Why an expression has no shared form, as far as its own syntax tells. */
  def expression(expression: PythonExpression[Normalized]): Option[Reason] = expression match {
    case _: PythonConditional[?] => Some(Reason.ConditionalExpressions)
    case PythonTable(_, _, _) => None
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
    case _: PythonTuple[?] => Some(Reason.Construct("(..., ...)"))
    case PythonSubscript(_, _, indices) if indices.size > 1 => Some(Reason.Construct("[...]"))
    case PythonBinary(_, PythonLiteral(_, PythonLiteralKind.Text, _), PythonBinaryOperator.Remainder, _) => Some(Reason.TextFormatting)
    // Membership (`in`, `not in`) is a collection operation of its own.
    case PythonBinary(_, _, operator, _) if operator != PythonBinaryOperator.In && operator != PythonBinaryOperator.NotIn &&
      NeutralOperator.bySymbol(operator.symbol).isEmpty => Some(Reason.Operator(operator.symbol))
    case PythonUnary(_, operator, _) if NeutralOperator.bySymbol(operator.symbol).isEmpty => Some(Reason.Operator(operator.symbol))
    case _ => None
  }
}
