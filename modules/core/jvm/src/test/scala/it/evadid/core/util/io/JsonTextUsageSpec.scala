package it.evadid.core.util.io

import munit.FunSuite

import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters.*
import java.io.File

/** Main code reads and writes JSON with upickle only through [[JsonText]], so that the browser uses its own JSON
  * everywhere (see there): a direct call of upickle's `read` or `write`, or of `ujson.read` or `ujson.write`, fails
  * here, with its file and line.
  */
class JsonTextUsageSpec extends FunSuite {
  private val root: Path = Iterator.iterate(Paths.get("").toAbsolutePath)(_.getParent).takeWhile(_ != null)
    .find(dir => Files.isDirectory(dir.resolve("modules/core"))).getOrElse(fail("no repository root above the working directory"))

  private val upickleImport = "(?m)^\\s*import upickle\\.default\\.(\\*|\\{[^}]*\\b(read|write|\\*)\\b[^}]*\\}|read\\b|write\\b)".r
  private val qualified = "\\b(upickle\\.default|ujson)\\.(read|write)\\b".r
  private val bare = "(^|[^.\\w$])(read|write)(\\[[^(]*\\])?\\s*\\(".r

  private def mainSources: Seq[Path] = Files.walk(root.resolve("modules")).iterator().asScala.toSeq
    .filter(path => path.toString.endsWith(".scala") && path.toString.contains(s"${File.separator}main${File.separator}"))
    .filterNot(_.getFileName.toString == "JsonText.scala")

  test("main code reads and writes JSON text with upickle and ujson only through JsonText") {
    val sources = mainSources
    assert(sources.size > 100, s"found only ${sources.size} main sources under $root")
    val direct = sources.flatMap { path =>
      val text = Files.readString(path)
      val importsUpickle = upickleImport.findFirstIn(text).nonEmpty
      text.linesIterator.zipWithIndex.collect {
        case (line, index) if !line.trim.startsWith("def ") && !line.trim.startsWith("import ") && !line.trim.startsWith("*") && !line.trim.startsWith("/*") &&
          !line.trim.startsWith("//") && (qualified.findFirstIn(line).nonEmpty || importsUpickle && bare.findFirstIn(line).nonEmpty) =>
          s"${root.relativize(path)}:${index + 1}: ${line.trim}"
      }
    }
    assert(direct.isEmpty, direct.mkString("Use JsonText.read/write/parse/render instead of upickle's or ujson's:\n", "\n", ""))
  }
}
