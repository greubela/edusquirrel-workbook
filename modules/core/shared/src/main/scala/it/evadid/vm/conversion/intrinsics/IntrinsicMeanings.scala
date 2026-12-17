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
  private def at(theme: IntrinsicThemeId, english: String, german: String, french: String) = (theme, PipelineMessage(english, german, french))

  private def of(intrinsic: BeIntrinsic): (IntrinsicThemeId, LanguageMap[HumanLanguage]) = {
    import IntrinsicThemeId as T
    intrinsic match {
      case TextLength => at(T.Text, "text length", "Textlänge", "longueur du texte")
      case TextLetter => at(T.Text, "letter of a text", "Buchstabe eines Textes", "lettre d’un texte")
      case TextUpper => at(T.Text, "text in upper case", "Text in Großbuchstaben", "texte en majuscules")
      case TextLower => at(T.Text, "text in lower case", "Text in Kleinbuchstaben", "texte en minuscules")
      case TextTrim => at(T.Text, "text without surrounding spaces", "Text ohne umgebende Leerzeichen", "texte sans espaces autour")
      case TextContains => at(T.Text, "text contains", "Text enthält", "le texte contient")
      case TextSplit => at(T.Text, "split text", "Text teilen", "découper un texte")
      case RandomInteger => at(T.Math, "random whole number", "zufällige ganze Zahl", "nombre entier aléatoire")
      case Pi => at(T.Math, "pi", "Pi", "pi")
      case RoundHalfUp => at(T.Math, "round", "runden", "arrondir")
      case Absolute => at(T.Math, "absolute value", "Betrag", "valeur absolue")
      case Maximum => at(T.Math, "maximum", "Maximum", "maximum")
      case Minimum => at(T.Math, "minimum", "Minimum", "minimum")
      case SquareRoot => at(T.Math, "square root", "Quadratwurzel", "racine carrée")
      case Random => at(T.Math, "random number", "Zufallszahl", "nombre aléatoire")
      case ToInteger => at(T.Conversions, "convert to whole number", "in ganze Zahl umwandeln", "convertir en nombre entier")
      case ToNumber => at(T.Conversions, "convert to number", "in Zahl umwandeln", "convertir en nombre")
      case ToText => at(T.Conversions, "convert to text", "in Text umwandeln", "convertir en texte")
      case ToBoolean => at(T.Conversions, "convert to truth value", "in Wahrheitswert umwandeln", "convertir en valeur de vérité")
      case ListOf => at(T.Lists, "new list", "neue Liste", "nouvelle liste")
      case ListFilled => at(T.Lists, "new list of n items", "neue Liste mit n Elementen", "nouvelle liste de n éléments")
      case ListFrom => at(T.Lists, "new list of the items", "neue Liste der Elemente", "nouvelle liste des éléments")
      case ListGet => at(T.Lists, "list item (get)", "Listenelement (lesen)", "élément de liste (lire)")
      case ListSet => at(T.Lists, "list item (set)", "Listenelement (setzen)", "élément de liste (modifier)")
      case ListAppend => at(T.Lists, "append to list", "an Liste anhängen", "ajouter à la liste")
      case ListLength => at(T.Lists, "list length", "Listenlänge", "longueur de la liste")
      case ListContains => at(T.Lists, "list contains", "Liste enthält", "la liste contient")
      case ListIndexOf => at(T.Lists, "position in list", "Position in Liste", "position dans la liste")
      case ListRemoveAt => at(T.Lists, "remove list item", "Listenelement entfernen", "supprimer un élément de liste")
      case ListInsert => at(T.Lists, "insert list item", "Listenelement einfügen", "insérer un élément de liste")
      case ListSlice => at(T.Lists, "part of a list", "Teil einer Liste", "partie d’une liste")
      case SetOf => at(T.Sets, "new set", "neue Menge", "nouvel ensemble")
      case SetFrom => at(T.Sets, "new set of the items", "neue Menge der Elemente", "nouvel ensemble des éléments")
      case SetAdd => at(T.Sets, "add to set", "zur Menge hinzufügen", "ajouter à l’ensemble")
      case SetRemove => at(T.Sets, "remove from set", "aus Menge entfernen", "retirer de l’ensemble")
      case SetContains => at(T.Sets, "set contains", "Menge enthält", "l’ensemble contient")
      case SetSize => at(T.Sets, "set size", "Größe der Menge", "taille de l’ensemble")
      case SetUnion => at(T.Sets, "union of sets", "Vereinigung von Mengen", "union d’ensembles")
      case SetIntersection => at(T.Sets, "intersection of sets", "Schnitt von Mengen", "intersection d’ensembles")
      case SetDifference => at(T.Sets, "difference of sets", "Differenz von Mengen", "différence d’ensembles")
      case SetAddAll => at(T.Sets, "add all to set", "alle zur Menge hinzufügen", "tout ajouter à l’ensemble")
      case SetRetainAll => at(T.Sets, "keep common items in set", "gemeinsame Elemente in Menge behalten", "garder les éléments communs dans l’ensemble")
      case SetRemoveAll => at(T.Sets, "remove all from set", "alle aus Menge entfernen", "tout retirer de l’ensemble")
      case SetContainsAll => at(T.Sets, "set contains all", "Menge enthält alle", "l’ensemble contient tout")
      case DictOf => at(T.Dictionaries, "new dictionary", "neues Wörterbuch", "nouveau dictionnaire")
      case DictFrom => at(T.Dictionaries, "new dictionary of the entries", "neues Wörterbuch der Einträge", "nouveau dictionnaire des entrées")
      case DictGet => at(T.Dictionaries, "dictionary value (get)", "Wörterbuchwert (lesen)", "valeur du dictionnaire (lire)")
      case DictGetOrDefault => at(T.Dictionaries, "dictionary value or default", "Wörterbuchwert oder Vorgabe", "valeur du dictionnaire ou valeur par défaut")
      case DictPut => at(T.Dictionaries, "dictionary value (set)", "Wörterbuchwert (setzen)", "valeur du dictionnaire (modifier)")
      case DictContainsKey => at(T.Dictionaries, "dictionary contains key", "Wörterbuch enthält Schlüssel", "le dictionnaire contient la clé")
      case DictRemove => at(T.Dictionaries, "remove dictionary entry", "Wörterbucheintrag entfernen", "supprimer une entrée du dictionnaire")
      case DictSize => at(T.Dictionaries, "dictionary size", "Größe des Wörterbuchs", "taille du dictionnaire")
      case DictKeys => at(T.Dictionaries, "dictionary keys", "Schlüssel des Wörterbuchs", "clés du dictionnaire")
      case DictValues => at(T.Dictionaries, "dictionary values", "Werte des Wörterbuchs", "valeurs du dictionnaire")
      case Turtle => at(T.Turtle, "turtle command", "Turtle-Befehl", "commande de tortue")
      case Print => at(T.System, "print", "Ausgabe", "afficher")
      case PrintErr => at(T.System, "print error", "Fehlerausgabe", "afficher une erreur")
      case PrintInline => at(T.System, "print without line break", "Ausgabe ohne Zeilenumbruch", "afficher sans retour à la ligne")
      case PrintInlineErr => at(T.System, "print error without line break", "Fehlerausgabe ohne Zeilenumbruch", "afficher une erreur sans retour à la ligne")
      case FetchText => at(T.Library, "text from a web address", "Text einer Webadresse", "texte d’une adresse web")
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
        PipelineMessage(s"turtle command $command", s"Turtle-Befehl $command", s"commande de tortue $command")
      case ListFilled => call.arguments.headOption.flatMap(length => Try(
          ProgrammingStateConverter.fragment(length, language)).toOption).filter(_.nonEmpty)
        .fold(meaning)(length => PipelineMessage(s"new list of $length items", s"neue Liste mit $length Elementen", s"nouvelle liste de $length éléments"))
      case _ => meaning
    }
    IntrinsicUse(intrinsic, theme, detailed)
  }
}
