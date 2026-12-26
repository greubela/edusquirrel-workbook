package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.MapTexts.english
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.conversion.project.SourceKind

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.snapcode.SnapModelToXml.*
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured, SnapStateMetaInformation}
import munit.FunSuite

class SnapSourceSpec extends FunSuite {
  private val xml = """<project><scripts><script x="10" y="20"><block s="receiveGo"/><block s="forward"><l>25</l></block></script></scripts></project>"""

  test("lexical inspection retains every character of incomplete and invalid XML") {
    Seq("", "not XML", "<", "<project", "<project name='unfinished>", "<!-- open", "<![CDATA[open",
      "<?open", "<!DOCTYPE project [", "<project></wrong>").foreach { text =>
      val source = SourceParsing.snap(text)
      val tokens = source.structured.tokens
      assertEquals(tokens.map(token => text.substring(token.start, token.end)).mkString, text)
      assertEquals(tokens.map(_.start), (0 +: tokens.map(_.end)).dropRight(1))
      assert(source.syntax.isLeft)
      assertEquals(source.structured.source, text, "syntax failure must not replace the lexical stage")
    }
    val unfinished = SourceParsing.snap("<project name='unfinished>").structured
    assert(!unfinished.tokens.last.closed)
  }

  test("quoted delimiters, comments, CDATA and DTDs keep their spelling without resolving entities") {
    val text = """<?xml version='1.0'?><!DOCTYPE project SYSTEM "https://invalid.example/no-fetch"><project name = 'a&gt;b'><notes><![CDATA[<raw>]]><!-- > --></notes><extension value=">"/></project >"""
    val internal = """<!DOCTYPE project [<!ENTITY marker "] and > and [">]><project/>"""
    for value <- Seq(text, internal) do {
      val source = SourceParsing.snap(value)
      assert(source.structured.tokens.forall(_.closed))
      assertEquals(source.syntax.toOption.get.toXml, value)
      assert(source.structured.tokens.exists(_.kind == SnapSourceStructured.Kind.Declaration))
    }
  }

  test("later validation rejects duplicate attributes, invalid entities and mismatched tags at their position") {
    Seq(
      "<project a='1' a='2'/>" -> ("one attribute named a", 20),
      "<project>\n&#x110000;</project>" -> ("a valid character reference", 10),
      "<project>\n</other>" -> ("closing tag </project>", 10),
      "<project>\n  <a b='<'/></project>" -> ("closing ' of the attribute value", 18)
    ).foreach { case (text, (expected, offset)) =>
      val source = SourceParsing.snap(text)
      assert(source.structured.tokens.nonEmpty)
      val failure = source.syntax.swap.toOption.get
      assert(failure.message.contains(expected), clue = (text, failure))
      assertEquals(failure.offset, offset, clue = (text, failure))
      assertEquals(failure.line, SourceLines(text).line(offset))
    }
  }

  test("unreadable XML fails every later step with a located conversion error, empty text is an empty project") {
    val source = SourceParsing.snap("<project>\n<scenes>")
    assertEquals(source.syntax.swap.toOption.map(_.line), Some(2))
    assert(source.project.isLeft && source.unsupportedSelectors.isLeft)
    assert(source.project.swap.toOption.exists(_.english.contains("line 2")), source.project)
    val state = ProgrammingStateConverter.readState("<project>\n<scenes>", SnapLanguage)
    val module = ProgrammingStateConverter.convert(ProgrammingStateConverter.readText("<project>\n<scenes>", SourceKind.SnapProject), SnapLanguage, Set.empty)
    for result <- Seq(state, module) do {
      assertEquals(result.stepDiagnostics.lastOption.map(_.step.id.value), Some("snap-state"))
      assert(result.failure.exists(failure => failure.kind == DiagnosticKind.Unreadable && failure.english.contains("line 2")), result.failure)
    }
    assertEquals(SourceParsing.snap("").unsupportedSelectors, Right(Nil))
  }

  test("all consumers reuse the same source and completed stages") {
    val source = SourceParsing.snap(xml)
    assert(source eq SourceParsing.snap(xml))
    assert(source.syntax eq source.syntax)
    assert(source.project eq source.project)
    val state = ProgrammingState.fromRaw(xml, SnapLanguage)
    assert(state.toBeExpression eq ProgrammingState.fromRaw(xml, SnapLanguage).toBeExpression)
  }

  test("copied block sequences become one script without altering the source document") {
    val text = """<block s="forward"><l>10</l></block><block s="turn"><l>90</l></block>"""
    val source = SourceParsing.snap(text)
    assert(source.syntax.isLeft, "a document still requires one root")
    assertEquals(source.project.map(_.allBlocks.size), Right(2))
    assertEquals(source.structured.source, text)
  }

  test("large embedded assets stay with their source owner rather than the global cache") {
    val text = "<project><thumbnail>" + "x" * (512 * 1024) + "</thumbnail></project>"
    val first = SourceParsing.snap(text)
    assert(!(first eq SourceParsing.snap(text)))
    assert(first.syntax eq first.syntax)
    assertEquals(first.syntax.toOption.get.toXml, text)
  }

  test("raw Snap and typed documents keep the same behavior through both text languages") {
    val raw = ProgrammingState.fromRaw(xml, SnapLanguage, KnownDependencies.libraries)
    val model = ProgrammingStateSnapStructured(SourceParsing.snap(xml).syntax.toOption.get, SnapStateMetaInformation(KnownDependencies.libraries))
    val expected = raw.toBeExpression.turtleCommandExecutionInfo.completedCommands
    assertEquals(expected.map(_.args.head), List(25.0))
    assertEquals(model.toBeExpression.turtleCommandExecutionInfo.completedCommands, expected)
    for state <- Seq(raw, model); language <- Seq(Java, Python) do {
      val converted = ProgrammingStateConverter.convertToLanguage(state, language).toOption.get
      val restored = converted.toSnapStructured.toBeExpression
      assertEquals(restored.turtleCommandExecutionInfo.completedCommands, expected)
    }
  }
}
