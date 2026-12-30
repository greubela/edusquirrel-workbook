package it.evadid.workbook.authoring

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.{ElementId, WorkbookId}

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.workbook.session.user.User
import it.evadid.workbook.elements.display.UnreadableElement
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import upickle.default.*

/** What an author edits in the workbook editor: the workbook and its texts, the entries of its language-map group
  * `textGroup` (see `docs/architecture/language-maps.md`). The workbook is the source of truth for structure and ids; the texts are
  * what its ids show. Changed only through [[WorkbookEdits]].
  */
final case class WorkbookDraft(workbook: Workbook, texts: ParsedTriples, textGroup: String) derives ReadWriter {

  def languages: LanguageConfig = workbook.metadata.languages

  /** The id of the text with `key` in this workbook's group. */
  def textId(key: String): LanguageMapContentId = LanguageMapContentId(textGroup, key)

  /** The entries of `id`. */
  def entries(id: LanguageMapContentId): Seq[LanguageMapEntry] = texts.entries.filter(_.contentId == id).toSeq

  /** The content of `id` for `language`, if written. */
  def content(id: LanguageMapContentId, language: LanguageScope[HumanLanguage]): Option[LanguageMapContent] =
    entries(id).find(entry => entry.language == language && entry.programmingLanguage == LanguageScope.AllLanguages)
      .map(_.content)

  /** The kind of text `id` holds, from its entries (plain text where it has none). */
  def textKind(id: LanguageMapContentId): TextKind = TextKind.of(entries(id).map(_.content))

  /** The languages `id` is written in: an image in the languages its entries have (one for all where it has none),
    * other text in each workbook language.
    */
  def textScopes(id: LanguageMapContentId): Seq[LanguageScope[HumanLanguage]] =
    if textKind(id).universal then entries(id).map(_.language).distinct match {
      case Seq() => Seq(LanguageScope.AllLanguages)
      case written => written
    } else languages.availableHumanLanguages.map(LanguageScope.Only(_))

  /** Element ids in use, so that new ones differ (answers are stored by element id), also those of the entries an
    * unreadable element keeps.
    */
  lazy val usedIds: Set[ElementId] = (workbook +: workbook.allChildrenFullSubtree).flatMap {
    case unreadable: UnreadableElement => unreadable.savedIds
    case element => Set(element.elementId)
  }.toSet

  /** The note an opened draft shows where some of its elements cannot be read ([[UnreadableElement]]). */
  def unreadableNote: Option[String] = Option(UnreadableElement.in(workbook)).filter(_.nonEmpty).map(found =>
    s"${found.size} element(s) cannot be read and are kept unchanged when saving: ${found.map(_.elementId.text).mkString(", ")}.")

  /** A new element id `<workbook>-<stem>-<n>`, `n` the smallest number not in use. */
  def newId(stem: String): ElementId =
    LazyList.from(1).map(n => ElementId(s"${workbook.elementId.text}-$stem-$n")).find(!usedIds.contains(_)).get
}

object WorkbookDraft {

  /** A text group from a workbook id: its words in camelCase, as the existing groups are named. */
  def groupFor(workbookId: String): String = workbookId.split("[^A-Za-z0-9]+").filter(_.nonEmpty).toList match {
    case first :: rest => (first.toLowerCase :: rest.map(_.toLowerCase.capitalize)).mkString
    case Nil => "workbook"
  }

  /** A new workbook `id` in German and English, with one empty section. */
  def create(id: WorkbookId): WorkbookDraft = {
    val group = groupFor(id.text)
    val title = LanguageMapContentId(group, "title")
    val workbook = Workbook(id, WorkbookMetadata(Set(User("", UserId(""), "")), Set.empty, title, LanguageConfig(List(German, English), Some(German))), Nil)
    val draft = WorkbookDraft(workbook, ParsedTriples(Placeholders.texts(title, workbook.metadata.languages.availableHumanLanguages, Placeholders.WorkbookTitle)), group)
    WorkbookEdits.addSection(draft, 0).map(_._1).getOrElse(draft)
  }

  /** `workbook` with the entries of its text group among `loaded` (an opened catalogue workbook's texts). */
  def of(workbook: Workbook, loaded: ParsedTriples): WorkbookDraft = {
    val group = workbook.metadata.workbookTitle.languageMapId
    WorkbookDraft(workbook, ParsedTriples(loaded.entries.filter(_.contentId.languageMapId == group)), group)
  }
}

/** The kinds of text a text field can hold, in the authored vocabulary of the language maps. */
enum TextKind {
  /** Text shown literally. */
  case Plain
  /** Text with emphasis, inline code and code blocks. */
  case Markdown
  /** An image, one address for all languages unless its caption differs between them. */
  case Image

  /** `text` as content of this kind in place of `previous`: an image's address, keeping the caption and copyright of
    * the image it replaces (none and unknown for a new one).
    */
  def content(text: String, previous: Option[LanguageMapContent]): LanguageMapContent = this match {
    case Plain => LanguageMapContent.plain(text)
    case Markdown => LanguageMapContent.Text(text, LanguageMapContent.TextFormat.Markdown)
    case Image => previous match {
      case Some(image: LanguageMapContent.Image) => image.copy(source = text)
      case _ => LanguageMapContent.Image.untitled(text)
    }
  }

  /** Whether this kind is written once for all human languages where nothing else is written. */
  def universal: Boolean = this == Image
}

object TextKind {
  /** The kind of `contents`: an image if any is, Markdown if any is, else plain text. */
  def of(contents: Seq[LanguageMapContent]): TextKind =
    if contents.exists(_.isInstanceOf[LanguageMapContent.Image]) then Image
    else if contents.exists {
      case LanguageMapContent.Text(_, LanguageMapContent.TextFormat.Markdown) => true
      case _ => false
    } then Markdown
    else Plain
}

/** The texts a new element starts with, in every language of the workbook, so that nothing shows only its id. */
object Placeholders {
  /** A placeholder text, in German and English; other languages get the English one. */
  final case class Placeholder(german: String, english: String) {
    def in(language: HumanLanguage): String = if language == German then german else english
  }

  val WorkbookTitle: Placeholder = Placeholder("Neues Workbook", "New workbook")
  val SectionTitle: Placeholder = Placeholder("Neuer Abschnitt", "New section")
  val BoxTitle: Placeholder = Placeholder("Neue Aufgabe", "New task")
  val Text: Placeholder = Placeholder("Neuer Text", "New text")
  val Instruction: Placeholder = Placeholder("Was ist zu tun?", "What is to be done?")
  val CollapsibleTitle: Placeholder = Placeholder("Hilfe", "Help")
  val ImageAddress: String = "primmPython/turtle-beispielgrafik.jpg"

  /** `placeholder` as plain text of `id` in each of `languages`. */
  def texts(id: LanguageMapContentId, languages: Seq[HumanLanguage], placeholder: Placeholder): Set[LanguageMapEntry] =
    languages.map(language => LanguageMapEntry(id, LanguageScope.Only(language), LanguageScope.AllLanguages, LanguageMapContent.plain(placeholder.in(language)))).toSet
}
