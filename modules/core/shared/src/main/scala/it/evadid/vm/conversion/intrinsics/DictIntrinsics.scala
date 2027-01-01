package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, ProgrammingLanguage}
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.modules.DictFunctionality
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralExpression}
import it.evadid.vm.conversion.neutral.NeutralExpression as E

import scala.collection.immutable.ListMap

/** Dictionaries ([[it.evadid.vm.modules.DictFunctionality]]): constructing them and their methods. Python's `{k: v}`
  * literal and Java's `new HashMap<>(…)` are read by the lowerings; Python's `d.pop(k, None)` by its lowering as
  * `d.pop(k)`.
  */
private[vm] object DictIntrinsics extends IntrinsicTheme {
  /** `Map.of(k1, v1, k2, v2, …)`: an even number of arguments, alternating keys and values. */
  private def alternating(arguments: Seq[NeutralExpression]): Option[NeutralExpression] =
    Option.when(arguments.size % 2 == 0)(E.DictOf(arguments.grouped(2).map(pair => (pair.head, pair(1))).toSeq))

  /** `Map.ofEntries(Map.entry(k, v), …)`, which Java needs for more than ten entries. */
  private def ofEntries(arguments: Seq[NeutralExpression]): Option[NeutralExpression] = {
    val entries = arguments.collect { case E.Call(Seq("Map", "entry") | Seq("java", "util", "Map", "entry"), Seq(key, value)) => (key, value) }
    Option.when(entries.size == arguments.size)(E.DictOf(entries))
  }

  /** `list(d.keys())` is the list `d.keys()` reads as; `list(c)` of another value copies a computed collection's items
    * (a dictionary's keys, a text's characters).
    */
  private def listOf(arguments: Seq[NeutralExpression]): Option[NeutralExpression] = arguments match {
    case Seq(view@E.Call(path, Seq())) if path.size > 1 && views(path.last) => Some(view)
    case Seq(view@E.MethodCall(_, name, Seq())) if views(name) => Some(view)
    case Seq(collection) => Some(E.CollectionOperation(NeutralCollectionOperation.ToList, collection, Nil))
    case _ => None
  }

  private val views = Set("keys", "values")

  override val spellings: Seq[IntrinsicSpelling] =
    Seq(Seq("Map", "of"), Seq("java", "util", "Map", "of")).map(path => IntrinsicSpelling(Java, path, None, None, IntrinsicMeaning(BeIntrinsic.DictOf)(alternating))) ++
      Seq(Seq("Map", "ofEntries"), Seq("java", "util", "Map", "ofEntries")).map(path => IntrinsicSpelling(Java, path, None, None, IntrinsicMeaning(BeIntrinsic.DictOf)(ofEntries))) ++ Seq(
      IntrinsicSpelling(Python, Seq("dict"), Some(0), None, IntrinsicMeaning(BeIntrinsic.DictOf)(_ => Some(E.DictOf(Nil)))),
      IntrinsicSpelling(Python, Seq("dict"), Some(1), None,
        IntrinsicMeaning(BeIntrinsic.DictFrom)(arguments => Some(E.CollectionOperation(NeutralCollectionOperation.ToDict, arguments.head, Nil)))),
      IntrinsicSpelling(Python, Seq("list"), Some(1), None, 
        IntrinsicMeaning(Set(BeIntrinsic.ListFrom, BeIntrinsic.TextCharacters).map(SharedFunction.BuiltIn(_)), listOf)))

  override def signature(intrinsic: BeIntrinsic, receiver: BeDataType): Option[BeFunctionSignature] = receiver match {
    case BeDataType.DictType(key, value) => Some(DictFunctionality.method(intrinsic, key, value))
    case _ => None
  }

  override private[conversion] val resolutions: Seq[TypedResolution] = Seq(
    TypedResolution.methods(this, _.isInstanceOf[BeDataType.DictType])((intrinsic, dict, arguments) => Right(DictFunctionality.call(intrinsic, dict, arguments))))

  override val methods: ListMap[(ProgrammingLanguage, String, Int), BeIntrinsic] = ListMap(
    (Java, "get", 1) -> BeIntrinsic.DictGet,
    (Java, "getOrDefault", 2) -> BeIntrinsic.DictGetOrDefault, (Python, "get", 2) -> BeIntrinsic.DictGetOrDefault,
    (Java, "put", 2) -> BeIntrinsic.DictPut,
    (Java, "containsKey", 1) -> BeIntrinsic.DictContainsKey,
    // Java's `remove` and Python's `pop(k, None)` ignore a missing key; Python's `pop(k)` is read alike.
    (Java, "remove", 1) -> BeIntrinsic.DictRemove, (Python, "pop", 1) -> BeIntrinsic.DictRemove,
    (Java, "size", 0) -> BeIntrinsic.DictSize,
    // The keys and values as new lists: Java `new ArrayList<>(d.keySet())`, Python `list(d.keys())`.
    (Java, "keySet", 0) -> BeIntrinsic.DictKeys, (Python, "keys", 0) -> BeIntrinsic.DictKeys,
    (Java, "values", 0) -> BeIntrinsic.DictValues, (Python, "values", 0) -> BeIntrinsic.DictValues)
}
