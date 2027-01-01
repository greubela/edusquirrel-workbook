package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.conversion.layer.{Messages, PatternInfo}
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.NeutralExpression as E

import scala.collection.immutable.ListMap

/** Lists ([[it.evadid.vm.modules.ListFunctionality]]): constructing them and their methods. */
private[vm] object ListIntrinsics extends IntrinsicTheme {
  override val spellings: Seq[IntrinsicSpelling] =
    Seq(Seq("List", "of"), Seq("Arrays", "asList"), Seq("java", "util", "List", "of"))
      .map(path => IntrinsicSpelling(Java, path, None, None, IntrinsicMeaning(BeIntrinsic.ListOf)(items => Some(E.ListOf(items))))) :+
      IntrinsicSpelling(Java, Seq("Collections", "nCopies"), Some(2), None, IntrinsicMeaning(BeIntrinsic.ListFilled) {
        case Seq(length, value) => Some(E.ListFilled(length, value))
        case _ => None
      }) :+
      IntrinsicSpelling(Java, Seq("WorkbookHelper", "table"), Some(3), Some("WorkbookHelper"), IntrinsicMeaning(BeIntrinsic.ListTable) {
        case Seq(rows, columns, value) => Some(E.ListTable(rows, columns, value))
        case _ => None
      })

  override val unsupported: Seq[UnsupportedCall] =
    Seq("sum", "sorted", "enumerate").map(name => UnsupportedCall(Python, Seq(name))) ++
      Seq(Seq("Collections", "sort"), Seq("java", "util", "Collections", "sort")).map(UnsupportedCall(Java, _))

  override val methods: ListMap[(ProgrammingLanguage, String, Int), BeIntrinsic] = ListMap(
    (Java, "get", 1) -> BeIntrinsic.ListGet, (Java, "set", 2) -> BeIntrinsic.ListSet, (Java, "add", 1) -> BeIntrinsic.ListAppend,
    (Java, "size", 0) -> BeIntrinsic.ListLength, (Python, "append", 1) -> BeIntrinsic.ListAppend, (Java, "contains", 1) -> BeIntrinsic.ListContains,
    (Java, "indexOf", 1) -> BeIntrinsic.ListIndexOf, (Python, "index_of", 1) -> BeIntrinsic.ListIndexOf,
    (Java, "remove", 1) -> BeIntrinsic.ListRemoveAt, (Python, "pop", 1) -> BeIntrinsic.ListRemoveAt,
    (Java, "add", 2) -> BeIntrinsic.ListInsert, (Python, "insert", 2) -> BeIntrinsic.ListInsert,
    (Java, "subList", 2) -> BeIntrinsic.ListSlice)

  override def signature(intrinsic: BeIntrinsic, receiver: BeDataType): Option[BeFunctionSignature] = receiver match {
    case BeDataType.ListType(element) => Some(ListFunctionality.method(intrinsic, element))
    case _ => None
  }

  /** List operations a language writes as functions of the list, by name and number of arguments after the list:
    * Python's `index_of(xs, v)`, as its writer writes them. Its method form `xs.index_of(v)` is in [[methods]]: two
    * syntaxes of one operation.
    */
  private val functions: Map[(ProgrammingLanguage, String, Int), BeIntrinsic] = Map((Python, "index_of", 1) -> BeIntrinsic.ListIndexOf)

  /** Python's removals without a position from a list whose receiver can be read twice ([[ListFunctionality.Removal]],
    * which defines them and reads them back for the writer): `xs.remove(v)` is [[ListFunctionality.removingFirst]],
    * `xs.pop()` is `xs.pop(len(xs) - 1)`, as `xs.pop(-1)` is. Then a list's methods; its
    * functions (`index_of`), the length function of texts and collections ([[lengthFunction]]) and their [[EmptyCheck]].
    */
  override private[conversion] val resolutions: Seq[TypedResolution] = Seq(
    (language, use) => use match {
      case TypedUse.Method(list, name, arguments, Some(written)) if ListFunctionality.isList(list) => (arguments match {
        case List(value) => Some(ListFunctionality.Removal.First(value))
        case Nil => Some(ListFunctionality.Removal.Last)
        case _ => None
      }).filter(removal => removalMethod(language, removal).contains(name)).map {
        case ListFunctionality.Removal.First(value) => Resolved.Bound(ListFunctionality.removingFirst(list, value))
        case ListFunctionality.Removal.Last => Resolved.Rewritten(E.MethodCall(written, name, Seq(beforeEnd(written, 1))))
      }
      case _ => None
    },
    (language, use) => use match {
      case TypedUse.Method(list, name, List(position), Some(written)) if ListFunctionality.isList(list) &&
        removalMethod(language, ListFunctionality.Removal.Last).contains(name) =>
        BeUseValue.wholeNumber(position).filter(_ < 0).map(negative =>
          Resolved.Rewritten(E.MethodCall(written, name, Seq(beforeEnd(written, -negative))), Some(writtenWithLength(negative))))
      case _ => None
    },
    TypedResolution.methods(this, ListFunctionality.isListType)((intrinsic, list, arguments) => Right(ListFunctionality.call(intrinsic, list, arguments))),
    (language, use) => use match {
      case TypedUse.Function(name, arguments) => function(language, name, arguments).orElse(length(language, name, arguments))
      case _ => None
    },
    EmptyCheck.resolution)

  /** The position `distance` before the end of `receiver`, a list or text that can be read twice: `len(receiver) - distance`. */
  private[conversion] def beforeEnd(receiver: E, distance: Int): E =
    E.Binary(NeutralOperator.Minus, E.Call(Seq("len"), Seq(receiver)), E.Literal(distance.toString))

  /** Relevant: written back, Python's `xs[-5]` reads `xs[len(xs) - 5]` ([[beforeEnd]]). With fewer items the length takes
    * the position before the start, where Python counts it from the end again: `xs[-5:]` of three items is all of them,
    * `xs[len(xs) - 5:]` the last two.
    */
  private[conversion] val positionWrittenWithLength: PatternInfo = PatternInfo("python-position-written-with-length", relevant = true)

  /** [[positionWrittenWithLength]] with the negative `position` and what it is written as. */
  private[conversion] def writtenWithLength(position: Int): PatternInfo = positionWrittenWithLength.copy(description =
    Messages("PythonPositionWrittenWithLength", Messages.code(position.toString), Messages.code(s"len(…) - ${-position}")))

  /** The function `language` writes the list operation `intrinsic` as, taking the list first ([[functions]]). */
  def functionName(language: ProgrammingLanguage, intrinsic: BeIntrinsic): Option[String] =
    functions.collectFirst { case ((written, name, _), found) if written == language && found == intrinsic => name }

  /** A list operation `language` writes as the function `name` of a list ([[functions]]). */
  private def function(language: ProgrammingLanguage, name: String, arguments: List[BeExpression]): Option[Resolved] = arguments match {
    case list :: rest => functions.get((language, name, rest.size)).map(intrinsic =>
      if ListFunctionality.isList(list) then Resolved.Bound(ListFunctionality.call(intrinsic, list, rest)) else Resolved.Unsupported(UnsupportedReason.IndexLists))
    case Nil => None
  }

  /** A text's letters or a collection's items counted by `language`'s length function ([[lengthFunction]]). */
  private def length(language: ProgrammingLanguage, name: String, arguments: List[BeExpression]): Option[Resolved] = arguments match {
    case List(value) if lengthFunction(language).contains(name) => counted(value).map(Resolved.Bound(_))
    case _ => None
  }

  /** The number of letters of the text or items of the collection `value`. */
  private[intrinsics] def counted(value: BeExpression): Option[BeExpression] = value.staticInformationExpression.staticType match {
    case BeDataType.String => Some(TextIntrinsics.call(BeIntrinsic.TextLength, value, Nil))
    case _: BeDataType.ListType => Some(ListFunctionality.call(BeIntrinsic.ListLength, value, Nil))
    case _: BeDataType.SetType => Some(SetFunctionality.call(BeIntrinsic.SetSize, value, Nil))
    case _: BeDataType.DictType => Some(DictFunctionality.call(BeIntrinsic.DictSize, value, Nil))
    case _ => None
  }

  /** The method `language` writes a removal without a position with ([[ListFunctionality.Removal]]), read and written:
    * Python's `xs.remove(v)` and `xs.pop()`; none where a language writes the computed position.
    */
  def removalMethod(language: ProgrammingLanguage, removal: ListFunctionality.Removal): Option[String] = (language, removal) match {
    case (Python, ListFunctionality.Removal.First(_)) => Some("remove")
    case (Python, ListFunctionality.Removal.Last) => Some("pop")
    case _ => None
  }

  /** How a language counts a list's items when that is no method: Java's array attribute `xs.length`. */
  def lengthAttribute(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Java)("length")

  /** How a language counts a text's letters or a collection's items as a function: Python's `len(xs)`. */
  def lengthFunction(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Python)("len")
}
