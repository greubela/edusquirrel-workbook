package it.evadid.vm.conversion.turtlestitchexpression

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.expressionpython.ExpressionToPython
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import munit.FunSuite

class TurtleStitchInputValidationSpec extends FunSuite {
  private def project(blocks: String, definitions: String = "") =
    s"""<project><scenes select="1"><scene><blocks>$definitions</blocks><stage><sprites select="1"><sprite><scripts><script><block s="receiveGo"/>$blocks</script></scripts></sprite></sprites></stage></scene></scenes></project>"""
  private def parse(xml: String) = TurtleStitchToBeExpressionParser.parseProjectWithLayout(
    SourceParsing.parse(xml, SourceLanguage.Snap).project.toTry.get).expression
  private def python(blocks: String, definitions: String = ""): String = ExpressionToPython.printedPython(parse(project(blocks, definitions)))
  private def definition(body: String, inputs: String = "") =
    s"""<block-definition s="draw" type="command"><inputs>$inputs</inputs><script>$body</script></block-definition>"""

  test("unsupported Snap stop and math choices fail with their contextual explanation") {
    val cases = Seq(
      """<block s="doStopThis"><l>all</l></block>""" -> "stop this block",
      """<block s="reportMonadic"><l>sin</l><l>30</l></block>""" -> "only 'sqrt of'",
      """<block s="reportMonadic"/>""" -> "chosen function",
      """<block s="doDeclareVariables"><list><l>local</l></list></block>""" -> "start of a custom block")
    cases.foreach { (block, message) =>
      val error = intercept[ProgrammingConversionException](parse(project(block)))
      assert(error.getMessage.contains(message), error.getMessage)
    }
    assert(python("""<block s="doStopThis"><l>this block</l></block>""").contains("return"))
    // Pick random with whole-number bounds is the shared randint.
    assert(python("""<block s="forward"><block s="reportRandom"><l>1</l><l>6</l></block></block>""").contains("randint(1, 6)"))
  }

  test("local variable declarations reject missing, duplicate and ambiguous names") {
    val cases = Seq(
      """<block s="doDeclareVariables"><list><l/></list></block>""" -> "literal name",
      """<block s="doDeclareVariables"><l>x</l></block>""" -> "literal name",
      """<block s="doDeclareVariables"><list><l>x</l><l>x</l></list></block>""" -> "more than once",
      """<block s="doDeclareVariables"><list><l>not a name</l></list></block>""" -> "unambiguously")
    cases.foreach { (declaration, message) =>
      val error = intercept[ProgrammingConversionException](parse(project("", definition(declaration))))
      assert(error.getMessage.contains(message), error.getMessage)
    }
  }

  test("timed speech ignores bubble duration while retaining the spoken text") {
    val code = python("""<block s="doSayFor"><l>Hello</l><l>5</l></block><block s="doThinkFor"><l>World</l><l>9</l></block>""")
    assert(code.contains("Hello") && code.contains("World"), code)
    assert(!code.contains("5") && !code.contains("9"), code)
  }

  test("assignments accept reporter variable names and nested lists without treating text as identifiers") {
    val code = python("""<block s="doSetVar"><block s="reportGetVar"><l>message</l></block><list><list><l>hello</l></list></list></block>""")
    assert(code.contains("message"), code)
    assert(code.contains("\"hello\""), code)
  }
}
