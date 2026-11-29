package it.evadid.core.datastructures.language

import munit.FunSuite

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.util.Try

/** Every published language map must be readable: authors see their mistakes here rather than as missing text. */
class AuthoredLanguageMapsSpec extends FunSuite {
  private val root = Path.of(sys.props("user.dir"), "resources", "languageMaps", "eva")

  private lazy val files: Seq[Path] =
    Files.walk(root).iterator.asScala.filter(_.getFileName.toString.matches("map-.*\\.json")).toSeq.sorted

  test("published language maps exist") {
    assert(files.nonEmpty, s"no language maps below $root")
  }

  test("every value of every published language map is valid authored content") {
    val problems = files.flatMap { file =>
      Try(ujson.read(Files.readString(file)).obj.toSeq).fold(
        error => Seq(s"${root.relativize(file)}: ${error.getMessage}"),
        _.flatMap((key, value) => Try(LanguageMapContent.readAuthored(value)).failed.toOption
          .map(error => s"${root.relativize(file)} '$key': ${error.getMessage}")))
    }
    assert(problems.isEmpty, problems.mkString("\n"))
  }
}
