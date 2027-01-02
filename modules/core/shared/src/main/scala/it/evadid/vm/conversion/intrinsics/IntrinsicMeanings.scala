package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.defining.BeIntrinsic.*
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.modules.ErrorFunctionality
import scala.util.Try
import upickle.default.ReadWriter
import upickle.implicits.key

/** The theme of a shared built-in ([[IntrinsicTheme]]), as notes name it; a persisted name is its literal. */
enum IntrinsicThemeId derives ReadWriter {
  @key("lists") case Lists
  @key("sets") case Sets
  @key("dictionaries") case Dictionaries
  @key("text") case Text
  @key("errors") case Errors
  @key("math") case Math
  @key("conversions") case Conversions
  @key("turtle") case Turtle
  @key("robot") case Robot
  @key("system") case System
  @key("library") case Library
}

/** A call reading bound to a shared built-in: its intrinsic, its theme and what the call means in the shared model, e.g.
  * "list item (get)" for Java's `prime[p]` and Python's `prime[p]`.
  */
final case class IntrinsicUse(intrinsic: BeIntrinsic, theme: IntrinsicThemeId, meaning: MessageText) derives ReadWriter

/** What each intrinsic means, in words: one table for every language's calls of it. */
private[conversion] object IntrinsicMeanings {
  /** The theme and the meaning of an intrinsic, its entry `Message-Intrinsic-<key>`. */
  private def at(theme: IntrinsicThemeId, key: String) = (theme, Messages(s"Intrinsic-$key"))

  def of(intrinsic: BeIntrinsic): (IntrinsicThemeId, MessageText) = {
    import IntrinsicThemeId as T
    intrinsic match {
      case TextLength => at(T.Text, "TextLength")
      case TextLetter => at(T.Text, "TextLetter")
      case TextUpper => at(T.Text, "TextUpper")
      case TextLower => at(T.Text, "TextLower")
      case TextTrim => at(T.Text, "TextTrim")
      case TextContains => at(T.Text, "TextContains")
      case TextSplit => at(T.Text, "TextSplit")
      case TextCharacters => at(T.Text, "TextCharacters")
      case TextSlice => at(T.Text, "TextSlice")
      case TextCode => at(T.Text, "TextCode")
      case TextFromCode => at(T.Text, "TextFromCode")
      case TextIsLetters => at(T.Text, "TextIsLetters")
      case RandomInteger => at(T.Math, "RandomInteger")
      case Pi => at(T.Math, "Pi")
      case RoundHalfUp => at(T.Math, "RoundHalfUp")
      case Absolute => at(T.Math, "Absolute")
      case Maximum => at(T.Math, "Maximum")
      case Minimum => at(T.Math, "Minimum")
      case SquareRoot => at(T.Math, "SquareRoot")
      case Random => at(T.Math, "Random")
      case ToInteger => at(T.Conversions, "ToInteger")
      case ToNumber => at(T.Conversions, "ToNumber")
      case ToText => at(T.Conversions, "ToText")
      case ToBoolean => at(T.Conversions, "ToBoolean")
      case ListOf => at(T.Lists, "ListOf")
      case ListFilled => at(T.Lists, "ListFilled")
      case ListTable => at(T.Lists, "ListTable")
      case ListFrom => at(T.Lists, "ListFrom")
      case ListGet => at(T.Lists, "ListGet")
      case ListSet => at(T.Lists, "ListSet")
      case ListAppend => at(T.Lists, "ListAppend")
      case ListLength => at(T.Lists, "ListLength")
      case ListContains => at(T.Lists, "ListContains")
      case ListIndexOf => at(T.Lists, "ListIndexOf")
      case ListRemoveAt => at(T.Lists, "ListRemoveAt")
      case ListInsert => at(T.Lists, "ListInsert")
      case ListSlice => at(T.Lists, "ListSlice")
      case SetOf => at(T.Sets, "SetOf")
      case SetFrom => at(T.Sets, "SetFrom")
      case SetAdd => at(T.Sets, "SetAdd")
      case SetRemove => at(T.Sets, "SetRemove")
      case SetContains => at(T.Sets, "SetContains")
      case SetSize => at(T.Sets, "SetSize")
      case SetUnion => at(T.Sets, "SetUnion")
      case SetIntersection => at(T.Sets, "SetIntersection")
      case SetDifference => at(T.Sets, "SetDifference")
      case SetAddAll => at(T.Sets, "SetAddAll")
      case SetRetainAll => at(T.Sets, "SetRetainAll")
      case SetRemoveAll => at(T.Sets, "SetRemoveAll")
      case SetContainsAll => at(T.Sets, "SetContainsAll")
      case DictOf => at(T.Dictionaries, "DictOf")
      case DictFrom => at(T.Dictionaries, "DictFrom")
      case DictGet => at(T.Dictionaries, "DictGet")
      case DictGetOrDefault => at(T.Dictionaries, "DictGetOrDefault")
      case DictPut => at(T.Dictionaries, "DictPut")
      case DictContainsKey => at(T.Dictionaries, "DictContainsKey")
      case DictRemove => at(T.Dictionaries, "DictRemove")
      case DictSize => at(T.Dictionaries, "DictSize")
      case DictKeys => at(T.Dictionaries, "DictKeys")
      case DictValues => at(T.Dictionaries, "DictValues")
      case BeIntrinsic.Error => at(T.Errors, "Error")
      case Turtle => at(T.Turtle, "Turtle")
      case TurtleDone => (T.Turtle, Messages("Intrinsic-TurtleCommand", Messages.code("done")))
      case Robot => at(T.Robot, "Robot")
      case Print => at(T.System, "Print")
      case PrintErr => at(T.System, "PrintErr")
      case PrintInline => at(T.System, "PrintInline")
      case PrintInlineErr => at(T.System, "PrintInlineErr")
      case ReadLine => at(T.System, "ReadLine")
      case FetchText => at(T.Library, "FetchText")
      case Arduino => at(T.Library, "Arduino")
    }
  }

  /** What `call` of a shared built-in means, if it calls one: a turtle or robot command names its command
    * (`turtle command forward`), a new filled list its length as `language` writes it (`new list of p items`).
    */
  def use(call: BeFunctionCall, language: ProgrammingLanguage): Option[IntrinsicUse] = call.signature.intrinsic.map { intrinsic =>
    val (theme, meaning) = of(intrinsic)
    val detailed = intrinsic match {
      case Turtle => Messages("Intrinsic-TurtleCommand", Messages.code(call.signature.universalName))
      case Robot => Messages("Intrinsic-RobotCommand", Messages.code(call.signature.universalName))
      case ListFilled => call.arguments.headOption.flatMap(length => Try(
          ProgrammingStateConverter.fragment(length, language)).toOption.flatten).filter(_.nonEmpty)
        .fold(meaning)(length => Messages("Intrinsic-ListFilledOf", Messages.code(length)))
      case BeIntrinsic.Error if ErrorFunctionality.made(call).isEmpty => Messages("Intrinsic-ErrorMessage")
      case _ => meaning
    }
    IntrinsicUse(intrinsic, theme, detailed)
  }
}
