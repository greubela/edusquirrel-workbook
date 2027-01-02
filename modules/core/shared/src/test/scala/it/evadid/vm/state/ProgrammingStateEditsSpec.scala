package it.evadid.vm.state

import it.evadid.vm.state.ProgramFixtures.distances
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, Scala}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.editing.text.JavaMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import munit.FunSuite

/** Edits keep a state's libraries and Snap's meta information (see `docs/architecture/programming-state-meta-information.md`). */
class ProgrammingStateEditsSpec extends FunSuite {
  private def module(java: ProgrammingStateTextBased) = java

  private val java = module(ProgramFixtures.java(
    """class Main {
      |    static void step(double size) {
      |        Turtle.forward(size);
      |    }
      |
      |    public static void main(String[] args) {
      |        step(10);
      |    }
      |}""".stripMargin))

  test("Java: mergeInto replaces a method of that name and parameters, or adds it, keeping the libraries") {
    val replaced = java.mergeInto("step", "static void step(double size) {\n    Turtle.forward(2 * size);\n}")
    assertEquals(distances(replaced), List(20.0))
    assert(replaced.toString.contains("    static void step(double size) {\n        Turtle.forward(2 * size);\n    }"), replaced.toString)
    assertEquals(replaced.availableDependencies, java.availableDependencies)
    val added = java.mergeInto("twice", "static double twice(double x) {\n    return 2 * x;\n}")
      .mergeInto("main", "public static void main(String[] args) {\n    step(twice(10));\n}")
    assertEquals(distances(added), List(20.0))
    assert(!added.toPythonCode.contains("class Main"), added.toPythonCode)
    intercept[IllegalArgumentException](java.mergeInto("step", "static void other() {}"))
  }

  test("Java: replacing an overload matches parameter bindings rather than their source formatting") {
    val source = ProgramFixtures.java("class Main { static int f(int value) { return 1; } static int f(String value) { return 2; } }")
    val replaced = source.mergeInto("f", "static int f(final int   value) { return 3; }")
    val methods = JavaMethodEditing.discover(replaced.toString).flatMap(_.functions).filter(_.name == "f")
    assertEquals(methods.size, 2)
    assertEquals(methods.map(_.parameters.head.typeText), Vector(Some("int"), Some("String")))
    assert(methods.head.code.contains("return 3;"))
    assert(methods.last.code.contains("return 2;"))
  }

  test("Java: a second main overloads the start as a helper; a main that is no start leaves Main a class") {
    val overloaded = java.mergeInto("main", "static void main(int times) {\n    step(times);\n}")
    assertEquals(overloaded.toString.split("void main\\(").length - 1, 2)
    assertEquals(distances(overloaded), distances(java))
    assert(!overloaded.toPythonCode.contains("class Main"), overloaded.toPythonCode)
    val noStart = java
      .mergeInto("main", "public void main(String[] args) {\n    step(1);\n}")
    assert(noStart.toPythonCode.contains("class Main"), noStart.toPythonCode)
  }

  test("Python: mergeInto replaces a module function, or adds it before the call that starts the program") {
    val python = ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef step(size: float):\n    forward(size)\n\ndef main():\n    step(10)\n\nmain()\n", Python,
      Set(KnownDependencies.system, KnownDependencies.turtle))
    val replaced = python.mergeInto("step", "def step(size: float):\n    forward(3 * size)")
    assertEquals(distances(replaced), List(30.0))
    assertEquals(replaced.availableDependencies, python.availableDependencies)
    val added = python.mergeInto("twice", "def twice(x: float) -> float:\n    return 2 * x").mergeInto("main", "def main():\n    step(twice(10))")
    assertEquals(distances(added), List(20.0))
    assert(added.mainScript.contains("def main():\n    step(twice(10))\n\n") &&
      added.mainScript.trim.endsWith("def twice(x: float) -> float:\n    return 2 * x\n\nmain()"), added.mainScript)
    intercept[IllegalArgumentException](python.mergeInto("step", "x = 1"))
    val guarded = ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef main():\n    forward(1)\n\n" +
      "if __name__ == \"__main__\":\n    main()\n# end\n", Python, Set(KnownDependencies.system, KnownDependencies.turtle))
    assert(guarded.mergeInto("twice", "def twice(x):\n    return 2 * x").mainScript
      .contains("def twice(x):\n    return 2 * x\n\nif __name__ == \"__main__\":\n    main()\n# end"), "before the main guard")
    val noStart = ProgrammingStateTextBased.fromRaw("def helper():\n    print(1)\n\nhelper()\n", Python, Set(KnownDependencies.system))
    assert(noStart.mergeInto("twice", "def twice(x):\n    return 2 * x").mainScript.trim.endsWith("helper()\n\ndef twice(x):\n    return 2 * x"),
      "a program without main gets the function at its end")
  }

  private val conflict = """<project name="p" app="Snap! 10" version="2"><scenes select="1"><scene name="p"><blocks><block-definition s="step" type="command" category="other"><inputs></inputs><script><block s="doDeclareVariables"><list><l>k</l></list></block><block s="doSetVar"><l>k</l><l>2</l></block><block s="forward"><block var="k"/></block></script></block-definition></blocks><stage name="Stage"><sprites select="1"><sprite name="S"><scripts><script><block s="receiveGo"/><block s="doSetVar"><l>k</l><l>5</l></block><custom-block s="step"></custom-block><block s="forward"><block var="k"/></block></script></scripts></sprite></sprites></stage><variables><variable name="k"><l>0</l></variable></variables></scene></scenes></project>"""

  test("Snap: a block's script variable named like a program variable is renamed in its block, as Snap keeps them apart") {
    val state = ProgrammingStateSnapStructured.fromRaw(conflict, KnownDependencies.libraries)
    // Snap draws 2 with the block's own k, then 5 with the project's.
    assertEquals(distances(state), List(2.0, 5.0))
    val xml = state.toSnapXml
    assert(xml.contains("<l>k2</l>") && xml.contains("""<block var="k2"/>""") && xml.contains("""<block s="doSetVar"><l>k</l><l>5</l></block>"""), xml)
    for language <- Seq(Python, Java) do {
      val converted = ProgrammingStateConverter.convertToLanguage(state, language).toOption.getOrElse(fail(s"no $language form"))
      assertEquals(distances(converted), List(2.0, 5.0), language.toString)
    }
    assert(state.toPythonCode.contains("    k2: int = 2"), state.toPythonCode)
  }

  test("Snap: an edit is read with the answer's meta information; new project variables are the program's") {
    val python = ProgramFixtures.python("from turtle import *\n\ndef step(times: int):\n    k: int = times * 2\n    forward(k)\n\ndef main():\n    count: int = 3\n    step(count)\n\nmain()\n")
    val answer = python.toSnapStructured
    assertEquals(answer.metaInformation.variables("count").position, VariablePosition.LocalOf(BeEntityName.fromCodeString("main")))
    // In Snap, the learner adds a project variable k, set by the green flag: the block's own k becomes k2.
    val editedXml = answer.toSnapXml
      .replace("""<block s="receiveGo"></block>""", """<block s="receiveGo"></block><block s="doSetVar"><l>k</l><l>1</l></block>""")
      .replace("""<variables><variable name="count">""", """<variables><variable name="k"><l>0</l></variable><variable name="count">""")
    val edited = answer.withModel(ProgrammingStateSnapStructured.model(editedXml))
    assert(edited.model.root.descendants.exists(_.element.attribute("var").contains("k2")), edited.toSnapXml)
    assertEquals(edited.metaInformation.functions("step").variables, Map("k2" -> BeDataType.Int))
    assertEquals(edited.metaInformation.variables("count"), answer.metaInformation.variables("count"))
    assert(!edited.metaInformation.variables.contains("k"), "a variable added in Snap is the program's by default")
    assertEquals(distances(edited), List(6.0))
    assert(edited.toPythonCode.contains("    count: int = 3") && edited.toPythonCode.linesIterator.exists(_.startsWith("k: ")), edited.toPythonCode)
    // Without an edit the answer stays as it is.
    assertEquals(answer.withModel(answer.model), answer)
  }

  test("Snap: renaming a script variable reaches the types of each overload of its block") {
    val java = ProgramFixtures.java("public class Main {\n  static void step(int times) {\n    int k = times * 2;\n  }\n\n  static void step(int times, int extra) {\n    int k = times + extra;\n  }\n\n  public static void main(String[] args) {\n    step(1);\n    step(1, 2);\n  }\n}\n")
    val answer = java.toSnapStructured
    val overloads = answer.metaInformation.functions.keySet.filter(_.startsWith("step"))
    assertEquals(overloads, Set("step/1", "step/2"))
    val editedXml = answer.toSnapXml.replace("<variables>", """<variables><variable name="k"><l>0</l></variable>""")
    val edited = answer.withModel(ProgrammingStateSnapStructured.model(editedXml))
    for key <- overloads do assertEquals(edited.metaInformation.functions(key).variables.keySet, Set("k2"), key)
  }

  test("edits of a lowered program (blocks, Snap's green flag) keep the entry function and its locals") {
    import it.evadid.vm.code.others.BeStartProgram
    val python = ProgramFixtures.python("from turtle import *\n\nsize: int = 2\n\ndef main():\n    step: int = 3\n    forward(size * step)\n\nmain()\n")
    val original = python.toBeExpression.expression.asInstanceOf[BeStartProgram]
    val lowered = ProgrammingStateConverter.withoutEntryFunction(original)
    assertEquals(ProgrammingStateConverter.entryFunction(lowered), None)
    // An edit appends a command to the body shown as startup.
    val extra = ProgramFixtures.python("forward(1)").toBeExpression.expression.asInstanceOf[BeStartProgram]
      .startSequence.get.body.collect { case call: BeFunctionCall => call }
    val edited = BeStartProgram(lowered.startSequence.map(sequence => sequence.copy(body = sequence.body ++ extra)))
    val raised = ProgrammingStateBeExpression.of(ProgrammingStateConverter.withEntryFunction(original, edited))
    assert(ProgrammingStateConverter.entryFunction(raised.expression.asInstanceOf[BeStartProgram]).nonEmpty)
    assert(raised.toPythonCode.contains("def main():\n    step: int = 3\n    turtle.forward(size * step)\n    turtle.forward(1)"), raised.toPythonCode)
    assertEquals(distances(raised), List(6.0, 1.0))
    // An edit of the statements before the body leaves the program as startup code.
    val reordered = BeStartProgram(lowered.startSequence.map(sequence => sequence.copy(body = extra ++ sequence.body)))
    assertEquals(ProgrammingStateConverter.withEntryFunction(original, reordered), reordered)
    assertEquals(ProgrammingStateConverter.withEntryFunction(lowered, edited), edited, "a program without entry function stays as edited")
  }

  test("Scala: mergeInto replaces a module function, or adds it at the end") {
    val scala = ProgrammingStateTextBased.fromRaw("def step(size: Double): Unit = println(size)\n\n@main def main(): Unit = {\n  step(1.0)\n}\n", Scala)
    val replaced = scala.mergeInto("step", "def step(size: Double): Unit = {\n  println(2 * size)\n}")
    assertEquals(replaced.toString.trim, "def step(size: Double): Unit = {\n  println(2 * size)\n}\n\n@main def main(): Unit = {\n  step(1.0)\n}")
    assert(scala.mergeInto("twice", "def twice(x: Int): Int = 2 * x").toString.trim.endsWith("}\n\ndef twice(x: Int): Int = 2 * x"))
  }
}
