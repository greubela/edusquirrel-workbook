package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.*
import it.evadid.vm.pipeline.{ControllerPipelines, PipelineResult}
import it.evadid.vm.pipeline.layer.Phase
import it.evadid.workbook.interactions.programming.state.ProgrammingStateSnapScalaModel
import munit.FunSuite
import scala.compiletime.testing.typeCheckErrors

class SnapPhasesSpec extends FunSuite {
  private def source(block: String) = ProgrammingStateSnapScalaModel.fromRaw(
    s"""<script><block s="receiveGo"/>$block</script>""")

  test("syntax and normalization retain unsupported native blocks; adjustment owns the rejection") {
    val state = source("<block s=\"hide\"/>")
    val parsed = ControllerPipelines.snapSyntax((state.model, state.metaInformation)).toOption.get
    val normalized = ControllerPipelines.snapNormalize(parsed).toOption.get
    assertEquals(normalized.project, parsed.project)
    assert(parsed.project.allBlocks.exists { case PrimitiveBlock(Some("hide"), _, _, _) => true; case _ => false })
    ControllerPipelines.snapAdjust(normalized) match {
      case PipelineResult.Failed(step, error, _) =>
        assertEquals(step.value, "snap-adjust-unsupported")
        assert(error.toConversionException.getMessage.contains("hide"))
      case other => fail(s"Expected support failure, got $other")
    }
  }

  test("malformed supported reporters fail during adjustment instead of throwing in lowering") {
    for block <- Seq("<block s=\"reportLetter\"><l>1</l></block>",
      "<block s=\"reportMonadic\"><l>sin</l><l>2</l></block>",
      "<block s=\"reportRandom\"><list><l>1</l><l>2</l></list></block>",
      "<block s=\"reportListAttribute\"><l>rank</l><list/></block>") do {
      ControllerPipelines.snapReading(ProgrammingEnvironment.all)((source(block).model, source(block).metaInformation)) match {
        case PipelineResult.Failed(step, _, _) => assertEquals(step.value, "snap-adjust-unsupported")
        case other => fail(s"Expected adjustment failure, got $other")
      }
    }
  }

  test("attribute and monadic menu names retain their whitespace-tolerant reading") {
    for block <- Seq("<block s=\"reportMonadic\"><l> sqrt </l><l>4</l></block>",
      "<block s=\"reportTextAttribute\"><l> length </l><l>text</l></block>",
      "<block s=\"reportListAttribute\"><l> length </l><list><l>1</l></list></block>") do {
      val state = source(block)
      val read = ControllerPipelines.snapSyntax((state.model, state.metaInformation)).toOption.get
      assert(ControllerPipelines.snapNormalize.andThen(ControllerPipelines.snapAdjust)(read).toOption.nonEmpty)
    }
  }

  test("a command in a value slot is rejected by adjustment") {
    val state = source("<block s=\"forward\"><block s=\"doSetVar\"><l>x</l><l>1</l></block></block>")
    ControllerPipelines.snapReading(ProgrammingEnvironment.all)((state.model, state.metaInformation)) match {
      case PipelineResult.Failed(step, _, _) => assertEquals(step.value, "snap-adjust-unsupported")
      case other => fail(s"Expected adjustment failure, got $other")
    }
  }

  test("frontend order is checked by the types") {
    assert(typeCheckErrors("""it.evadid.vm.pipeline.ControllerPipelines.snapLowering(
      it.evadid.vm.pipeline.snapcode.SnapProgram.fromProject(it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.Project()))""").nonEmpty)
    assert(typeCheckErrors("""it.evadid.vm.pipeline.ControllerPipelines.snapAdjust(
      it.evadid.vm.pipeline.snapcode.SnapProgram.fromProject(it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.Project()))""").nonEmpty)
  }

  test("the reading route lists every frontend phase once") {
    assertEquals(ControllerPipelines.snapReading(ProgrammingEnvironment.all).steps.map(_.id.value).take(4),
      Vector("snap-syntax", "snap-normalize", "snap-adjust-unsupported", "snap-lowering"))
  }

  test("local type constraints belong to binding, after lowering has inferred types") {
    val java = it.evadid.workbook.interactions.programming.state.ProgrammingState.fromRaw(
      "class Main { static void main(String[] args) { draw(); } static void draw() { int remaining = 2; Turtle.forward(remaining); } }",
      it.evadid.core.datastructures.language.AppLanguage.Java)
    val edited = java.toSnapXml.replace("<l>remaining</l><l>2</l>", "<l>remaining</l><l>1.5</l>")
    val state = ProgrammingStateSnapScalaModel.fromRaw(edited)
    ControllerPipelines.snapReading(ProgrammingEnvironment.all)((state.model, state.metaInformation)) match {
      case PipelineResult.Failed(step, error, _) =>
        assertEquals(step.value, "snap-binding")
        assert(error.toConversionException.getMessage.contains("whole-number value"))
      case other => fail(s"Expected binding type failure, got $other")
    }
  }
}
