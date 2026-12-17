package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.defining.BeIntrinsic.*
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.PipelineMessage
import scala.util.Try
import upickle.default.ReadWriter
import upickle.implicits.key

/** The theme of a shared built-in ([[IntrinsicTheme]]), as notes name it; a persisted name is its literal. */
enum IntrinsicThemeId derives ReadWriter {
  @key("lists") case Lists
  @key("sets") case Sets
  @key("dictionaries") case Dictionaries
  @key("text") case Text
  @key("math") case Math
  @key("conversions") case Conversions
  @key("turtle") case Turtle
  @key("system") case System
  @key("library") case Library
}

/** A call reading bound to a shared built-in: its intrinsic, its theme and what the call means in the shared model, e.g.
  * "list item (get)" for Java's `prime[p]` and Python's `prime[p]`.
  */
final case class IntrinsicUse(intrinsic: BeIntrinsic, theme: IntrinsicThemeId, meaning: LanguageMap[HumanLanguage]) derives ReadWriter

/** What each intrinsic means, in words: one table for every language's calls of it. */
private[conversion] object IntrinsicMeanings {
  private def at(theme: IntrinsicThemeId, english: String, german: String) = (theme, PipelineMessage(english, german))

  private def of(intrinsic: BeIntrinsic): (IntrinsicThemeId, LanguageMap[HumanLanguage]) = {
    import IntrinsicThemeId as T
    intrinsic match {
      case TextLength => at(T.Text, "text length", "Textlänge")
      case TextLetter => at(T.Text, "letter of a text", "Buchstabe eines Textes")
      case TextUpper => at(T.Text, "text in upper case", "Text in Großbuchstaben")
      case TextLower => at(T.Text, "text in lower case", "Text in Kleinbuchstaben")
      case TextTrim => at(T.Text, "text without surrounding spaces", "Text ohne umgebende Leerzeichen")
      case TextContains => at(T.Text, "text contains", "Text enthält")
      case TextSplit => at(T.Text, "split text", "Text teilen")
      case RandomInteger => at(T.Math, "random whole number", "zufällige ganze Zahl")
      case Pi => at(T.Math, "pi", "Pi")
      case RoundHalfUp => at(T.Math, "round", "runden")
      case Absolute => at(T.Math, "absolute value", "Betrag")
      case Maximum => at(T.Math, "maximum", "Maximum")
      case Minimum => at(T.Math, "minimum", "Minimum")
      case SquareRoot => at(T.Math, "square root", "Quadratwurzel")
      case Random => at(T.Math, "random number", "Zufallszahl")
      case ToInteger => at(T.Conversions, "convert to whole number", "in ganze Zahl umwandeln")
      case ToNumber => at(T.Conversions, "convert to number", "in Zahl umwandeln")
      case ToText => at(T.Conversions, "convert to text", "in Text umwandeln")
      case ToBoolean => at(T.Conversions, "convert to truth value", "in Wahrheitswert umwandeln")
      case ListOf => at(T.Lists, "new list", "neue Liste")
      case ListFilled => at(T.Lists, "new list of n items", "neue Liste mit n Elementen")
      case ListFrom => at(T.Lists, "new list of the items", "neue Liste der Elemente")
      case ListGet => at(T.Lists, "list item (get)", "Listenelement (lesen)")
      case ListSet => at(T.Lists, "list item (set)", "Listenelement (setzen)")
      case ListAppend => at(T.Lists, "append to list", "an Liste anhängen")
      case ListLength => at(T.Lists, "list length", "Listenlänge")
      case ListContains => at(T.Lists, "list contains", "Liste enthält")
      case ListIndexOf => at(T.Lists, "position in list", "Position in Liste")
      case ListRemoveAt => at(T.Lists, "remove list item", "Listenelement entfernen")
      case ListInsert => at(T.Lists, "insert list item", "Listenelement einfügen")
      case ListSlice => at(T.Lists, "part of a list", "Teil einer Liste")
      case SetOf => at(T.Sets, "new set", "neue Menge")
      case SetFrom => at(T.Sets, "new set of the items", "neue Menge der Elemente")
      case SetAdd => at(T.Sets, "add to set", "zur Menge hinzufügen")
      case SetRemove => at(T.Sets, "remove from set", "aus Menge entfernen")
      case SetContains => at(T.Sets, "set contains", "Menge enthält")
      case SetSize => at(T.Sets, "set size", "Größe der Menge")
      case SetUnion => at(T.Sets, "union of sets", "Vereinigung von Mengen")
      case SetIntersection => at(T.Sets, "intersection of sets", "Schnitt von Mengen")
      case SetDifference => at(T.Sets, "difference of sets", "Differenz von Mengen")
      case SetAddAll => at(T.Sets, "add all to set", "alle zur Menge hinzufügen")
      case SetRetainAll => at(T.Sets, "keep common items in set", "gemeinsame Elemente in Menge behalten")
      case SetRemoveAll => at(T.Sets, "remove all from set", "alle aus Menge entfernen")
      case SetContainsAll => at(T.Sets, "set contains all", "Menge enthält alle")
      case DictOf => at(T.Dictionaries, "new dictionary", "neues Wörterbuch")
      case DictFrom => at(T.Dictionaries, "new dictionary of the entries", "neues Wörterbuch der Einträge")
      case DictGet => at(T.Dictionaries, "dictionary value (get)", "Wörterbuchwert (lesen)")
      case DictGetOrDefault => at(T.Dictionaries, "dictionary value or default", "Wörterbuchwert oder Vorgabe")
      case DictPut => at(T.Dictionaries, "dictionary value (set)", "Wörterbuchwert (setzen)")
      case DictContainsKey => at(T.Dictionaries, "dictionary contains key", "Wörterbuch enthält Schlüssel")
      case DictRemove => at(T.Dictionaries, "remove dictionary entry", "Wörterbucheintrag entfernen")
      case DictSize => at(T.Dictionaries, "dictionary size", "Größe des Wörterbuchs")
      case DictKeys => at(T.Dictionaries, "dictionary keys", "Schlüssel des Wörterbuchs")
      case DictValues => at(T.Dictionaries, "dictionary values", "Werte des Wörterbuchs")
      case Turtle => at(T.Turtle, "turtle command", "Turtle-Befehl")
      case Print => at(T.System, "print", "Ausgabe")
      case PrintErr => at(T.System, "print error", "Fehlerausgabe")
      case PrintInline => at(T.System, "print without line break", "Ausgabe ohne Zeilenumbruch")
      case PrintInlineErr => at(T.System, "print error without line break", "Fehlerausgabe ohne Zeilenumbruch")
      case FetchText => at(T.Library, "text from a web address", "Text einer Webadresse")
    }
  }

  /** What `call` of a shared built-in means, if it calls one: a turtle command names its command (`turtle command
    * forward`), a new filled list its length as `language` writes it (`new list of p items`).
    */
  def use(call: BeFunctionCall, language: ProgrammingLanguage): Option[IntrinsicUse] = call.funcDef.intrinsic.map { intrinsic =>
    val (theme, meaning) = of(intrinsic)
    val detailed = intrinsic match {
      case Turtle =>
        val command = call.funcDef.universalName
        PipelineMessage(s"turtle command $command", s"Turtle-Befehl $command")
      case ListFilled => call.arguments.headOption.flatMap(length => Try(
          ProgrammingStateConverter.fragment(length, language)).toOption).filter(_.nonEmpty)
        .fold(meaning)(length => PipelineMessage(s"new list of $length items", s"neue Liste mit $length Elementen"))
      case _ => meaning
    }
    IntrinsicUse(intrinsic, theme, detailed)
  }
}
