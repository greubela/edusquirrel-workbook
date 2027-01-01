package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.types.StringLiteral
import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, ProgrammingLanguage, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

import scala.collection.immutable.ListMap

/** Text operations share zero-based positions and literal (not regular-expression) separators. A character's code is
  * its Unicode code point; a letter is a character of Unicode's letter categories, as in Python and Java.
  */
private[vm] object TextIntrinsics extends IntrinsicTheme {

  import BeDataType.{String as Text, Int as Index, Boolean as Truth, ListType}
  import BeIntrinsic.*

  override val definitions = Seq(
    IntrinsicTheme.function("text_length", Seq("text" -> Text), Index, TextLength),
    IntrinsicTheme.function("text_letter", Seq("text" -> Text, "index" -> Index), Text, TextLetter),
    IntrinsicTheme.function("text_upper", Seq("text" -> Text), Text, TextUpper),
    IntrinsicTheme.function("text_lower", Seq("text" -> Text), Text, TextLower),
    IntrinsicTheme.function("text_trim", Seq("text" -> Text), Text, TextTrim),
    IntrinsicTheme.function("text_contains", Seq("text" -> Text, "part" -> Text), Truth, TextContains),
    IntrinsicTheme.function("text_split", Seq("text" -> Text, "separator" -> Text), ListType(Text), TextSplit),
    IntrinsicTheme.function("text_characters", Seq("text" -> Text), ListType(Text), TextCharacters),
    IntrinsicTheme.function("text_slice", Seq("text" -> Text, "start" -> Index, "end" -> Index), Text, TextSlice),
    IntrinsicTheme.function("text_code", Seq("text" -> Text), Index, TextCode),
    IntrinsicTheme.function("text_from_code", Seq("code" -> Index), Text, TextFromCode),
    IntrinsicTheme.function("text_is_letters", Seq("text" -> Text), Truth, TextIsLetters))
  private val byIntrinsic = definitions.map((_, definition) => definition.intrinsic.get -> definition).toMap
  val intrinsics: Set[BeIntrinsic] = byIntrinsic.keySet

  def call(intrinsic: BeIntrinsic, receiver: BeExpression, arguments: Seq[BeExpression]): BeFunctionCall = {
    val definition = byIntrinsic(intrinsic)
    BeFunctionCall(definition, receiver +: arguments)
  }

  /** `text`'s characters as a list, which a loop over a text iterates and a new list of a text holds. */
  def characters(text: BeExpression): BeFunctionCall = call(TextCharacters, text, Nil)

  /** `text` from `start` to its end: Java's `s.substring(a)`, Python's `s[a:]`. */
  def toEnd(text: BeExpression, start: BeExpression): BeFunctionCall = call(TextSlice, text, Seq(start, call(TextLength, text, Nil)))

  /** Whether `call` is a part [[toEnd]] makes: the writers leave its end out, and the text is computed only
    * once. Snap's block needs the end, so Snap has no form for a part of a text that cannot be computed twice.
    */
  def isToEnd(call: BeFunctionCall): Boolean = call.signature.intrinsic.contains(TextSlice) && call == toEnd(call.arguments.head, call.arguments(1))

  /** What a method call of the text operation `call` passes: an end [[toEnd]] adds is left out. */
  def writtenArguments(call: BeFunctionCall): List[BeExpression] = if isToEnd(call) then List(call.arguments(1)) else call.arguments.tail

  /** A text operation without its first input, the text it is called on. */
  override def signature(intrinsic: BeIntrinsic, receiver: BeDataType): Option[BeFunctionSignature] =
    Option.when(receiver == Text)(byIntrinsic.get(intrinsic)).flatten.map(definition => definition.copy(inputs = definition.inputs.drop(1)))

  override val methods: ListMap[(ProgrammingLanguage, String, Int), BeIntrinsic] = ListMap(
    (Java, "length", 0) -> TextLength, (Java, "toUpperCase", 0) -> TextUpper,
    (Java, "toLowerCase", 0) -> TextLower, (Java, "trim", 0) -> TextTrim, (Java, "strip", 0) -> TextTrim, (Java, "contains", 1) -> TextContains,
    (Java, "substring", 2) -> TextSlice,
    (Python, "upper", 0) -> TextUpper, (Python, "lower", 0) -> TextLower,
    (Python, "strip", 0) -> TextTrim, (Python, "split", 1) -> TextSplit, (Python, "isalpha", 0) -> TextIsLetters,
    (ArduinoC, "length", 0) -> TextLength, (ArduinoC, "substring", 2) -> TextSlice)

  /** The count of a repetition `language` writes as the method `name` of a text with `arguments`, which the shared
    * tree writes as the text operator `*`: Java's `s.repeat(n)`. Java's writer guards Python's empty text for a negative
    * count as `s.repeat(Math.max(0, n))`, which is read back as `s * n`.
    */
  private def repetitionCount(language: ProgrammingLanguage, name: String, arguments: List[BeExpression]): Option[BeExpression] =
    arguments match {
      case List(count) if repetitionMethod(language).contains(name) => Some(count match {
        case maximum: BeFunctionCall if maximum.signature.intrinsic.contains(Maximum) => maximum.arguments match {
          case List(BeUseValue(BeDataValueLiteral("0"), _), guarded) => guarded
          case _ => count
        }
        case other => other
      })
      case _ => None
    }

  /** The method of text `language` writes the text operator `*` as, read and written: Java's `repeat`. */
  def repetitionMethod(language: ProgrammingLanguage): Option[String] = Option.when(language == Java)("repeat")

  /** The text operator `*`: a text repeated a number of times. */
  private val repetition: Option[BeFunctionSignature] = CoreLibrary.operatorDefinitionsWithSymbols.collectFirst {
    case ("*", function) if function.inputs.headOption.exists(_.variableType == Text) => function
  }

  /** `text` repeated `count` times ([[repetition]]). */
  private def repeated(text: BeExpression, count: BeExpression): Option[BeExpression] =
    repetition.map(definition => BeFunctionCall(definition, List(text, count)))

  /** A text's repetition ([[repetitionCount]]) and its part without an end ([[toEnd]]), then its methods. */
  override private[conversion] val resolutions: Seq[TypedResolution] = Seq(
    (language, use) => use match {
      case TypedUse.Method(text, name, arguments, _) if text.staticInformationExpression.staticType == Text =>
        repetitionCount(language, name, arguments).flatMap(count => repeated(text, count)).orElse(arguments match {
          case List(start) if method(language, name, 2).contains(TextSlice) => Some(toEnd(text, start))
          case _ => None
        }).map(Resolved.Bound(_))
      case _ => None
    },
    TypedResolution.methods(this, _ == Text)((intrinsic, text, arguments) => Right(call(intrinsic, text, arguments))))

  override val unsupported: Seq[UnsupportedCall] =
    Seq(Seq("String", "format"), Seq("String", "join")).map(UnsupportedCall(Java, _))

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("WorkbookHelper", "split"), Some(2), Some("WorkbookHelper"), IntrinsicTheme.shared(TextSplit)),
    IntrinsicSpelling(Java, Seq("WorkbookHelper", "characters"), Some(1), Some("WorkbookHelper"), IntrinsicTheme.shared(TextCharacters)),
    IntrinsicSpelling(Java, Seq("WorkbookHelper", "isLetters"), Some(1), Some("WorkbookHelper"), IntrinsicTheme.shared(TextIsLetters)),
    IntrinsicSpelling(Python, Seq("ord"), Some(1), None, IntrinsicTheme.shared(TextCode)),
    IntrinsicSpelling(Python, Seq("chr"), Some(1), None, IntrinsicTheme.shared(TextFromCode)),
    // Java's code of the first character: the shared operation's text has only that one.
    IntrinsicSpelling(Java, Seq("Character", "codePointAt"), Some(2), None, IntrinsicMeaning(TextCode) {
      case Seq(text, E.Literal("0")) => Some(IntrinsicTheme.call(TextCode, text))
      case _ => None
    }),
    IntrinsicSpelling(Java, Seq("Character", "toString"), Some(1), None, IntrinsicTheme.shared(TextFromCode)),
    IntrinsicSpelling(Java, Seq("String", "valueOf"), Some(1), None, IntrinsicMeaning(TextLetter) {
      case Seq(E.MethodCall(receiver, "charAt", Seq(index))) => Some(IntrinsicTheme.call(TextLetter, receiver, index))
      case Seq(E.Call(path, Seq(index))) if path.size > 1 && path.last == "charAt" =>
        Some(IntrinsicTheme.call(TextLetter, path.init.tail.foldLeft[E](E.Name(path.head))(E.Member(_, _)), index))
      case _ => None
    }),
    // Snap's text attributes, chosen in the menu of `length of text`.
    IntrinsicSpelling(SnapLanguage, Seq("reportTextAttribute"), Some(1), None, IntrinsicTheme.shared(TextLength), options = Seq("length")),
    IntrinsicSpelling(SnapLanguage, Seq("reportTextAttribute"), Some(1), None, IntrinsicTheme.shared(TextUpper), options = Seq("upper case")),
    IntrinsicSpelling(SnapLanguage, Seq("reportTextAttribute"), Some(1), None, IntrinsicTheme.shared(TextLower), options = Seq("lower case")),
    // Snap has no letter class, so `text_is_letters` has no block (`SnapControlFlow.intrinsicsWithoutBlocks`).
    IntrinsicSpelling(SnapLanguage, Seq("reportUnicode"), Some(1), None, IntrinsicTheme.shared(TextCode)),
    IntrinsicSpelling(SnapLanguage, Seq("reportUnicodeAsLetter"), Some(1), None, IntrinsicTheme.shared(TextFromCode)),
    // Arduino C makes a text literal a `String` where C would add to its address; a letter is a `char` made a `String`.
    IntrinsicSpelling(ArduinoC, Seq("String"), Some(1), None, IntrinsicMeaning(TextLetter) {
      case Seq(literal@E.Literal(raw)) if StringLiteral.isQuoted(raw) => Some(literal)
      case Seq(E.MethodCall(receiver, "charAt", Seq(index))) => Some(IntrinsicTheme.call(TextLetter, receiver, index))
      case _ => None
    }))
}
