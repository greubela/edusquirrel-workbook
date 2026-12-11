package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, ProgrammingLanguage}
import it.evadid.vm.code.defining.{BeDefineFunction, BeIntrinsic}
import it.evadid.vm.modules.SetFunctionality
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.NeutralCollectionOperation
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
}
