package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, ProgrammingLanguage, Python, Scala, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeIntrinsic, SharedFunction}
import it.evadid.vm.code.defining.BeIntrinsic.*
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.conversion.layer.{Messages, PatternInfo}
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralOperator}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.execution.behaviour.{Behaviour, CollectionOperands, CollectionResult, Operands, ProgramError, RuntimeValue}
import it.evadid.vm.execution.behaviour.CollectionResult.{Answers, Changes, Creates, CreatesRows, TooLarge}
import it.evadid.vm.execution.behaviour.StoredCollection.ListItems
import it.evadid.vm.modules.ListFunctionality
import it.evadid.vm.types.BeDataType
import it.evadid.vm.naming.ErrorKind

/** Lists ([[it.evadid.vm.modules.ListFunctionality]]): constructing them and their methods. Indices count from 0; Snap's count
  * from 1, which its lowering and writer shift, so Snap's blocks are its own syntax.
  */
private[vm] object ListIntrinsics extends IntrinsicTheme {

  import BeDataType.ListType
  import IntrinsicTheme.*
  import SourceForm.{Call, Field, Method, operand}

  /** The method `intrinsic` of a list, typed by the list's items. */
  private def listMethod(intrinsic: BeIntrinsic)(notations: (ProgrammingLanguage, Notation)*)(behaviour: CollectionOperands => CollectionResult): SharedOperation =
    SharedOperation.onCollection(intrinsic) { case ListType(item) => ListFunctionality.method(intrinsic, item) }(notations *)(
      Behaviour.OnCollections(behaviour))

  /** A new list Java makes of another collection, which reading sees as its copy. */
  private def copied(source: E) = E.CollectionOperation(NeutralCollectionOperation.ToList, source, Nil)

  override val operations: Seq[SharedOperation] = Seq(
    SharedOperation.construction(ListOf)(Java -> syntax, Scala -> syntax, Python -> syntax, ArduinoC -> syntax, SnapLanguage -> syntax)(
      Behaviour.OnCollections(call => Creates(ListItems(call.arguments.values.toVector)))),
    SharedOperation.construction(ListFilled)(Java -> syntax, Scala -> syntax, Python -> syntax, ArduinoC -> syntax, SnapLanguage -> syntax)(
      Behaviour.OnCollections { call =>
        val length = call.argument(0).number
        if length != math.rint(length) || length < 0 then ProgramError.raise(ErrorKind.General, s"A list cannot have ${call.argument(0).text} items.")
        if length > call.room() then TooLarge else Creates(ListItems(Vector.fill(length.toInt)(call.argument(1))))
      }),
    SharedOperation.construction(ListTable)(Java -> call("WorkbookHelper", "table"), Scala -> syntax, Python -> syntax, SnapLanguage -> syntax)(
      Behaviour.OnCollections { call =>
        val sizes = Seq(call.argument(0), call.argument(1)).map(_.number)
        if sizes.exists(size => size != math.rint(size) || size < 0) then
          ProgramError.raise(ErrorKind.General, s"A table cannot have ${call.argument(0).text} rows and ${call.argument(1).text} columns.")
        val Seq(rows, columns) = sizes: @unchecked
        if rows * (columns + 1) > call.room() then TooLarge
        else CreatesRows(Vector.fill(rows.toInt)(ListItems(Vector.fill(columns.toInt)(call.argument(2)))))
      }),
    SharedOperation.construction(ListFrom)(Java -> syntax, Scala -> syntax, Python -> call("list"))(
      Behaviour.OnCollections(call => Creates(ListItems(call.collection(0).visited)))),
    listMethod(ListGet)(
      Java -> method("get").reading(SourceForm.Index), Scala -> index, Python -> index, ArduinoC -> index, SnapLanguage -> syntax)(
      call => Answers(call.items(call.position(0)))),
    listMethod(ListSet)(
      Java -> method("set").reading(SourceForm.Index), Scala -> index.reading(Method("update")), Python -> index, ArduinoC -> index, SnapLanguage -> syntax)(
      call => Changes(ListItems(call.items.updated(call.position(0), call.argument(1))))),
    listMethod(ListAppend)(
      Java -> method("add"), Scala -> method("append").reading(Method("addOne")), Python -> method("append"), SnapLanguage -> syntax)(call => Changes(ListItems(call.items :+ call.argument(0)))),
    listMethod(ListLength)(
      Java -> method("size").reading(Field(Seq("length"))), Scala -> field("size").reading(Method("size"), Method("length")), Python -> call("len"), SnapLanguage -> syntax)(
      call => Answers(RuntimeValue.Num(call.items.size.toDouble))),
    listMethod(ListContains)(
      Java -> method("contains"), Scala -> method("contains"), Python -> shape(E.CollectionOperation(NeutralCollectionOperation.Contains, operand(0), Seq(operand(1)))),
      SnapLanguage -> syntax)(call => Answers(RuntimeValue.truth(call.items.contains(call.argument(0))))),
    listMethod(ListIndexOf)(
      Java -> method("indexOf"), Scala -> method("indexOf"), Python -> call("index_of").reading(Method("index_of")), SnapLanguage -> syntax)(
      call => Answers(RuntimeValue.Num(call.items.indexOf(call.argument(0)).toDouble))),
    listMethod(ListRemoveAt)(
      Java -> method("remove"), Scala -> method("remove"), Python -> method("pop"), SnapLanguage -> syntax) { call =>
      val position = call.position(0)
      Changes(ListItems(call.items.patch(position, Nil, 1)), answers = call.items(position))
    },
    listMethod(ListInsert)(
      Java -> method("add"), Scala -> method("insert"), Python -> method("insert"), SnapLanguage -> syntax) { call =>
      val size = call.items.size
      // Before the start is the start, as in Python.
      val at = math.max(0, Operands.fromEnd(call.argument(0).number, size))
      ProgramError.unless(at == math.rint(at) && at <= size)(ErrorKind.IndexOutOfRange, "The insertion position is outside the list.")
      Changes(ListItems(call.items.patch(at.toInt, Vector(call.argument(1)), 0)))
    },
    listMethod(ListSlice)(
      Java -> shape(copied(E.MethodCall(operand(0), "subList", Seq(operand(1), operand(2))))).reading(Method("subList")), Scala -> method("slice"),
      Python -> syntax, SnapLanguage -> syntax) { call =>
      val outside = "The part's bounds are outside the list."
      val start = call.arguments.whole(0, outside)(_ >= 0)
      Creates(ListItems(call.items.slice(start, call.arguments.whole(1, outside)(end => end >= start && end <= call.items.size))))
    })

  /** `List.of`, `Arrays.asList` and `Collections.nCopies` are read as Java's `new ArrayList<>(…)` of them is. */
  override val patterns: Seq[CallPattern] =
    Seq(Seq("List", "of"), Seq("Arrays", "asList"), Seq("java", "util", "List", "of"))
      .map(CallPattern(Java, _, items => Some(E.ListOf(items)))) :+
      CallPattern(Java, Seq("Collections", "nCopies"), {
        case Seq(length, value) => Some(E.ListFilled(length, value))
        case _ => None
      }) :+
      CallPattern(Java, Seq("WorkbookHelper", "table"), {
        case Seq(rows, columns, value) => Some(E.ListTable(rows, columns, value))
        case _ => None
      })

  override val unsupported: Seq[UnsupportedCall] =
    Seq("sum", "sorted", "enumerate").map(name => UnsupportedCall(Python, Seq(name))) ++
      Seq(Seq("Collections", "sort"), Seq("java", "util", "Collections", "sort")).map(UnsupportedCall(Java, _))

  /** Python's removals without a position from a list whose receiver can be read twice ([[ListFunctionality.Removal]],
    * which defines them and reads them back for the writer): `xs.remove(v)` is [[ListFunctionality.removingFirst]],
    * `xs.pop()` is `xs.pop(len(xs) - 1)`, as `xs.pop(-1)` is. Then a list's methods; the functions of a list, text or collection (`index_of`,
    * `len`) and their [[EmptyCheck]].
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
    TypedResolution.methods(this)((intrinsic, list, arguments) => Right(ListFunctionality.call(intrinsic, list, arguments))),
    (language, use) => use match {
      case TypedUse.Function(name, list :: arguments) => ofCollection(language, name, list, arguments)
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

  /** The operation `language` writes as the function `name` of `value`, by the type of `value`. `index_of` takes lists only;
    * a function several types have keeps its name for a value of any other type.
    */
  private def ofCollection(language: ProgrammingLanguage, name: String, value: BeExpression, arguments: List[BeExpression]): Option[Resolved] = {
    val candidates = SharedOperations.typedFunctions(language, name)
    candidates.find(_.methodOf(value.staticInformationExpression.staticType).exists(_.inputs.size == arguments.size)).map(operation =>
      Resolved.Bound(SharedOperations.onReceiver(operation, value, arguments))).orElse(
      Option.when(candidates.exists(_.function == SharedFunction.BuiltIn(ListIndexOf)) && arguments.size == 1)(Resolved.Unsupported(UnsupportedReason.IndexLists)))
  }

  /** The number of letters of the text or items of the collection `value`, which Python's `len` counts. */
  private[intrinsics] def counted(value: BeExpression): Option[BeExpression] = {
    val counts = Seq(TextLength, ListLength, SetSize, DictSize).flatMap(SharedOperations.of)
    counts.find(_.methodOf(value.staticInformationExpression.staticType).nonEmpty).map(SharedOperations.onReceiver(_, value, Nil))
  }

  /** The method `language` writes a removal without a position with ([[ListFunctionality.Removal]]), read and written:
    * Python's `xs.remove(v)` and `xs.pop()`; none where a language writes the computed position.
    */
  def removalMethod(language: ProgrammingLanguage, removal: ListFunctionality.Removal): Option[String] = (language, removal) match {
    case (Python, ListFunctionality.Removal.First(_)) => Some("remove")
    case (Python, ListFunctionality.Removal.Last) => Some("pop")
    case _ => None
  }
}
