package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, ProgrammingLanguage, Python, Scala, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.neutral.NeutralCollectionOperation
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.execution.behaviour.{Behaviour, CollectionOperands, CollectionResult, Operands, ProgramError, RuntimeValue, StoredCollection}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral, StringLiteral}
import it.evadid.vm.naming.ErrorKind

import java.util.regex.Pattern

/** Text operations share zero-based positions and literal (not regular-expression) separators. A character's code is
  * its Unicode code point; a letter is a character of Unicode's letter categories, as in Python and Java.
  */
private[vm] object TextIntrinsics extends IntrinsicTheme {

  import BeDataType.{String as Text, Int as Index, Boolean as Truth, ListType}
  import BeIntrinsic.*
  import IntrinsicTheme.{call as _, *}
  import SharedOperation.fixed
  import SourceForm.{Call, Method, operand}

  private def text(result: String => String): Behaviour = Behaviour.Computed(operands => RuntimeValue.Text(result(operands.text(0))))

  private def newList(items: CollectionOperands => Iterable[String]): Behaviour = Behaviour.OnCollections(call =>
    CollectionResult.Creates(StoredCollection.ListItems(items(call).map(RuntimeValue.Text(_)).toVector)))

  /** A text's characters, its code points as Python counts them. */
  private def codePoints(text: String): List[String] =
    Iterator.iterate(0)(i => i + Character.charCount(text.codePointAt(i))).takeWhile(_ < text.length)
      .map(i => String(Character.toChars(text.codePointAt(i)))).toList

  /** Java's code of a text's first character: the shared operation's text has only that one. */
  private def codeOfFirst: Notation = shape(E.Call(Seq("Character", "codePointAt"), Seq(operand(0), E.Literal("0"))))

  override val operations: Seq[SharedOperation] = Seq(
    fixed(function(TextLength, "text_length", "text" -> Text)(Index))(
      Java -> method("length"), Scala -> field("length").reading(Method("length"), Method("size")), Python -> IntrinsicTheme.call("len"), ArduinoC -> method("length"), SnapLanguage -> menu("reportTextAttribute", "length"))(
      Behaviour.Computed(operands => RuntimeValue.Num(operands.text(0).length.toDouble))),
    // Java and Arduino C make the `char` a text. Snap's position counts from 1, which its writer and lowering shift.
    fixed(function(TextLetter, "text_letter", "text" -> Text, "index" -> Index)(Text))(
      Java -> shape(E.Call(Seq("String", "valueOf"), Seq(E.MethodCall(operand(0), "charAt", Seq(operand(1)))))), Scala -> index.reading(Method("charAt")), Python -> index,
      ArduinoC -> shape(E.Call(Seq("String"), Seq(E.MethodCall(operand(0), "charAt", Seq(operand(1)))))), SnapLanguage -> syntax)(
      Behaviour.Computed { operands =>
        val of = operands.text(0)
        val at = Operands.fromEnd(operands.number(1), of.length)
        ProgramError.unless(at == math.rint(at) && at >= 0 && at < of.length)(ErrorKind.IndexOutOfRange, "The text index is outside the text.")
        RuntimeValue.Text(of.charAt(at.toInt).toString)
      }),
    fixed(function(TextUpper, "text_upper", "text" -> Text)(Text))(
      Java -> method("toUpperCase"), Scala -> method("toUpperCase"), Python -> method("upper"), SnapLanguage -> menu("reportTextAttribute", "upper case"))(text(_.toUpperCase)),
    fixed(function(TextLower, "text_lower", "text" -> Text)(Text))(
      Java -> method("toLowerCase"), Scala -> method("toLowerCase"), Python -> method("lower"), SnapLanguage -> menu("reportTextAttribute", "lower case"))(text(_.toLowerCase)),
    fixed(function(TextTrim, "text_trim", "text" -> Text)(Text))(
      Java -> method("trim").reading(Method("strip")), Scala -> method("trim").reading(Method("strip")), Python -> method("strip"), SnapLanguage -> syntax)(text(_.trim)),
    fixed(function(TextContains, "text_contains", "text" -> Text, "part" -> Text)(Truth))(
      Java -> method("contains"), Scala -> method("contains"), Python -> shape(E.CollectionOperation(NeutralCollectionOperation.Contains, operand(0), Seq(operand(1)))),
      SnapLanguage -> syntax)(Behaviour.Computed(operands => RuntimeValue.truth(operands.text(0).contains(operands.text(1))))),
    fixed(function(TextSplit, "text_split", "text" -> Text, "separator" -> Text)(ListType(Text)))(
      Java -> IntrinsicTheme.call("WorkbookHelper", "split"), Scala -> IntrinsicTheme.call("WorkbookHelper", "split"), Python -> method("split"), SnapLanguage -> syntax)(newList { call =>
      val separator = call.argument(1).text
      ProgramError.unless(separator.nonEmpty)(ErrorKind.InvalidArgument, "The separator must not be empty.")
      // One part more than the run may hold stops it.
      call.argument(0).text.split(Pattern.quote(separator), (call.room().toLong + 1).min(Int.MaxValue).max(1).toInt)
    }),
    fixed(function(TextCharacters, "text_characters", "text" -> Text)(ListType(Text)))(
      Java -> IntrinsicTheme.call("WorkbookHelper", "characters"), Scala -> IntrinsicTheme.call("WorkbookHelper", "characters"), Python -> IntrinsicTheme.call("list"), SnapLanguage -> syntax)(
      newList(call => codePoints(call.argument(0).text))),
    fixed(function(TextSlice, "text_slice", "text" -> Text, "start" -> Index, "end" -> Index)(Text))(
      Java -> method("substring"), Scala -> method("substring").reading(Method("slice")), Python -> syntax, ArduinoC -> method("substring"), SnapLanguage -> syntax)(
      Behaviour.Computed { operands =>
        val of = operands.text(0)
        val outside = "The part's bounds are outside the text."
        val start = operands.whole(1, outside)(_ >= 0)
        RuntimeValue.Text(of.substring(start, operands.whole(2, outside)(end => end >= start && end <= of.length)))
      }),
    fixed(function(TextCode, "text_code", "text" -> Text)(Index))(
      Java -> codeOfFirst, Scala -> codeOfFirst, Python -> IntrinsicTheme.call("ord"),
      SnapLanguage -> IntrinsicTheme.call("reportUnicode"))(Behaviour.Computed { operands =>
      val of = operands.text(0)
      ProgramError.unless(of.codePointCount(0, of.length) == 1)(ErrorKind.General, "The text must be one character.")
      RuntimeValue.Num(of.codePointAt(0).toDouble)
    }),
    fixed(function(TextFromCode, "text_from_code", "code" -> Index)(Text))(
      Java -> IntrinsicTheme.call("Character", "toString"), Scala -> IntrinsicTheme.call("Character", "toString"), Python -> IntrinsicTheme.call("chr"), SnapLanguage -> IntrinsicTheme.call("reportUnicodeAsLetter"))(
      Behaviour.Computed(operands => RuntimeValue.Text(String(Character.toChars(
        operands.whole(0, "The number is no character code.", ErrorKind.InvalidArgument)(code => Character.isValidCodePoint(code.toInt))))))),
    // Snap has no letter class.
    fixed(function(TextIsLetters, "text_is_letters", "text" -> Text)(Truth))(
      Java -> IntrinsicTheme.call("WorkbookHelper", "isLetters"), Scala -> IntrinsicTheme.call("WorkbookHelper", "isLetters"), Python -> method("isalpha"))(Behaviour.Computed { operands =>
      val characters = codePoints(operands.text(0))
      RuntimeValue.truth(characters.nonEmpty && characters.forall(character => Character.isLetter(character.codePointAt(0))))
    }))

  def call(intrinsic: BeIntrinsic, receiver: BeExpression, arguments: Seq[BeExpression]): BeFunctionCall =
    BeFunctionCall(CoreLibrary.definition(intrinsic), receiver +: arguments)

  /** `text`'s characters as a list, which a loop over a text iterates and a new list of a text holds. */
  def characters(text: BeExpression): BeFunctionCall = call(TextCharacters, text, Nil)

  /** `text` from `start` to its end: Java's `s.substring(a)`, Python's `s[a:]`. */
  def toEnd(text: BeExpression, start: BeExpression): BeFunctionCall = call(TextSlice, text, Seq(start, call(TextLength, text, Nil)))

  /** Whether `call` is a part [[toEnd]] makes: the writers leave its end out, and the text is computed only
    * once. Snap's block needs the end, so Snap has no form for a part of a text that cannot be computed twice.
    */
  def isToEnd(call: BeFunctionCall): Boolean = call.signature.intrinsic.contains(TextSlice) && call == toEnd(call.arguments.head, call.arguments(1))

  /** The arguments a writer passes in `call`: an end [[toEnd]] adds is left out. */
  def writtenArguments(call: BeFunctionCall): List[BeExpression] = if isToEnd(call) then call.arguments.init else call.arguments

  /** The count of a repetition `language` writes as the method `name` of a text with `arguments`, which the shared
    * tree writes as the text operator `*`: Java's `s.repeat(n)`. Java's writer guards Python's empty text for a negative
    * count as `s.repeat(Math.max(0, n))`, which is read back as `s * n`.
    */
  private def repetitionCount(language: ProgrammingLanguage, name: String, arguments: List[BeExpression]): Option[BeExpression] =
    arguments match {
      case List(count) if SharedOperations.operator("*", ofText = true).exists(_.methods(language).contains(name)) => Some(count match {
        case maximum: BeFunctionCall if maximum.signature.intrinsic.contains(Maximum) => maximum.arguments match {
          case List(BeUseValue(BeDataValueLiteral("0"), _), guarded) => guarded
          case _ => count
        }
        case other => other
      })
      case _ => None
    }

  /** `text` repeated `count` times, the text operator `*`. */
  private def repeated(text: BeExpression, count: BeExpression): Option[BeExpression] =
    SharedOperations.operator("*", ofText = true).flatMap(_.definitions.find(_.inputs.headOption.exists(_.variableType == Text)))
      .map(definition => BeFunctionCall(definition, List(text, count)))

  /** A text's repetition ([[repetitionCount]]) and its part without an end ([[toEnd]]), then its methods and functions. */
  override private[conversion] lazy val resolutions: Seq[TypedResolution] = Seq(
    (language, use) => use match {
      case TypedUse.Method(text, name, arguments, _) if text.staticInformationExpression.staticType == Text =>
        repetitionCount(language, name, arguments).flatMap(count => repeated(text, count)).orElse(arguments match {
          case List(start) if TypedResolution.method(this, language, Text, name, 2).contains(TextSlice) => Some(toEnd(text, start))
          case _ => None
        }).map(Resolved.Bound(_))
      // Scala's position in a text is a character, which `s(0).toString` makes the text the shared tree has there.
      case TypedUse.Function("str", List(letter: BeFunctionCall)) if language == Scala && letter.signature.intrinsic.contains(TextLetter) => Some(Resolved.Bound(letter))
      case _ => None
    },
    TypedResolution.methods(this)((intrinsic, text, arguments) => Right(call(intrinsic, text, arguments))))

  /** Arduino C makes a text literal a `String` where C would add to its address. */
  override val patterns: Seq[CallPattern] = Seq(CallPattern(ArduinoC, Seq("String"), {
    case Seq(literal@E.Literal(raw)) if StringLiteral.isQuoted(raw) => Some(literal)
    case _ => None
  }))

  override val unsupported: Seq[UnsupportedCall] =
    Seq(Seq("String", "format"), Seq("String", "join")).map(UnsupportedCall(Java, _))
}
