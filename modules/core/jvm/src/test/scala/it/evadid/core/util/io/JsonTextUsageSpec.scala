package it.evadid.core.util.io

import it.evadid.RepositorySources
import munit.FunSuite

import java.nio.file.{Files, Path}

/** Main code reads and writes JSON with upickle only through [[JsonText]], so that the browser uses its own JSON
  * everywhere (see there): a direct call of upickle's `read` or `write`, or of `ujson.read` or `ujson.write`, fails
  * here, with its file and line.
  */
class JsonTextUsageSpec extends FunSuite {
  private val upickleImport = "(?m)^\\s*import upickle\\.default\\.(\\*|\\{[^}]*\\b(read|write|\\*)\\b[^}]*\\}|read\\b|write\\b)".r
  private val qualified = "\\b(upickle\\.default|ujson)\\.(read|write)\\b".r
  private val bare = "(^|[^.\\w$])(read|write)(\\[[^(]*\\])?\\s*\\(".r

  private def mainSources: Seq[Path] = RepositorySources.main.filterNot(_.getFileName.toString == "JsonText.scala")

  test("main code reads and writes JSON text with upickle and ujson only through JsonText") {
    val sources = mainSources
    assert(sources.size > 100, s"found only ${sources.size} main sources under ${RepositorySources.root}")
    val direct = sources.flatMap { path =>
      val text = Files.readString(path)
      val importsUpickle = upickleImport.findFirstIn(text).nonEmpty
      text.linesIterator.zipWithIndex.collect {
        case (line, index) if !line.trim.startsWith("def ") && !line.trim.startsWith("import ") && !RepositorySources.comment(line) &&
          (qualified.findFirstIn(line).nonEmpty || importsUpickle && bare.findFirstIn(line).nonEmpty) =>
          RepositorySources.at(path, index, line)
      }
    }
    assert(direct.isEmpty, direct.mkString("Use JsonText.read/write/parse/render instead of upickle's or ujson's:\n", "\n", ""))
  }
}
