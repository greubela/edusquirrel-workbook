package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, Scala}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.defining.BeIntrinsic.*
import it.evadid.vm.conversion.neutral.NeutralCollectionOperation
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.execution.behaviour.{Behaviour, CollectionOperands, CollectionResult, RuntimeValue}
import it.evadid.vm.execution.behaviour.CollectionResult.{Answers, Changes, Creates}
import it.evadid.vm.execution.behaviour.StoredCollection.SetItems
import it.evadid.vm.modules.SetFunctionality
import it.evadid.vm.types.BeDataType.SetType

/** Sets ([[it.evadid.vm.modules.SetFunctionality]]): constructing them and their methods. Python's `{a, b}` literal
  * and Java's `new HashSet<>(…)` are read by the lowerings. Java changes a set in place only: it has no notation for the
  * algebra that makes a new one, which its writer places in an assignment.
  */
private[vm] object SetIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.*
  import SourceForm.{Method, Operator, operand}

  private def setMethod(intrinsic: BeIntrinsic)(notations: (ProgrammingLanguage, Notation)*)(behaviour: CollectionOperands => CollectionResult): SharedOperation =
    SharedOperation.onCollection(intrinsic) { case SetType(item) => SetFunctionality.method(intrinsic, item) }(notations *)(
      Behaviour.OnCollections(behaviour))

  /** The set's items joined with the argument's, after its own. */
  private def joined(call: CollectionOperands) = SetItems((call.members ++ call.keysOf(0)).distinct)

  private def shared(call: CollectionOperands) = {
    val others = call.collection(0).visited
    SetItems(call.members.filter(others.contains))
  }

  private def without(call: CollectionOperands) = {
    val others = call.collection(0).visited
    SetItems(call.members.filterNot(others.contains))
  }

  override val operations: Seq[SharedOperation] = Seq(
    SharedOperation.construction(SetOf)(Java -> syntax, Scala -> syntax, Python -> syntax)(
      Behaviour.OnCollections(call => Creates(SetItems(call.arguments.values.map(CollectionOperands.key).distinct.toVector)))),
    SharedOperation.construction(SetFrom)(Java -> syntax, Scala -> syntax, Python -> call("set"))(
      Behaviour.OnCollections(call => Creates(SetItems(call.keysOf(0).distinct)))),
    setMethod(SetAdd)(Java -> method("add"), Scala -> method("add").reading(Method("addOne")), Python -> method("add"))(call =>
      Changes(if call.members.contains(call.key(0)) then call.called else SetItems(call.members :+ call.key(0)))),
    // Java's `remove` and Python's `discard` ignore a missing item; Python's `remove` is read alike.
    setMethod(SetRemove)(Java -> method("remove"), Scala -> method("remove").reading(Method("subtractOne")), Python -> method("discard").reading(Method("remove")))(call =>
      Changes(SetItems(call.members.filterNot(_ == call.key(0))))),
    setMethod(SetContains)(Java -> method("contains"), Scala -> method("contains"),
      Python -> shape(E.CollectionOperation(NeutralCollectionOperation.Contains, operand(0), Seq(operand(1)))))(
      call => Answers(RuntimeValue.truth(call.members.contains(call.key(0))))),
    setMethod(SetSize)(Java -> method("size"), Scala -> field("size").reading(Method("size")), Python -> call("len"))(call => Answers(RuntimeValue.Num(call.members.size.toDouble))),
    setMethod(SetUnion)(Scala -> operator("|").reading(Method("union")), Python -> operator("|").reading(Method("union")))(call => Creates(joined(call))),
    setMethod(SetIntersection)(Scala -> operator("&").reading(Method("intersect")), Python -> operator("&").reading(Method("intersection")))(call => Creates(shared(call))),
    setMethod(SetDifference)(Scala -> method("diff"), Python -> operator("-").reading(Method("difference")))(call => Creates(without(call))),
    setMethod(SetAddAll)(Java -> method("addAll"), Scala -> method("addAll"), Python -> method("update").reading(Operator("|=")))(call => Changes(joined(call))),
    setMethod(SetRetainAll)(Java -> method("retainAll"), Scala -> method("filterInPlace"), Python -> method("intersection_update").reading(Operator("&=")))(call => Changes(shared(call))),
    setMethod(SetRemoveAll)(Java -> method("removeAll"), Scala -> method("subtractAll"), Python -> method("difference_update").reading(Operator("-=")))(call => Changes(without(call))),
    // Python's operator takes sets only, its method any items ([[SetFunctionality]]).
    setMethod(SetContainsAll)(Java -> method("containsAll"), Scala -> shape(E.MethodCall(operand(1), "subsetOf", Seq(operand(0)))), Python -> operator(">=").reading(Method("issuperset")))(call =>
      Answers(RuntimeValue.truth(call.collection(0).visited.forall(call.members.contains)))))

  /** `set([a, b])` is the set of a list literal's items; `set(c)` copies a computed collection's items. */
  override val patterns: Seq[CallPattern] =
    Seq(Seq("Set", "of"), Seq("java", "util", "Set", "of")).map(CallPattern(Java, _, items => Some(E.SetOf(items)))) :+
      CallPattern(Python, Seq("set"), {
        case Seq() => Some(E.SetOf(Nil))
        case Seq(E.ListOf(items, element)) => Some(E.SetOf(items, element))
        case Seq(collection) => Some(E.CollectionOperation(NeutralCollectionOperation.ToSet, collection, Nil))
        case _ => None
      })

  private type Relation = (BeExpression, BeExpression) => Either[UnsupportedReason, BeExpression]

  private val symmetricDifference: Relation = (_, _) => Left(UnsupportedReason.SymmetricDifference)

  /** What a language writes of two sets as an operator or method that is no operation of the first one: whether the second
    * contains it ([[SetFunctionality.contained]]), and the symmetric difference, which has no shared form.
    */
  private val relations: Map[(ProgrammingLanguage, SourceForm), Relation] = Map(
    (Python, Operator("<=")) -> SetFunctionality.contained, (Python, Method("issubset")) -> SetFunctionality.contained,
    (Scala, Method("subsetOf")) -> SetFunctionality.contained,
    (Python, Operator("^")) -> symmetricDifference, (Python, Operator("^=")) -> symmetricDifference,
    (Python, Method("symmetric_difference")) -> symmetricDifference, (Python, Method("symmetric_difference_update")) -> symmetricDifference)

  /** A set's methods, then its relations; the operators and updates between two sets. Python's `a op= b` changes `a`, and
    * values of unknown type keep an operator's ordinary meaning.
    */
  override private[conversion] val resolutions: Seq[TypedResolution] = Seq(
    TypedResolution.methods(this)(SetFunctionality.bound),
    (language, use) => use match {
      case TypedUse.Method(set, name, List(other), _) if SetFunctionality.isSet(set) => relations.get((language, Method(name))).map(relation => Resolved.of(relation(set, other)))
      case TypedUse.Operator(operator, first, second) => ofTwoSets(language, Operator(operator.symbol), first, second)
      case TypedUse.Update(operator, first, second) => ofTwoSets(language, Operator(s"${operator.symbol}="), first, second)
      case _ => None
    })

  private def ofTwoSets(language: ProgrammingLanguage, written: SourceForm, first: BeExpression, second: BeExpression): Option[Resolved] =
    if !SetFunctionality.isSet(first) || !SetFunctionality.isSet(second) then None
    else intrinsics.find(intrinsic => SharedOperations.of(intrinsic).exists(_.forms(language).contains(written)))
      .map(intrinsic => Resolved.of(SetFunctionality.bound(intrinsic, first, List(second))))
      .orElse(relations.get((language, written)).map(relation => Resolved.of(relation(first, second))))
}
