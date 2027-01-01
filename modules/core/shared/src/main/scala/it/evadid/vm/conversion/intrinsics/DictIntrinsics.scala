package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.defining.BeIntrinsic.*
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralExpression}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.execution.behaviour.{Behaviour, CollectionOperands, CollectionResult, ProgramError, RuntimeValue}
import it.evadid.vm.execution.behaviour.CollectionResult.{Answers, Changes, Creates}
import it.evadid.vm.execution.behaviour.StoredCollection.{DictEntries, ListItems}
import it.evadid.vm.modules.DictFunctionality
import it.evadid.vm.types.BeDataType.DictType
import it.evadid.vm.naming.ErrorKind

/** Dictionaries ([[it.evadid.vm.modules.DictFunctionality]]): constructing them and their methods. Python's `{k: v}`
  * literal and Java's `new HashMap<>(…)` are read by the lowerings; Python's `d.pop(k, None)` by its lowering as
  * `d.pop(k)`.
  */
private[vm] object DictIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.*
  import SourceForm.{Method, operand}

  private def dictMethod(intrinsic: BeIntrinsic)(notations: (ProgrammingLanguage, Notation)*)(behaviour: CollectionOperands => CollectionResult): SharedOperation =
    SharedOperation.onCollection(intrinsic) { case DictType(key, value) => DictFunctionality.method(intrinsic, key, value) }(notations *)(
      Behaviour.OnCollections(behaviour))

  /** The keys or values as a new list: Java's `new ArrayList<>(d.keySet())`, Python's `list(d.keys())`. */
  private def listed(name: String): Notation = shape(E.CollectionOperation(NeutralCollectionOperation.ToList, E.MethodCall(operand(0), name, Nil), Nil)).reading(Method(name))

  override val operations: Seq[SharedOperation] = Seq(
    SharedOperation.construction(DictOf)(Java -> syntax, Python -> syntax)(
      Behaviour.OnCollections(call => Creates(DictEntries(call.arguments.values.grouped(2).foldLeft(Vector.empty[(RuntimeValue, RuntimeValue)])((done, pair) =>
        CollectionOperands.put(done, CollectionOperands.key(pair.head), pair(1))))))),
    SharedOperation.construction(DictFrom)(Java -> syntax, Python -> call("dict"))(Behaviour.OnCollections(call => call.collection(0) match {
      case entries: DictEntries => Creates(entries)
      case _ => ProgramError.raise(ErrorKind.General, "Only a dictionary has entries.")
    })),
    dictMethod(DictGet)(Java -> method("get"), Python -> index)(call => Answers(call.value(call.key(0)).getOrElse(
      ProgramError.raise(ErrorKind.MissingKey, s"The dictionary has no key ${call.quoted(0)}.")))),
    dictMethod(DictGetOrDefault)(Java -> method("getOrDefault"), Python -> method("get"))(call =>
      Answers(call.value(call.key(0)).getOrElse(call.argument(1)))),
    dictMethod(DictPut)(Java -> method("put"), Python -> index)(call =>
      Changes(DictEntries(CollectionOperands.put(call.entries, call.key(0), call.argument(1))))),
    dictMethod(DictContainsKey)(Java -> method("containsKey"),
      Python -> shape(E.CollectionOperation(NeutralCollectionOperation.Contains, operand(0), Seq(operand(1)))))(
      call => Answers(RuntimeValue.truth(call.value(call.key(0)).nonEmpty))),
    // Java's `remove` and Python's `pop(k, None)` ignore a missing key; Python's `pop(k)` is read alike.
    dictMethod(DictRemove)(Java -> method("remove"),
      Python -> shape(E.MethodCall(operand(0), "pop", Seq(operand(1), E.NoneValue))).reading(Method("pop")))(call =>
      Changes(DictEntries(call.entries.filterNot(_._1 == call.key(0))))),
    dictMethod(DictSize)(Java -> method("size"), Python -> call("len"))(call => Answers(RuntimeValue.Num(call.entries.size.toDouble))),
    dictMethod(DictKeys)(Java -> listed("keySet"), Python -> listed("keys"))(call => Creates(ListItems(call.entries.map(_._1)))),
    dictMethod(DictValues)(Java -> listed("values"), Python -> listed("values"))(call => Creates(ListItems(call.entries.map(_._2)))))

  /** `Map.of(k1, v1, k2, v2, …)`: an even number of arguments, alternating keys and values. */
  private def alternating(arguments: Seq[NeutralExpression]): Option[NeutralExpression] =
    Option.when(arguments.size % 2 == 0)(E.DictOf(arguments.grouped(2).map(pair => (pair.head, pair(1))).toSeq))

  /** `Map.ofEntries(Map.entry(k, v), …)`, which Java needs for more than ten entries. */
  private def ofEntries(arguments: Seq[NeutralExpression]): Option[NeutralExpression] = {
    val entries = arguments.collect { case E.Call(Seq("Map", "entry") | Seq("java", "util", "Map", "entry"), Seq(key, value)) => (key, value) }
    Option.when(entries.size == arguments.size)(E.DictOf(entries))
  }

  private val views = Set("keys", "values")

  /** `list(d.keys())` is the list `d.keys()` reads as; `list(c)` of another value copies a computed collection's items
    * (a dictionary's keys, a text's characters).
    */
  override val patterns: Seq[CallPattern] =
    Seq(Seq("Map"), Seq("java", "util", "Map")).flatMap(map => Seq(
      CallPattern(Java, map :+ "of", builtIns(DictOf), alternating), CallPattern(Java, map :+ "ofEntries", builtIns(DictOf), ofEntries))) ++ Seq(
      CallPattern(Python, Seq("dict"), builtIns(DictOf, DictFrom), {
        case Seq() => Some(E.DictOf(Nil))
        case Seq(dict) => Some(E.CollectionOperation(NeutralCollectionOperation.ToDict, dict, Nil))
        case _ => None
      }),
      CallPattern(Python, Seq("list"), builtIns(ListFrom, TextCharacters), {
        case Seq(view@E.Call(path, Seq())) if path.size > 1 && views(path.last) => Some(view)
        case Seq(view@E.MethodCall(_, name, Seq())) if views(name) => Some(view)
        case Seq(collection) => Some(E.CollectionOperation(NeutralCollectionOperation.ToList, collection, Nil))
        case _ => None
      }))

  override private[conversion] val resolutions: Seq[TypedResolution] = Seq(
    TypedResolution.methods(this)((intrinsic, dict, arguments) => Right(DictFunctionality.call(intrinsic, dict, arguments))))
}
