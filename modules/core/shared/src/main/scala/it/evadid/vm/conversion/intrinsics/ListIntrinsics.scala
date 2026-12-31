package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeIntrinsic}
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.NeutralExpression as E

/** Lists ([[it.evadid.vm.modules.ListFunctionality]]): constructing them and their methods. */
private[vm] object ListIntrinsics extends IntrinsicTheme {
  override val spellings: Seq[IntrinsicSpelling] =
    Seq(Seq("List", "of"), Seq("Arrays", "asList"), Seq("java", "util", "List", "of"))
      .map(path => IntrinsicSpelling(Java, path, None, None, items => Some(E.ListOf(items)))) :+
      IntrinsicSpelling(Java, Seq("Collections", "nCopies"), Some(2), None, {
        case Seq(length, value) => Some(E.ListFilled(length, value))
        case _ => None
      })

  override val unsupported: Seq[UnsupportedCall] =
    Seq("sum", "sorted", "enumerate").map(name => UnsupportedCall(Python, Seq(name))) ++
      Seq(Seq("Collections", "sort"), Seq("java", "util", "Collections", "sort")).map(UnsupportedCall(Java, _))

  override val methods: Map[(ProgrammingLanguage, String, Int), BeIntrinsic] = Map(
    (Java, "get", 1) -> BeIntrinsic.ListGet, (Java, "set", 2) -> BeIntrinsic.ListSet, (Java, "add", 1) -> BeIntrinsic.ListAppend,
    (Java, "size", 0) -> BeIntrinsic.ListLength, (Python, "append", 1) -> BeIntrinsic.ListAppend, (Java, "contains", 1) -> BeIntrinsic.ListContains,
    (Java, "indexOf", 1) -> BeIntrinsic.ListIndexOf, (Python, "index_of", 1) -> BeIntrinsic.ListIndexOf,
    (Java, "remove", 1) -> BeIntrinsic.ListRemoveAt, (Python, "pop", 1) -> BeIntrinsic.ListRemoveAt,
    (Java, "add", 2) -> BeIntrinsic.ListInsert, (Python, "insert", 2) -> BeIntrinsic.ListInsert,
    (Java, "subList", 2) -> BeIntrinsic.ListSlice)

  override def signature(intrinsic: BeIntrinsic, receiver: BeDataType): Option[BeDefineFunction] = receiver match {
    case BeDataType.ListType(element) => Some(ListFunctionality.method(intrinsic, element))
    case _ => None
  }

  /** List operations a language writes as functions of the list, by name and number of arguments after the list:
    * Python's `index_of(xs, v)`, as its writer writes them. Its method form `xs.index_of(v)` is in [[methods]]: two
    * syntaxes of one operation.
    */
  private val functions: Map[(ProgrammingLanguage, String, Int), BeIntrinsic] = Map((Python, "index_of", 1) -> BeIntrinsic.ListIndexOf)

  private def isList(value: BeExpression): Boolean = value.staticInformationExpression.staticType.isInstanceOf[BeDataType.ListType]

  /** Python's removals without a position from a list whose receiver can be read twice ([[ListFunctionality.Removal]]):
    * `xs.remove(v)` removes at `index_of(xs, v)`, `xs.pop()` is `xs.pop(len(xs) - 1)`. Then a list's methods; its
    * functions (`index_of`) and the length function of texts and collections ([[lengthFunction]]).
    */
  override private[conversion] val resolutions: Seq[TypedResolution] = Seq(
    (language, use) => use match {
      case TypedUse.Method(list, "remove", List(value), Some(_)) if language == Python && isList(list) =>
        Some(Resolved.Bound(ListFunctionality.call(BeIntrinsic.ListRemoveAt, list,
          List(ListFunctionality.call(BeIntrinsic.ListIndexOf, list, List(value))))))
      case TypedUse.Method(list, "pop", Nil, Some(written)) if language == Python && isList(list) =>
        Some(Resolved.Rewritten(E.MethodCall(written, "pop",
          Seq(E.Binary(NeutralOperator.Minus, E.Call(Seq("len"), Seq(written)), E.Literal("1"))))))
      case _ => None
    },
    TypedResolution.methods(this, _.isInstanceOf[BeDataType.ListType])((intrinsic, list, arguments) => Right(ListFunctionality.call(intrinsic, list, arguments))),
    (language, use) => use match {
      case TypedUse.Function(name, arguments) => function(language, name, arguments).orElse(length(language, name, arguments))
      case _ => None
    })

  /** A list operation `language` writes as the function `name` of a list ([[functions]]). */
  private def function(language: ProgrammingLanguage, name: String, arguments: List[BeExpression]): Option[Resolved] = arguments match {
    case list :: rest => functions.get((language, name, rest.size)).map(intrinsic =>
      if isList(list) then Resolved.Bound(ListFunctionality.call(intrinsic, list, rest)) else Resolved.Unsupported(UnsupportedReason.IndexLists))
    case Nil => None
  }

  /** A text's letters or a collection's items counted by `language`'s length function ([[lengthFunction]]). */
  private def length(language: ProgrammingLanguage, name: String, arguments: List[BeExpression]): Option[Resolved] = arguments match {
    case List(counted) if lengthFunction(language).contains(name) => (counted.staticInformationExpression.staticType match {
      case BeDataType.String => Some(TextIntrinsics.call(BeIntrinsic.TextLength, counted, Nil))
      case _: BeDataType.ListType => Some(ListFunctionality.call(BeIntrinsic.ListLength, counted, Nil))
      case _: BeDataType.SetType => Some(SetFunctionality.call(BeIntrinsic.SetSize, counted, Nil))
      case _: BeDataType.DictType => Some(DictFunctionality.call(BeIntrinsic.DictSize, counted, Nil))
      case _ => None
    }).map(Resolved.Bound(_))
    case _ => None
  }

  /** How a language counts a list's items when that is no method: Java's array attribute `xs.length`. */
  def lengthAttribute(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Java)("length")

  /** How a language counts a text's letters or a collection's items as a function: Python's `len(xs)`. */
  def lengthFunction(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Python)("len")
}
