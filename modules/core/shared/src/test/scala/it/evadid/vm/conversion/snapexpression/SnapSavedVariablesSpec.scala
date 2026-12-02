package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.types.BeDataValueLiteral
import munit.FunSuite

class SnapSavedVariablesSpec extends FunSuite {
  private def read(project: it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.Project) =
    ControllerPipelines.outcome(ControllerPipelines.snapLowering.andThen(ControllerPipelines.snapFromNeutral(ProgrammingEnvironment.all))(project)).toTry.get

  private def project(variables: String, commands: String = "") =
    SourceParsing.parse(s"""<project><scenes select="1"><scene><variables>$variables</variables><stage><sprites select="1"><sprite><scripts><script><block s="receiveGo"/>$commands</script></scripts></sprite></sprites></stage></scene></scenes></project>""",
      SourceLanguage.Snap).project.toTry.get

  test("saved scalar variables initialize startup with typed literals and defaults") {
    val variables = """<variable name="yes"><bool>true</bool></variable><variable name="no"><bool>false</bool></variable><variable name="number"><l>2.5</l></variable><variable name="text"><l>hello</l></variable><variable name="empty"/>"""
    val converted = read(project(variables)).expression
    val assignments = converted.subtree.collect {
      case BeAssignVariable(target, BeUseValue(BeDataValueLiteral(value), _)) => target.name.universalInterpretation() -> value
    }.toMap
    assertEquals(assignments, Map("yes" -> "True", "no" -> "False", "number" -> "2.5", "text" -> "\"hello\"", "empty" -> "0.0"))
  }

  test("an explicit startup assignment supersedes the saved variable initializer once") {
    val converted = read(project("""<variable name="value"><l>1</l></variable>""",
      """<block s="doSetVar"><l>value</l><l>9</l></block>""")).expression
    val assigned = converted.subtree.collect { case value: BeAssignVariable => value }
    assertEquals(assigned.size, 1)
    assertEquals(assigned.head.value, BeUseValue(BeDataValueLiteral("9.0"), None))
  }

  test("unsupported saved values fail with the variable name rather than replacing the value") {
    val error = intercept[ProgrammingConversionException] {
      read(project("""<variable name="items"><list><l>1</l></list></variable>"""))
    }
    assert(error.getMessage.contains("items"), error.getMessage)
    assert(error.getMessage.contains("saved value"), error.getMessage)
  }
}
