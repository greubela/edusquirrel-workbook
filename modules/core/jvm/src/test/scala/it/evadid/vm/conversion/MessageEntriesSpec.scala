package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.MapTexts
import it.evadid.vm.conversion.layer.Messages

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** Every text core names has an English entry in the language maps
  * ([messages](../../../../../../../../../docs/architecture/messages.md#translations)). Entries are named literally where they arise,
  * so that the sources show them: `Messages("Key", …)`, the ids of steps, patterns and behavior differences, the keys of
  * the built-ins' meanings and the Snap blocks of timed speech; the reasons of unsupported code are an enum. Steps and
  * patterns of the pipelines are also checked as reported ([[PipelineOverviewSpec]]).
  */
class MessageEntriesSpec extends munit.FunSuite {
  private val sources: Seq[(Path, String)] = {
    val root = Path.of(sys.props("user.dir"), "modules", "core", "shared", "src", "main", "scala")
    Files.walk(root).iterator.asScala.filter(_.toString.endsWith(".scala")).map(file => file -> Files.readString(file)).toSeq
  }

  private def found(pattern: String): Seq[String] =
    sources.flatMap((_, text) => pattern.r.findAllMatchIn(text).map(_.group(1))).distinct

  private def missing(keys: Seq[String]): Seq[String] =
    keys.filter(key => MapTexts.missing(Messages(key)).nonEmpty)

  test("the entries core names literally have an English text") {
    val named = found("""Messages\("([A-Za-z][\w-]*)"""")
    assert(named.size > 50, named)
    assertEquals(missing(named), Nil)
  }

  test("each step, pattern and behavior difference named by its id has an English text") {
    val steps = found("""PipelineStepInfo\("([\w-]+)"""") ++ found("""Messages\.step\("([\w-]+)"""") ++
      found("""(?<![\w.])step(?:\[[^\]]*\])?\("([\w-]+)"""")
    val patterns = found("""PatternInfo\("([\w-]+)"""") ++ found("""Messages\.pattern\("([\w-]+)"""")
    val differences = found("""BehaviorDifference\("([\w-]+)"""") ++ found("""Messages\.difference\("([\w-]+)"""")
    assert(steps.nonEmpty && patterns.nonEmpty && differences.nonEmpty)
    assertEquals(missing(steps.map("Step-" + _) ++ patterns.map("Pattern-" + _) ++ differences.map("Difference-" + _)), Nil)
  }

  test("the built-ins' meanings, the Snap blocks and the reasons of unsupported code have English texts") {
    val meanings = found("""at\(T\.\w+, "(\w+)"\)""")
    assert(meanings.size > 10, meanings)
    val blocks = found("""untimed = Map\(([^)]*)\)""").flatMap(""""(\w+)"""".r.findAllMatchIn(_).map(_.group(1)))
    assertEquals(blocks.size, 4)
    assertEquals(missing(meanings.map("Intrinsic-" + _) ++ blocks.map("SnapBlock-" + _)), Nil)
    val enumSource = sources.collectFirst { case (file, text) if file.endsWith("diagnostics/UnsupportedReason.scala") => text }.get
    val cases = """(?m)^\s+case ([A-Z]\w*)""".r.findAllMatchIn(enumSource).map(_.group(1)).toSeq
    assert(cases.size > 100, cases)
    assertEquals(missing(cases.map("Reason" + _)), Nil)
  }
}
