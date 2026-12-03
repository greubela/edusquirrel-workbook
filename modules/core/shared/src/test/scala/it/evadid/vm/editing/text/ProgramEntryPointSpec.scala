package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.*
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

class ProgramEntryPointSpec extends FunSuite {
  private val main = "public class Main {\n  public static void main(String[] args) {\n    Turtle.forward(10);\n  }\n}"
  private val helper = "class Helper {\n  static void square() {}\n}"

  test("Java starts at the only main method, preferring class Main") {
    val state = ProgrammingStateInternalRepresentation.fromRaw(helper + "\n\n" + main, Java)
    ProgramEntryPoint.java(state) match {
      case ProgramEntryPoint.Java.Method(name, function) =>
        assertEquals(name, BeEntityName.fromCodeString("Main"))
        assertEquals(function.name, "main")
      case other => fail(s"expected the main method, got $other")
    }
    val preview = ProgramEntryPoint.javaSource(state)
    assert(preview.startsWith("public static void main"), preview)
    assert(!preview.contains("Helper"), "a preview never shows the other classes")
  }

  test("Java without a static main starts at its main class, else at its first class; a non-static main is no start (D7)") {
    val noMain = ProgrammingStateInternalRepresentation.fromRaw("public class Main {\n  void draw() {}\n}\n\n" + helper, Java)
    assertEquals(ProgramEntryPoint.java(noMain), ProgramEntryPoint.Java.Class(BeEntityName.fromCodeString("Main")))
    assertEquals(ProgramEntryPoint.javaSource(noMain), noMain.definedClasses(BeEntityName.fromCodeString("Main")))
    val declaring = ProgrammingStateInternalRepresentation.fromRaw(helper + "\n\nclass Runner {\n  void main() {}\n}", Java)
    assertEquals(ProgramEntryPoint.java(declaring), ProgramEntryPoint.Java.Class(BeEntityName.fromCodeString("Helper")),
      "a non-static main does not make its class the one an editor opens")
  }

  test("Java starts at the static main of another class when class Main holds none") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("class Main {\n  void draw() {}\n}\n\nclass Runner {\n  static void main(String[] args) {}\n}", Java)
    ProgramEntryPoint.java(state) match {
      case ProgramEntryPoint.Java.Method(name, function) =>
        assertEquals(name, BeEntityName.fromCodeString("Runner"))
        assertEquals(state.definedClasses(name).substring(function.span.start, function.span.end), "static void main(String[] args) {}")
      case other => fail(s"expected Runner's main, got $other")
    }
  }

  test("Python starts at its module-level main function, else at its module code") {
    val withMain = ProgrammingStateInternalRepresentation.fromRaw("class Shape:\n    def area(self):\n        return 1\n\ndef main():\n    forward(10)\n\nmain()\n", Python)
    ProgramEntryPoint.python(withMain) match {
      case ProgramEntryPoint.Python.Function(function) => assertEquals(function.name, "main")
      case other => fail(s"expected main, got $other")
    }
    assert(!ProgramEntryPoint.pythonSource(withMain).contains("class Shape"))
    val script = ProgrammingStateInternalRepresentation.fromRaw("class Shape:\n    pass\n\nforward(10)\n", Python)
    assertEquals(ProgramEntryPoint.python(script), ProgramEntryPoint.Python.Module)
    assertEquals(ProgramEntryPoint.pythonSource(script), script.mainScript)
  }

  test("Python started by a class's static main starts at that method; raw Java's Main starts at its entry function") {
    val started = ProgrammingStateInternalRepresentation.fromRaw("import turtle\n\nclass Main:\n    @staticmethod\n    def main():\n        turtle.forward(10)\n\nMain.main()\n", Python)
    ProgramEntryPoint.python(started) match {
      case ProgramEntryPoint.Python.Method(className, function) =>
        assertEquals(className, BeEntityName.fromCodeString("Main"))
        assertEquals(function.name, "main")
      case other => fail(s"expected Main.main, got $other")
    }
    assertEquals(ProgramEntryPoint.pythonSource(started), "@staticmethod\ndef main():\n    turtle.forward(10)")
    val fromJava = ProgrammingStateInternalRepresentation.fromRaw("class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}", Java).toPythonState
    assert(ProgramEntryPoint.python(fromJava).isInstanceOf[ProgramEntryPoint.Python.Function], fromJava.toString)
  }

  test("Snap! keeps only the green-flag scripts when there are any") {
    def script(selectors: String*) = classify(Element("script", children = selectors.toVector.map(selector =>
      classify(Element("block", Vector(Attribute("s", selector)))))))
    def project(scripts: SnapElement*) = Document(Vector(classify(Element("project", children = Vector(
      classify(Element("scripts", children = scripts.toVector)))))))
    def kept(document: Document) = document.root.element.named("scripts").head.element.elements.size
    assertEquals(kept(ProgramEntryPoint.snap(project(script("receiveGo", "forward"), script("forward"), script("turn")))), 1)
    assertEquals(kept(ProgramEntryPoint.snap(project(script("forward"), script("turn")))), 2, "without a green flag every script stays")
  }
}
