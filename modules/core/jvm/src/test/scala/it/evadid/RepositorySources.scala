package it.evadid

import munit.Assertions.fail

import java.io.File
import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters.*

/** The repository's main Scala sources, of every module, for specs that check rules over the code base as text
  * (`JsonTextUsageSpec`, `PackageDirectionSpec`).
  */
object RepositorySources {
  /** The repository root: the first directory above the working directory that holds `modules/core`. */
  lazy val root: Path = Iterator.iterate(Paths.get("").toAbsolutePath)(_.getParent).takeWhile(_ != null)
    .find(dir => Files.isDirectory(dir.resolve("modules/core"))).getOrElse(fail("no repository root above the working directory"))

  /** Every `.scala` file below a `main` source directory of `modules`. */
  def main: Seq[Path] = Files.walk(root.resolve("modules")).iterator().asScala.toSeq
    .filter(path => path.toString.endsWith(".scala") && path.toString.contains(s"${File.separator}main${File.separator}"))

  /** Whether `line` is a comment line: Scaladoc, block or line comment. */
  def comment(line: String): Boolean = {
    val trimmed = line.trim
    trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("//")
  }

  /** Where `line` of `path` stands, as a spec reports it: the relative path and the line number, counted from 1. */
  def at(path: Path, index: Int, line: String): String = s"${root.relativize(path)}:${index + 1}: ${line.trim}"
}
