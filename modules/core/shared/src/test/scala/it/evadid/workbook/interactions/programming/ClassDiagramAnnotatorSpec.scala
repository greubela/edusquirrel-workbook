package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ClassDiagramFormat
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import scala.concurrent.ExecutionContext

class ClassDiagramAnnotatorSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private val annotator = ClassDiagramAnnotator(ProgrammingEnvironment.all)

  private def diagram(source: String, language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage) =
    annotator.annotate(ProgrammingState.fromRaw(source, language), TestExecutionContext(), _ => ()).result

  test("Python and Java programs are annotated with the class diagram of their shared expression") {
    for {
      python <- diagram("class Robot:\n    def move(self, steps: int):\n        print(steps)\nr = Robot()\n", Python)
      java <- diagram("public class Main { public static void main(String[] args) { new Robot().move(2); } }\n" +
        "class Robot { void move(int steps) { System.out.println(steps); } }", Java)
    } yield {
      assertEquals(python.classes.map(_.name), Seq(BeUmlDiagram.programBox, "Robot"))
      assertEquals(python.classes(1).functions.map(_.label), Seq("+move(steps: int)"))
      // Without a modifier, the Java method is package-private.
      assert(java.classes.exists(box => box.name == "Robot" && box.functions.map(_.label) == Seq("~move(steps: int)")), java)
    }
  }

  test("the diagram is saved under its stable name and read back unchanged") {
    diagram("class Robot:\n    speed: int = 0\n", Python).map { value =>
      assertEquals(ClassDiagramFormat.name, "ClassDiagram")
      assertEquals(AnnotationFormat.fromName("ClassDiagram"), ClassDiagramFormat)
      val json = upickle.default.writeJs(value)(using ClassDiagramFormat.codec)
      assertEquals(upickle.default.read[UmlClassDiagram](json)(using ClassDiagramFormat.codec), value)
      assert(!json.render().contains("UmlClassOrigin"), json.render())
    }
  }
}
