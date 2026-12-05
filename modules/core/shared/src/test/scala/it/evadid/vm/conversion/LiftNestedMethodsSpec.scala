package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite

class LiftNestedMethodsSpec extends FunSuite {
  private def state(source: String): ProgrammingStateTextBased =
    ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)

  private def java(source: String): String =
    ProgrammingStateConverter.writtenModule(ProgrammingStateConverter.toBeExpression(state(source)).orThrow, Java).orThrow

  private def printed(source: String): String = state(source).toBeExpression.programExecution.stdout

  /** The lines of `source` that apply the pattern. */
  private def lifted(source: String): Vector[Int] =
    ProgrammingStateConverter.read(state(source)).orThrow.appliedPatterns
      .filter(_.patternId.value == "java-lift-nested-methods").flatMap(_.span.map(_.startLine)).sorted

  // A method nested in main shadows the class's method of that name: main's calls and its recursion call it.
  private val koch = """public class Zeichnung {
    |    static void koch(double laenge, int tiefe) {
    |        System.out.println("class " + tiefe);
    |    }
    |
    |    static void other() {
    |        koch(1, 9);
    |    }
    |
    |    public static void main(String[] args) {
    |        static void koch(double laenge, int tiefe) {
    |            if (tiefe == 1) { System.out.println("nested " + laenge); }
    |            else {
    |                koch(laenge / 3, tiefe - 1);
    |                koch(laenge / 3, tiefe - 1);
    |            }
    |        }
    |        koch(27, 2);
    |        other();
    |    }
    |}""".stripMargin

  test("a method nested in a method is lifted before it as outer_inner, and calls of it within call the lifted one") {
    assertEquals(printed(koch), "nested 9.0\nnested 9.0\nclass 9\n")
    assertEquals(lifted(koch), Vector(11))
    val python = ProgramAnalysis.of(state(koch)).python.fold(fail(_), identity)
    assert(python.contains("def main_koch(laenge: float, tiefe: int):"), python)
    assert(python.indexOf("def main_koch(") < python.indexOf("def main("), python)
    assert(python.contains("main_koch(laenge / 3, tiefe - 1)") && python.contains("main_koch(27.0, 2)"), python)
    assert(python.contains("def other():\n    koch(1.0, 9)"), python)
    // Java's writer spells the name in Java's style.
    val written = java(koch)
    assert(written.indexOf("static void mainKoch(double laenge, int tiefe)") >= 0, written)
    assert(written.indexOf("static void mainKoch(") < written.indexOf("static void main("), written)
    assert(written.contains("mainKoch(laenge / 3.0, tiefe - 1);") && written.contains("mainKoch(27.0, 2);"), written)
    assert(written.contains("static void other() {\n        koch(1.0, 9);"), written)
  }

  test("reading reports the lift as a relevant change, which converting the answer lists") {
    val changes = ProgrammingStateConverter.conversionAnalysis(state(koch), Seq(Python)).reading
    assert(changes.exists(_.step.value == "java-lift-nested-methods"), changes.toString)
  }

  test("several nested methods and deeper nesting are lifted, deepest first, outside the static context made static") {
    val source = """class Main {
      |    static void main(String[] args) {
      |        void a() {
      |            void b() { System.out.println("b"); }
      |            b();
      |            c();
      |        }
      |        static void c() { System.out.println("c"); }
      |        a();
      |    }
      |}""".stripMargin
    assertEquals(printed(source), "b\nc\n")
    val python = ProgramAnalysis.of(state(source)).python.fold(fail(_), identity)
    val order = Seq("def main_a_b()", "def main_a()", "def main_c()", "def main(").map(python.indexOf)
    assert(order.forall(_ >= 0) && order == order.sorted, python)
    assert(python.contains("    main_a_b()\n    main_c()") && python.contains("    main_a()"), python)
    assert(java(source).contains("static void mainA()"), "made static")
    assertEquals(lifted(source), Vector(3, 4, 8))
  }

  test("a name that is taken gets a number") {
    val source = """class Main {
      |    static void main_koch() { System.out.println("taken"); }
      |    static void main(String[] args) {
      |        static void koch() { System.out.println("nested"); }
      |        koch();
      |        main_koch();
      |    }
      |}""".stripMargin
    assertEquals(printed(source), "nested\ntaken\n")
    val python = ProgramAnalysis.of(state(source)).python.fold(fail(_), identity)
    assert(python.contains("def main_koch2():") && python.contains("    main_koch2()\n    main_koch()"), python)
    // Names are taken by their parts, as writers spell them in their style.
    val spelled = source.replace("main_koch", "mainKoch")
    assertEquals(printed(spelled), "nested\ntaken\n")
    assert(java(spelled).contains("static void mainKoch2()"), java(spelled))
  }

  test("a program without nested methods is left alone") {
    assertEquals(lifted("class Main {\n  static void main(String[] args) {\n    System.out.println(1);\n  }\n}"), Vector.empty)
  }
}
