package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, ProgrammingLanguage}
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

  /** How a language counts a list's items when that is no method: Java's array attribute `xs.length`, Python's `len(xs)`. */
  def lengthAttribute(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Java)("length")

  def lengthFunction(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Python)("len")
}
