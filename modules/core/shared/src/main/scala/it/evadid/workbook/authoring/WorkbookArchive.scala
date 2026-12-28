package it.evadid.workbook.authoring

import it.evadid.core.datastructures.language.AppLanguage.humanLanguages
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.zip.{ZipArchive, ZipArchiveError}
import it.evadid.workbook.elements.structure.Workbook

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** A workbook as the editor downloads and opens it: a ZIP holding `<workbook id>.evaworkbook`, exactly what
  * `write[Workbook]` writes and `WorkbookElementFactory` reads (the codec `SessionData` saves workbooks with), and the
  * workbook's language maps as
  * `languageMaps/<group>/map-<language>.json` in the authored vocabulary (`map-universal.json` for entries of all
  * languages), ready for `resources/languageMaps/eva/`.
  */
object WorkbookArchive {
  /** The extension of the workbook file, in an archive or on its own. */
  val Extension = ".evaworkbook"
  private val MapsFolder = "languageMaps"
  private val UniversalSuffix = "universal"

  /** The text ids `workbook` names: every `LangMapId(…)` its saved form holds. */
  def usedTextIds(workbook: Workbook): Set[LanguageMapContentId] = {
    def ids(value: ujson.Value): Iterator[LanguageMapContentId] = value match {
      case ujson.Str(text) if text.startsWith("LangMapId(") && text.endsWith(")") =>
        Iterator(LanguageMapContentId(text.stripPrefix("LangMapId(").stripSuffix(")")))
      case ujson.Arr(items) => items.iterator.flatMap(ids)
      case ujson.Obj(fields) => fields.valuesIterator.flatMap(ids)
      case _ => Iterator.empty
    }

    ids(JsonText.parse(JsonText.write(workbook))).toSet
  }

  /** The language-map files of `draft`'s texts that its workbook uses, by file name (`map-de.json`). */
  def mapFiles(draft: WorkbookDraft): Seq[(String, String)] = {
    val used = usedTextIds(draft.workbook)
    val entries = draft.texts.entries.filter(entry => used.contains(entry.contentId))
    entries.groupBy(_.language).toSeq.map { (language, group) =>
      val suffix = language match {
        case LanguageScope.Only(human) => human.localeCode
        case LanguageScope.AllLanguages => UniversalSuffix
      }
      val values = group.groupBy(_.contentId.entryKey).toSeq.sortBy(_._1).map { (key, contents) =>
        val codes = contents.toSeq.map(_.content).collect { case LanguageMapContent.Code(lang, code) => lang.name -> ujson.Str(code) }
        key -> (if codes.nonEmpty then ujson.Obj("code" -> ujson.Obj.from(codes.sortBy(_._1)))
        else LanguageMapContent.writeAuthored(contents.head.content))
      }
      s"map-$suffix.json" -> JsonText.render(ujson.Obj.from(values), indent = 2)
    }.sortBy(_._1)
  }

  /** The archive's files, by path. */
  def files(draft: WorkbookDraft): Seq[(String, String)] =
    (s"${draft.workbook.elementId}$Extension" -> JsonText.write(draft.workbook, indent = 2)) +:
      mapFiles(draft).map((name, text) => s"$MapsFolder/${draft.textGroup}/$name" -> text)

  /** The archive of `draft`; or why its files cannot be one, e.g. a workbook ID that is no safe file name. */
  def write(draft: WorkbookDraft, modified: Instant): Either[ZipArchiveError, Array[Byte]] =
    ZipArchive.write(files(draft).map((path, text) => path -> text.getBytes(UTF_8)), modified)

  /** A draft from an archive's files (path and UTF-8 text): the `.evaworkbook` file and the maps of the workbook's title group.
    * Maps of other groups are not the workbook's texts and are left out.
    */
  def read(files: Seq[(String, String)]): Either[String, WorkbookDraft] =
    files.find((path, _) => path.endsWith(Extension)).toRight(s"The archive holds no $Extension file.").flatMap { (path, text) =>
      scala.util.Try(JsonText.read[Workbook](text)).toEither.left.map(error => s"$path cannot be read: ${error.getMessage}")
    }.map { workbook =>
      val pattern = s"(?:.*/)?$MapsFolder/([^/]+)/map-([a-z]+)\\.json".r
      // Ids ignore case; the folder keeps the group's spelling (`loopsIntro`).
      val group = files.collectFirst { case (pattern(folder, _), _) if folder.equalsIgnoreCase(workbook.metadata.workbookTitle.languageMapId) => folder }
        .getOrElse(workbook.metadata.workbookTitle.languageMapId)
      val entries = files.flatMap {
        case (pattern(folder, suffix), text) if folder.equalsIgnoreCase(group) =>
          val scope = if suffix == UniversalSuffix then Some(LanguageScope.AllLanguages)
          else humanLanguages.find(_.localeCode == suffix).map(LanguageScope.Only(_))
          scope.toSeq.flatMap(language => JsonText.parse(text).obj.toSeq.flatMap((key, value) =>
            LanguageMapContent.readAuthored(value).map(LanguageMapEntry(LanguageMapContentId(group, key), language, _))))
        case _ => Nil
      }
      WorkbookDraft(workbook, ParsedTriples(entries.toSet), group)
    }

  /** A draft from a downloaded archive, or from a bare `.evaworkbook` file. */
  def read(bytes: Array[Byte])(using ExecutionContext): Future[Either[String, WorkbookDraft]] =
    if bytes.length >= 2 && bytes(0) == 'P' && bytes(1) == 'K' then
      Future.fromTry(ZipArchive.entries(bytes, ZipArchive.Limits.Projects).toTry).flatMap(entries =>
          Future.sequence(entries.map(entry => ZipArchive.content(entry).map(content => entry.path -> new String(content, UTF_8)))))
        .map(read).recover { case error => Left(s"The archive cannot be read: ${error.getMessage}") }
    else Future.successful(read(Seq(s"workbook$Extension" -> new String(bytes, UTF_8))))
}
