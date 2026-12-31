package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeIntrinsic}
import it.evadid.vm.modules.ListFunctionality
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

  /** The list operation `language` writes as the function `name` of a list and `arity` further arguments, if any. */
  def function(language: ProgrammingLanguage, name: String, arity: Int): Option[BeIntrinsic] = functions.get((language, name, arity))

  /** The removal without a position ([[ListFunctionality.Removal]]) `language` writes as the method `name` of a list
    * with `arguments`: Python's `xs.remove(v)` and `xs.pop()`.
    */
  def removal(language: ProgrammingLanguage, name: String, arguments: List[BeExpression]): Option[ListFunctionality.Removal] =
    (language, name, arguments) match {
      case (Python, "remove", List(value)) => Some(ListFunctionality.Removal.First(value))
      case (Python, "pop", Nil) => Some(ListFunctionality.Removal.Last)
      case _ => None
    }

  /** How a language counts a list's items when that is no method: Java's array attribute `xs.length`. */
  def lengthAttribute(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Java)("length")

  /** How a language counts a text's letters or a collection's items as a function: Python's `len(xs)`. */
  def lengthFunction(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Python)("len")
}
