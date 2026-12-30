package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource
import it.evadid.core.datastructures.language.serialization.abstractions.LanguageMapEntry
import it.evadid.vm.blocks.BlockKeywords
import munit.FunSuite

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.util.Try

/** Every published language map must be readable: authors see their mistakes here rather than as missing text. */
class AuthoredLanguageMapsSpec extends FunSuite {
  private val root = Path.of(sys.props("user.dir"), "resources", "languageMaps", "eva")

  private lazy val files: Seq[Path] =
    Files.walk(root).iterator.asScala.filter(_.getFileName.toString.matches("map-.*\\.json")).toSeq.sorted

  /** The human language of a map file, as the site reads it. */
  private def scopeOf(file: Path): LanguageScope[AppLanguage.HumanLanguage] =
    LanguageMapInputSource.languageByEvaFileSuffix(file.getFileName.toString.stripPrefix("map-").stripSuffix(".json"))

  test("published language maps exist") {
    assert(files.nonEmpty, s"no language maps below $root")
  }

  test("every value of every published language map is valid authored content") {
    val problems = files.flatMap { file =>
      Try(ujson.read(Files.readString(file)).obj.toSeq).fold(
        error => Seq(s"${root.relativize(file)}: ${error.getMessage}"),
        _.flatMap((key, value) => Try(LanguageMapEntry.authored(LanguageMapContentId(file.getParent.getFileName.toString, key), scopeOf(file), value)).failed.toOption
          .map(error => s"${root.relativize(file)} '$key': ${error.getMessage}")))
    }
    assert(problems.isEmpty, problems.mkString("\n"))
  }

  test("every human language has every block keyword, with as many value places as in English") {
    def keywords(language: AppLanguage.HumanLanguage): Map[String, String] = {
      val file = root.resolve(BlockKeywords.languageMapId).resolve(s"map-${language.localeCode}.json")
      if Files.exists(file) then ujson.read(Files.readString(file)).obj.toMap.map((key, value) => key.toLowerCase -> value.str)
      else Map.empty
    }

    val english = keywords(AppLanguage.English)
    val problems = for {
      language <- AppLanguage.humanLanguages
      keyword <- BlockKeywords.Keyword.values.toSeq
      key = keyword.id.entryKey
      problem <- keywords(language).get(key) match {
        case None => Some(s"$language lacks $key")
        case Some(template) if english.get(key).exists(LanguageMapContent.places(_) != LanguageMapContent.places(template)) => Some(s"$language: '$template' has other value places")
        case _ => None
      }
    } yield problem
    assert(problems.isEmpty, problems.mkString("\n"))
  }

  test("every template has English's number of value places in every language, and no text names its values") {
    // Each variant per programming language is a text of its own.
    def texts(file: Path): Map[(String, LanguageScope[AppLanguage.ProgrammingLanguage]), LanguageMapContent.Text] =
      ujson.read(Files.readString(file)).obj.toMap.flatMap((key, value) =>
        LanguageMapContent.readAuthored(value).collect { case LanguageMap.Entry(scope, text: LanguageMapContent.Text) => (key, scope) -> text })

    val problems = files.groupBy(_.getParent).toSeq.flatMap { (group, maps) =>
      val english = maps.find(_.getFileName.toString == "map-en.json").map(texts).getOrElse(Map.empty)
      maps.flatMap(file => texts(file).toSeq.flatMap { (key, text) =>
        val at = s"${root.relativize(file)} '${key._1}' (${key._2})"
        Option.when("\\{\\w+\\}".r.findFirstIn(text.text).nonEmpty)(s"$at: values go into places (_), not {names}") ++
          english.get(key).filter(other => other.format == LanguageMapContent.TextFormat.Template &&
              LanguageMapContent.places(other.text) != (if text.format == LanguageMapContent.TextFormat.Template then LanguageMapContent.places(text.text) else 0))
            .map(_ => s"$at: other value places than English")
      })
    }
    assert(problems.isEmpty, problems.mkString("\n"))
  }
}
