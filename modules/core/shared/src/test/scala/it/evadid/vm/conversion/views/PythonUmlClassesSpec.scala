package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.conversion.SourceSteps
import it.evadid.vm.conversion.layer.PipelineStepId
import munit.FunSuite

class PythonUmlClassesSpec extends FunSuite {
  private def read(code: String) = SourceSteps.pythonUmlDiagram(code).toOption.getOrElse(fail("not read"))

  test("classes: attributes from the class body and __init__, static methods, underscores, base classes, forward references") {
    val uml = read(
      """class Shape:
        |    count: int = 0
        |
        |    def __init__(self, size: float):
        |        self.size = size
        |        self._area = 0
        |
        |    @staticmethod
        |    def make() -> "Shape":
        |        return Shape(1)
        |
        |class Square(Shape):
        |    pass
        |""".stripMargin)
    val shape = uml.classes.classes.find(_.name == "Shape").getOrElse(fail(uml.toString))
    assertEquals(shape.attributes.map(member => member.label -> member.isStatic), Seq("+count: int" -> true, "+size" -> false, "#_area" -> false))
    assertEquals(shape.functions.map(member => member.label -> member.isStatic),
      Seq("+__init__(size: float)" -> false, "+make(): Shape" -> true))
    assertEquals(uml.classes.relations, Seq(UmlRelation("Square", "Shape", UmlRelation.Kind.Inheritance)))
  }

  test("module code: functions and variables, all static; the step reuses the cached reading") {
    val uml = read("limit: int = 3\n\ndef helper(x: int) -> int:\n    return x\n")
    assertEquals(uml.module.functions.map(member => member.label -> member.isStatic), Seq("+helper(x: int): int" -> true))
    assertEquals(uml.module.attributes.map(member => member.label -> member.isStatic), Seq("+limit: int" -> true))
    assertEquals(SourceSteps.pythonUmlDiagram.steps.map(_.id), Vector(PipelineStepId("python-library-code"), PipelineStepId("python-syntax"), PipelineStepId("python-declarations"), PipelineStepId("python-uml-classes")))
  }
}
