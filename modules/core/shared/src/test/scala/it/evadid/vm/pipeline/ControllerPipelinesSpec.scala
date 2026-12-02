package it.evadid.vm.pipeline

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import munit.FunSuite

class ControllerPipelinesSpec extends FunSuite {
  private val java = "class Main {\n    public static void main(String[] args) {\n        int i = 0;\n        while (i < 2) {\n            Turtle.forward(Math.pow(2, i));\n" +
    "            i++;\n        }\n    }\n}"

  test("raw Java reaches the shared tree through the composed steps, each named for its warnings") {
    val route = ControllerPipelines.javaToNeutral.andThen(ControllerPipelines.javaFromNeutral(ProgrammingEnvironment.all))
    assertEquals(route.steps.map(_.id.value), Vector("java-syntax", "java-move-main-methods-to-global-code", "java-expand-compound-assignments", "java-expand-increments",
      "java-text-comparisons-to-operators", "java-adjust-unsupported", "java-lowering", "intrinsics-read-java",
      "names-unify-dictionary-spellings", "neutral-while-to-counting-for", "java-binding"))
    val (state, _) = ControllerPipelines.outcome(route(java)).fold(error => throw error, identity)
    assertEquals(state.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(1.0, 2.0))
  }

  test("a step's conversion failure keeps its kind, position and step") {
    // Readable code never fails a reading (its parts without a shared form are unsupported); a failing step still reports so.
    val failingStep = Pipeline.syncFromFunction[String, String](PipelineStepInfo("failing-step", "Fail", "Scheitern"))(_ =>
      throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported("No shared form.", line = Some(3)))
    val failing = ControllerPipelines.pythonLibraryCode.andThen(failingStep)("print(1)")
    val error = ControllerPipelines.outcome(failing).swap.toOption.get
    assertEquals(error.error.line, Some(3))
    assertEquals(error.error.kind, it.evadid.vm.code.errors.ProgrammingConversionKind.UnsupportedConstruct)
    assertEquals(failing.asInstanceOf[PipelineResult.Failed].step.value, "failing-step")
  }

  test("every reading of a text is a pipeline step: tokens, structure, syntax and Snap's document") {
    assertEquals(ControllerPipelines.javaStructure.steps.map(_.id.value), Vector("java-tokens", "java-structure"))
    assertEquals(ControllerPipelines.pythonStructure.steps.map(_.id.value), Vector("python-tokens", "python-structure"))
    val source = it.evadid.vm.parsing.source.SourceParsing.parse(java, it.evadid.vm.parsing.source.SourceParsing.SourceLanguage.Java)
    assertEquals(source.structured.classes.map(_.name), Vector("Main"))
    // The calls a text makes are read from the same cached tokens as its structure.
    assert(ControllerPipelines.javaTokens(java).toOption.get eq ControllerPipelines.javaTokens(java).toOption.get)
    assert(it.evadid.vm.parsing.source.SourceCalls.of(java, python = false).exists(_.path == Seq("Turtle", "forward")))
    val snap = it.evadid.vm.parsing.source.SourceParsing.parse("<project name=\"p\"></project>",
      it.evadid.vm.parsing.source.SourceParsing.SourceLanguage.Snap)
    assert(snap.syntax.isRight, snap.syntax.toString)
  }
}
