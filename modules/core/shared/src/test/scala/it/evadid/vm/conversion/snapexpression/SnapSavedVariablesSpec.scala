package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.conversion.snapcode.{SnapTestReading, SourceParsing}
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.types.BeDataValueLiteral
import munit.FunSuite

class SnapSavedVariablesSpec extends FunSuite {
  private def read(project: TurtleStitchProgramModel.Project) =
    SnapTestReading.read(project)

  private def project(variables: String, commands: String = "") =
    SourceParsing.snap(s"""<project><scenes select="1"><scene><variables>$variables</variables><stage><sprites select="1"><sprite><scripts><script><block s="receiveGo"/>$commands</script></scripts></sprite></sprites></stage></scene></scenes></project>""").project.toTry.get

  test("saved scalar variables initialize startup with typed literals and defaults") {
    val variables = """<variable name="yes"><bool>true</bool></variable><variable name="no"><bool>false</bool></variable><variable name="number"><l>2.5</l></variable><variable name="text"><l>hello</l></variable><variable name="empty"/>"""
    val converted = read(project(variables)).expression
    // Each saved value declares its variable; one saved without a value starts at 0, as in Snap.
    val assignments = converted.subtree.collect {
      case BeDefineVariable(name, _, Some(BeUseValue(BeDataValueLiteral(value), _)), _) => name.universalInterpretation() -> value
    }.toMap
    assertEquals(assignments, Map("yes" -> "True", "no" -> "False", "number" -> "2.5", "text" -> "\"hello\"", "empty" -> "0"))
  }

  test("an explicit startup assignment supersedes the saved variable initializer once") {
    val converted = read(project("""<variable name="value"><l>1</l></variable>""",
      """<block s="doSetVar"><l>value</l><l>9</l></block>""")).expression
    val assigned = converted.subtree.collect {
      case BeAssignVariable(_, value) => value
      case BeDefineVariable(_, _, Some(value), _) => value
    }
    assertEquals(assigned.toList, List[BeExpression](BeUseValue(BeDataValueLiteral("9"), None)))
  }

  test("unsupported saved values fail with the variable name rather than replacing the value") {
    val error = intercept[ProgrammingConversionException] {
      read(project("""<variable name="items"><list><l>1</l></list></variable>"""))
    }
    assert(error.getMessage.contains("items"), error.getMessage)
    assert(error.getMessage.contains("saved value"), error.getMessage)
  }
}
