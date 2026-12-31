package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, ProgrammingLanguage}
import it.evadid.vm.code.defining.{BeDefineFunction, BeIntrinsic}
import it.evadid.vm.modules.SetFunctionality
import it.evadid.vm.types.BeDataType
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralOperator}
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.conversion.neutral.NeutralExpression as E

/** Sets ([[it.evadid.vm.modules.SetFunctionality]]): constructing them and their methods. Python's `{a, b}` literal
  * and Java's `new HashSet<>(…)` are read by the lowerings.
  */
private[vm] object SetIntrinsics extends IntrinsicTheme {
  override val spellings: Seq[IntrinsicSpelling] =
    Seq(Seq("Set", "of"), Seq("java", "util", "Set", "of")).map(path => IntrinsicSpelling(Java, path, None, None, items => Some(E.SetOf(items)))) ++ Seq(
      IntrinsicSpelling(Python, Seq("set"), Some(0), Some("set"), _ => Some(E.SetOf(Nil))),
      // `set([a, b])` is the set of a list literal's items; `set(c)` copies a computed collection's items.
      IntrinsicSpelling(Python, Seq("set"), Some(1), Some("set"), {
        case Seq(E.ListOf(items, element)) => Some(E.SetOf(items, element))
        case Seq(collection) => Some(E.CollectionOperation(NeutralCollectionOperation.ToSet, collection, Nil))
        case _ => None
      }))

  override def signature(intrinsic: BeIntrinsic, receiver: BeDataType): Option[BeDefineFunction] = receiver match {
    case BeDataType.SetType(element) => Some(SetFunctionality.method(intrinsic, element))
    case _ => None
  }

  override val methods: Map[(ProgrammingLanguage, String, Int), BeIntrinsic] = Map(
    (Java, "add", 1) -> BeIntrinsic.SetAdd, (Python, "add", 1) -> BeIntrinsic.SetAdd,
    // Java's `remove` and Python's `discard` ignore a missing item; Python's `remove` is read alike.
    (Java, "remove", 1) -> BeIntrinsic.SetRemove, (Python, "discard", 1) -> BeIntrinsic.SetRemove, (Python, "remove", 1) -> BeIntrinsic.SetRemove,
    (Java, "contains", 1) -> BeIntrinsic.SetContains, (Java, "size", 0) -> BeIntrinsic.SetSize,
    // Set algebra: Python's methods (its operators are read by the binder); Java changes a set in place.
    (Python, "union", 1) -> BeIntrinsic.SetUnion, (Python, "intersection", 1) -> BeIntrinsic.SetIntersection,
    (Python, "difference", 1) -> BeIntrinsic.SetDifference,
    (Java, "addAll", 1) -> BeIntrinsic.SetAddAll, (Python, "update", 1) -> BeIntrinsic.SetAddAll,
    (Java, "retainAll", 1) -> BeIntrinsic.SetRetainAll, (Python, "intersection_update", 1) -> BeIntrinsic.SetRetainAll,
    (Java, "removeAll", 1) -> BeIntrinsic.SetRemoveAll, (Python, "difference_update", 1) -> BeIntrinsic.SetRemoveAll,
    (Java, "containsAll", 1) -> BeIntrinsic.SetContainsAll, (Python, "issuperset", 1) -> BeIntrinsic.SetContainsAll)

  /** Set algebra a language writes as an operator on two sets ([[operator]]) or as a method beyond [[methods]]
    * ([[relation]]).
    */
  enum SetAlgebra {
    /** An operation of the first set taking the second. */
    case Operation(intrinsic: BeIntrinsic)
    /** Whether the second set contains the first ([[SetFunctionality.contained]]). */
    case Subset
    /** No shared form. */
    case SymmetricDifference

    /** This algebra of `first` and `second`, or why it has no shared form for them. */
    def of(first: BeExpression, second: BeExpression): Either[UnsupportedReason, BeFunctionCall] = this match {
      case Operation(intrinsic) => SetFunctionality.bound(intrinsic, first, List(second))
      case Subset => SetFunctionality.contained(first, second)
      case SymmetricDifference => Left(UnsupportedReason.SymmetricDifference)
    }
  }

  import SetAlgebra.{Operation, Subset, SymmetricDifference}

  /** Python's operators on two sets; values of unknown type keep the operator's ordinary meaning. */
  private val operators: Map[(ProgrammingLanguage, NeutralOperator), SetAlgebra] = Map(
    (Python, NeutralOperator.BitOr) -> Operation(BeIntrinsic.SetUnion), (Python, NeutralOperator.BitAnd) -> Operation(BeIntrinsic.SetIntersection),
    (Python, NeutralOperator.Minus) -> Operation(BeIntrinsic.SetDifference), (Python, NeutralOperator.GreaterEqual) -> Operation(BeIntrinsic.SetContainsAll),
    (Python, NeutralOperator.LessEqual) -> Subset, (Python, NeutralOperator.BitXor) -> SymmetricDifference)

  /** Python's `a op= b` on two sets ([[NeutralCollectionOperation.Update]]), which changes `a` in place. */
  private val updates: Map[(ProgrammingLanguage, NeutralOperator), SetAlgebra] = Map(
    (Python, NeutralOperator.BitOr) -> Operation(BeIntrinsic.SetAddAll), (Python, NeutralOperator.BitAnd) -> Operation(BeIntrinsic.SetRetainAll),
    (Python, NeutralOperator.Minus) -> Operation(BeIntrinsic.SetRemoveAll))

  /** Python's `a.issubset(b)`, which [[methods]] cannot hold, as it is `b`'s operation. */
  private val relations: Map[(ProgrammingLanguage, String), SetAlgebra] = Map((Python, "issubset") -> Subset)

  /** The set algebra `language` writes as `operator` between two sets, if any. */
  private[conversion] def operator(language: ProgrammingLanguage, operator: NeutralOperator): Option[SetAlgebra] = operators.get((language, operator))

  /** The change in place `a operator= b` makes to the set `a` in `language`; any other operator (`^=`) is reported as
    * the symmetric difference, the only other one Python has on sets.
    */
  private[conversion] def update(language: ProgrammingLanguage, operator: NeutralOperator): SetAlgebra =
    updates.getOrElse((language, operator), SymmetricDifference)

  /** The set algebra `language` writes as the method `name` of a set taking one other set, if any. */
  def relation(language: ProgrammingLanguage, name: String): Option[SetAlgebra] = relations.get((language, name))
}
