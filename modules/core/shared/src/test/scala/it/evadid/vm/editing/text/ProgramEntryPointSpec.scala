package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, Scala}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.snap.SnapScalaModel.*
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

class ProgramEntryPointSpec extends FunSuite {
  private val main = "public class Main {\n  public static void main(String[] args) {\n    Turtle.forward(10);\n  }\n}"
  private val helper = "class Helper {\n  static void square() {}\n}"

  test("Java starts at the only main method, preferring class Main") {
    val state = ProgrammingStateTextBased.fromRaw(helper + "\n\n" + main, Java)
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
    val noMain = ProgrammingStateTextBased.fromRaw("public class Main {\n  void draw() {}\n}\n\n" + helper, Java)
    assertEquals(ProgramEntryPoint.java(noMain), ProgramEntryPoint.Java.Class(BeEntityName.fromCodeString("Main")))
    assertEquals(ProgramEntryPoint.javaSource(noMain), noMain.definedClasses(BeEntityName.fromCodeString("Main")))
    val declaring = ProgrammingStateTextBased.fromRaw(helper + "\n\nclass Runner {\n  void main() {}\n}", Java)
    assertEquals(ProgramEntryPoint.java(declaring), ProgramEntryPoint.Java.Class(BeEntityName.fromCodeString("Helper")),
      "a non-static main does not make its class the one an editor opens")
  }

  test("Java starts at the static main of another class when class Main holds none") {
    val state = ProgrammingStateTextBased.fromRaw("class Main {\n  void draw() {}\n}\n\nclass Runner {\n  static void main(String[] args) {}\n}", Java)
    ProgramEntryPoint.java(state) match {
      case ProgramEntryPoint.Java.Method(name, function) =>
        assertEquals(name, BeEntityName.fromCodeString("Runner"))
        assertEquals(state.definedClasses(name).substring(function.span.start, function.span.end), "static void main(String[] args) {}")
      case other => fail(s"expected Runner's main, got $other")
    }
  }

  test("Python starts at its module-level main function, else at its module code") {
    val withMain = ProgrammingStateTextBased.fromRaw("class Shape:\n    def area(self):\n        return 1\n\ndef main():\n    forward(10)\n\nmain()\n", Python)
    ProgramEntryPoint.module(withMain) match {
      case ProgramEntryPoint.ModuleStart.Function(function) => assertEquals(function.name, "main")
      case other => fail(s"expected main, got $other")
    }
    assert(!ProgramEntryPoint.moduleSource(withMain).contains("class Shape"))
    val script = ProgrammingStateTextBased.fromRaw("class Shape:\n    pass\n\nforward(10)\n", Python)
    assertEquals(ProgramEntryPoint.module(script), ProgramEntryPoint.ModuleStart.Module)
    assertEquals(ProgramEntryPoint.moduleSource(script), script.mainScript)
  }

  test("Python started by a class's static main starts at that method; raw Java's Main starts at its entry function") {
    val started = ProgrammingStateTextBased.fromRaw("import turtle\n\nclass Main:\n    @staticmethod\n    def main():\n        turtle.forward(10)\n\nMain.main()\n", Python)
    ProgramEntryPoint.module(started) match {
      case ProgramEntryPoint.ModuleStart.Method(className, function) =>
        assertEquals(className, BeEntityName.fromCodeString("Main"))
        assertEquals(function.name, "main")
      case other => fail(s"expected Main.main, got $other")
    }
    assertEquals(ProgramEntryPoint.moduleSource(started), "@staticmethod\ndef main():\n    turtle.forward(10)")
    val fromJava = ProgrammingStateTextBased.fromRaw("class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}", Java).toPythonState
    assert(ProgramEntryPoint.module(fromJava).isInstanceOf[ProgramEntryPoint.ModuleStart.Function], fromJava.toString)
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

  test("Scala starts at its function marked @main, else at an object's main, else at its module code") {
    val marked = ProgrammingStateTextBased.fromRaw("class Shape {\n}\n\ndef main2(): Unit = println(1)\n\n@main def start(): Unit = {\n  main2()\n}\n", Scala)
    assertEquals(ProgramEntryPoint.moduleSource(marked), "@main def start(): Unit = {\n  main2()\n}")
    val started = ProgrammingStateTextBased.fromRaw("object Main {\n  def main(args: Array[String]): Unit = {\n    println(1)\n  }\n}\n", Scala)
    assertEquals(ProgramEntryPoint.moduleSource(started), "def main(args: Array[String]): Unit = {\n  println(1)\n}".replace("\n  p", "\n    p").replace("\n}", "\n  }"))
    val none = ProgrammingStateTextBased.fromRaw("def f(): Unit = println(1)\n", Scala)
    assertEquals(ProgramEntryPoint.module(none), ProgramEntryPoint.ModuleStart.Module)
  }
}
