package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeIntrinsic, SharedFunction}
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralOperator}
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.types.BeDataType

/** How the binder resolves a use whose meaning depends on the static types of what it is applied to: `a | b` of two
  * sets, `len(s)` of a text, `xs.pop()` of a list. Which notation means what is an entry of a theme ([[SharedOperation]]); a
  * resolution reads those entries for one kind of use, and each theme lists its own ([[IntrinsicTheme.resolutions]]).
  * The binder asks them at one place ([[SharedOperations.resolve]]) and builds only what none resolves. What can be
  * decided without types is resolved before binding, by [[ReadIntrinsicCalls]].
  */
private[conversion] trait TypedResolution {
  /** What `use`, written in `language`, means; none when this resolution does not apply. */
  def resolve(language: ProgrammingLanguage, use: TypedUse): Option[Resolved]
}

/** A use the binder resolves by its operands' static types, with its operands bound. */
private[conversion] enum TypedUse {
  /** `receiver.name(arguments)`; `written` is the receiver as the source writes it, where it is written as names and so
    * can be read twice.
    */
  case Method(receiver: BeExpression, name: String, arguments: List[BeExpression], written: Option[NeutralExpression])
  /** `name(arguments)`, a call without receiver. */
  case Function(name: String, arguments: List[BeExpression])
  /** `first operator second`. */
  case Operator(operator: NeutralOperator, first: BeExpression, second: BeExpression)
  /** `first operator= second`, changing `first` in place. */
  case Update(operator: NeutralOperator, first: BeExpression, second: BeExpression)
}

/** What a [[TypedResolution]] resolves a use to. */
private[conversion] enum Resolved {
  /** The shared operation the use means; `otherwise` reports it as written otherwise than the source. */
  case Bound(value: BeExpression, otherwise: Option[PatternInfo] = None)
  /** No shared form, for `reason`. */
  case Unsupported(reason: UnsupportedReason)
  /** The same as `source`, another way of writing it, which the binder binds instead (Python's `xs.pop()` is
    * `xs.pop(len(xs) - 1)`); `otherwise` reports it as in [[Bound]].
    */
  case Rewritten(source: NeutralExpression, otherwise: Option[PatternInfo] = None)
}

private[conversion] object Resolved {
  def of(result: Either[UnsupportedReason, BeExpression]): Resolved = result.fold(Unsupported(_), Bound(_))
}

private[conversion] object TypedResolution {
  /** The operation of `theme` that `language` writes as the method `name` with `arity` arguments of a value of type `receiver`. */
  def method(theme: IntrinsicTheme, language: ProgrammingLanguage, receiver: BeDataType, name: String, arity: Int): Option[BeIntrinsic] =
    theme.operations.iterator.filter(operation => operation.methods(language).contains(name) && operation.methodOf(receiver).exists(_.inputs.size == arity))
      .map(_.function).collectFirst {
        case SharedFunction.BuiltIn(intrinsic) => intrinsic
        case SharedFunction.Operation(library, _) => library
      }

  /** The [[method]]s of `theme`, built by `build`. */
  def methods(theme: IntrinsicTheme)(
      build: (BeIntrinsic, BeExpression, List[BeExpression]) => Either[UnsupportedReason, BeExpression]): TypedResolution =
    (language, use) => use match {
      case TypedUse.Method(receiver, name, arguments, _) =>
        method(theme, language, receiver.staticInformationExpression.staticType, name, arguments.size).map(intrinsic => Resolved.of(build(intrinsic, receiver, arguments)))
      case _ => None
    }
}
