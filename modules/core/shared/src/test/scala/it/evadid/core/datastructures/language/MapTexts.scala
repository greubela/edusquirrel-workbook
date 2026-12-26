package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}

import it.evadid.vm.conversion.layer.PipelineDiagnostic
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.diagnostics.UnsupportedReason

import java.nio.file.{Files, Path}

/** Core's texts as the client shows them ([[MessageText.in]]), read from the language maps in `resources`: an entry
  * missing in a language falls back to English, as the client's lookup does. For specs that check what a student reads.
  */
object MapTexts {
  private val root = Path.of(sys.props("user.dir"), "resources", "languageMaps", "eva")
  private val cached = scala.collection.concurrent.TrieMap.empty[(String, HumanLanguage), Map[String, LanguageMapContent.Text]]

  private def entries(mapId: String, human: HumanLanguage): Map[String, LanguageMapContent.Text] = cached.getOrElseUpdate((mapId, human), {
    val file = Files.list(root).toArray.map(_.asInstanceOf[Path]).find(_.getFileName.toString.toLowerCase == mapId)
      .map(_.resolve(s"map-${human.localeCode}.json")).filter(Files.exists(_))
    file.fold(Map.empty)(found => ujson.read(Files.readString(found)).obj.toMap.flatMap((key, value) =>
      LanguageMapContent.readAuthored(value).collect { case text: LanguageMapContent.Text => key.toLowerCase -> text }))
  })

  /** The text of `id` in `human`, else in English, else its id. */
  def text(human: HumanLanguage)(id: LanguageMapContentId): LanguageMapContent =
    entries(id.languageMapId, human).get(id.entryKey).filter(_.text.nonEmpty)
      .orElse(entries(id.languageMapId, English).get(id.entryKey)).getOrElse(LanguageMapContent.plain(id.fullId))

  /** The entries `message` and the texts nested in its arguments name that have no English text. */
  def missing(message: MessageText): Seq[LanguageMapContentId] = message match {
    case MessageText.Untranslated(_) => Nil
    case MessageText.Entry(id, args) =>
      Option.unless(entries(id.languageMapId, English).get(id.entryKey).exists(_.text.nonEmpty))(id).toSeq ++ args.flatMap {
        case MessageArg.Text(nested) => missing(nested)
        case MessageArg.Texts(nested, _) => nested.flatMap(missing)
        case _ => Nil
      }
  }

  extension (message: MessageText) {
    /** `message` in words, as a student reading `human` sees it. */
    def getInLanguage(human: HumanLanguage): String = message.in(text(human))
  }

  extension (diagnostic: PipelineDiagnostic) {
    /** The diagnostic's message as a student reading English sees it (`text` is its language-free form). */
    def english: String = diagnostic.message.getInLanguage(English)
  }

  extension (reason: UnsupportedReason) {
    /** Why code has no shared form, as a student reading English reads it. */
    def english: String = reason.text.getInLanguage(English)
  }

  extension (failure: ProgrammingConversionException) {
    /** What the failure says, as a student reading English reads it (its message is the language-free form). */
    def english: String = failure.text.getInLanguage(English)
  }
}
