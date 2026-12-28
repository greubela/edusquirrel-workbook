package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.javacode.{JavaClassDef, JavaCompilationUnit, JavaFrontend, JavaMethodCall, JavaMethodDef, JavaNew, JavaProgramParser, LiftNestedMethods}
import it.evadid.vm.conversion.layer.{GenericAstElement, Phase, Program}
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

class LiftNestedMethodsSpec extends FunSuite {
  private def state(source: String): ProgrammingStateTextBased =
    ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)

  private def java(source: String): String =
    ProgrammingStateConverter.writtenModule(ProgrammingStateConverter.toBeExpression(state(source)).orThrow, Java).orThrow

  private def printed(source: String): String = state(source).toBeExpression.startupRun.stdout

  /** The lines of `source` that apply the pattern. */
  private def lifted(source: String): Vector[Int] =
    ProgrammingStateConverter.read(state(source)).orThrow.appliedPatterns
      .filter(_.patternId.value == "java-lift-nested-methods").flatMap(_.span.map(_.startLine)).sorted

  private def python(source: String): String = ProgramAnalysis.of(state(source)).python.map(_.map(_.text).mkString).fold(fail(_), identity)

  /** The class of the parsed `source` with the pattern applied. */
  private def liftedClass(source: String): JavaClassDef[Phase.Parsed] =
    LiftNestedMethods[Phase.Parsed]().applyTo(Program(classDefinitions = Vector(JavaProgramParser.parseModule(JavaFrontend.module, source))))
      ._1.classDefinitions.head.statements.collect { case owner: JavaClassDef[Phase.Parsed] => owner }.head

  /** The methods among `statements`, by name. */
  private def methods(statements: Seq[GenericAstElement]): Map[String, JavaMethodDef[?]] =
    statements.collect { case method: JavaMethodDef[?] => method.name -> method }.toMap

  private def methodNames(statements: Seq[GenericAstElement]): Vector[String] =
    statements.collect { case method: JavaMethodDef[?] => method.name }.toVector

  /** The names called without a receiver within `node`, in order. */
  private def calls(node: GenericAstElement): Vector[String] =
    node.subtree.collect { case call: JavaMethodCall[?] if call.receiver.isEmpty => call.name }.toVector

  /** Whether a method is still declared as a statement in a method of `owner`, at any depth. */
  private def nestedLeft(owner: JavaClassDef[Phase.Parsed]): Boolean =
    LiftNestedMethods[Phase.Parsed]().matchesPattern(Program(classDefinitions = Vector(JavaCompilationUnit(owner.origin, Vector(owner)))))

  // A method nested in main shadows the class's method of that name: main's calls and its recursion call it.
  private val koch =
    """public class Zeichnung {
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
    val python = ProgramAnalysis.of(state(koch)).python.map(_.map(_.text).mkString).fold(fail(_), identity)
    assert(python.contains("def main_koch(laenge: float, tiefe: int):"), python)
    assert(python.indexOf("def main_koch(") < python.indexOf("def main("), python)
    assert(python.contains("main_koch(laenge / 3, tiefe - 1)") && python.contains("main_koch(27.0, 2)"), python)
    assert(python.contains("def other():\n    koch(1.0, 9)"), python)
    // Java's writer spells the name in Java's style.
    val written = java(koch)
    assert(written.indexOf("static void mainKoch(double laenge, int tiefe)") >= 0, written)
    assert(written.indexOf("static void mainKoch(") < written.indexOf("static void main("), written)
    assert(written.contains("mainKoch(laenge / 3, tiefe - 1);") && written.contains("mainKoch(27.0, 2);"), written)
    assert(written.contains("static void other() {\n        koch(1.0, 9);"), written)
  }

  test("reading reports the lift as a relevant change, which converting the answer lists") {
    val changes = ProgrammingStateConverter.conversionAnalysis(state(koch), Seq(Python)).reading
    assert(changes.exists(_.step.value == "java-lift-nested-methods"), changes.toString)
  }

  test("several nested methods and deeper nesting are lifted, deepest first, outside the static context made static") {
    val source =
      """class Main {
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
    val python = ProgramAnalysis.of(state(source)).python.map(_.map(_.text).mkString).fold(fail(_), identity)
    val order = Seq("def main_a_b()", "def main_a()", "def main_c()", "def main(").map(python.indexOf)
    assert(order.forall(_ >= 0) && order == order.sorted, python)
    assert(python.contains("    main_a_b()\n    main_c()") && python.contains("    main_a()"), python)
    assert(java(source).contains("static void mainA()"), "made static")
    assertEquals(lifted(source), Vector(3, 4, 8))
  }

  test("a name that is taken gets a number") {
    val source =
      """class Main {
        |    static void main_koch() { System.out.println("taken"); }
        |    static void main(String[] args) {
        |        static void koch() { System.out.println("nested"); }
        |        koch();
        |        main_koch();
        |    }
        |}""".stripMargin
    assertEquals(printed(source), "nested\ntaken\n")
    val python = ProgramAnalysis.of(state(source)).python.map(_.map(_.text).mkString).fold(fail(_), identity)
    assert(python.contains("def main_koch2():") && python.contains("    main_koch2()\n    main_koch()"), python)
    // Names are taken by their parts, as writers spell them in their style.
    val spelled = source.replace("main_koch", "mainKoch")
    assertEquals(printed(spelled), "nested\ntaken\n")
    assert(java(spelled).contains("static void mainKoch2()"), java(spelled))
  }

  test("a program without nested methods is left alone") {
    assertEquals(lifted("class Main {\n  static void main(String[] args) {\n    System.out.println(1);\n  }\n}"), Vector.empty)
  }

  test("methods nested in if and else are lifted under distinct names, and each branch calls its own") {
    val source =
      """class Main {
        |    static void f() { System.out.println("class f"); }
        |    public static void main(String[] args) {
        |        int n = 0;
        |        if (n == 0) {
        |            void f() { System.out.println("if f"); }
        |            f();
        |        } else {
        |            void f() { System.out.println("else f"); }
        |            f();
        |        }
        |        f();
        |    }
        |}""".stripMargin
    assertEquals(printed(source), "if f\nclass f\n")
    assertEquals(lifted(source), Vector(6, 9))
    val owner = liftedClass(source)
    assertEquals(methodNames(owner.members), Vector("f", "main_f", "main_f2", "main"))
    assert(methods(owner.members)("main_f2").isStatic, "made static")
    assertEquals(calls(methods(owner.members)("main")), Vector("main_f", "main_f2", "f"))
    assert(!nestedLeft(owner))
  }

  test("a method nested in a loop body is lifted and the loop calls it") {
    val source =
      """class Main {
        |    public static void main(String[] args) {
        |        for (int i = 0; i < 2; i++) {
        |            void show(int value) { System.out.println("loop " + value); }
        |            show(i);
        |        }
        |        int k = 0;
        |        while (k < 1) {
        |            void step() { System.out.println("while"); }
        |            step();
        |            k++;
        |        }
        |    }
        |}""".stripMargin
    assertEquals(printed(source), "loop 0\nloop 1\nwhile\n")
    assertEquals(lifted(source), Vector(4, 9))
    val translated = python(source)
    assert(translated.contains("def main_show(value: int):") && translated.contains("main_show(i)"), translated)
    assert(translated.contains("def main_step():") && translated.contains("    main_step()"), translated)
  }

  test("methods in nested blocks are lifted at any depth, named after each enclosing method") {
    // A nested block itself has no shared form (reading reports it), so the program runs in an if.
    val source =
      """class Main {
        |    public static void main(String[] args) {
        |        {
        |            void a() {
        |                if (true) {
        |                    void b() { System.out.println("b"); }
        |                    b();
        |                }
        |            }
        |            a();
        |        }
        |    }
        |}""".stripMargin
    assertEquals(lifted(source), Vector(4, 6))
    val owner = liftedClass(source)
    assertEquals(methodNames(owner.members), Vector("main_a_b", "main_a", "main"))
    assertEquals(calls(methods(owner.members)("main_a")), Vector("main_a_b"))
    assertEquals(calls(methods(owner.members)("main")), Vector("main_a"))
    assert(!nestedLeft(owner))
    val running = source.replace("        {\n            void a", "        if (true) {\n            void a")
    assertEquals(printed(running), "b\n")
    val translated = python(running)
    val order = Seq("def main_a_b()", "def main_a()", "def main(").map(translated.indexOf)
    assert(order.forall(_ >= 0) && order == order.sorted, translated)
  }

  test("methods nested in try, catch, finally and switch cases are lifted") {
    val source =
      """class Main {
        |    public static void main(String[] args) {
        |        try {
        |            void t() { System.out.println("try"); }
        |            t();
        |        } catch (RuntimeException e) {
        |            void c() { System.out.println("catch"); }
        |            c();
        |        } finally {
        |            void t() { System.out.println("finally"); }
        |            t();
        |        }
        |        switch (args.length) {
        |            case 0:
        |                void s() { System.out.println("case"); }
        |                s();
        |                break;
        |        }
        |    }
        |}""".stripMargin
    assertEquals(lifted(source), Vector(4, 7, 10, 15))
    val owner = liftedClass(source)
    assertEquals(methodNames(owner.members), Vector("main_t", "main_c", "main_t2", "main_s", "main"))
    assertEquals(calls(methods(owner.members)("main")), Vector("main_t", "main_c", "main_t2", "main_s"))
    assert(!nestedLeft(owner))
  }

  test("calls follow block scoping: an inner declaration shadows only within its block, siblings see each other") {
    val source =
      """class Main {
        |    public static void main(String[] args) {
        |        void g() { System.out.println("outer g"); }
        |        void h() { g(); }
        |        if (true) {
        |            void g() { System.out.println("inner g"); h(); }
        |            g();
        |        }
        |        g();
        |    }
        |}""".stripMargin
    assertEquals(printed(source), "inner g\nouter g\nouter g\n")
    val owner = liftedClass(source)
    assertEquals(methodNames(owner.members), Vector("main_g", "main_h", "main_g2", "main"))
    assertEquals(calls(methods(owner.members)("main_h")), Vector("main_g"))
    assertEquals(calls(methods(owner.members)("main_g2")), Vector("main_h"))
    assertEquals(calls(methods(owner.members)("main")), Vector("main_g2", "main_g"))
  }

  test("a method nested in a method of a local class is lifted within that class") {
    val source =
      """class Main {
        |    public static void main(String[] args) {
        |        class Helper {
        |            void run() {
        |                void inner() { System.out.println("inner"); }
        |                inner();
        |            }
        |        }
        |        new Helper().run();
        |    }
        |}""".stripMargin
    assertEquals(lifted(source), Vector(5))
    val owner = liftedClass(source)
    val helper = owner.subtree.collect { case local: JavaClassDef[?] if local.name == "Helper" => local }.next()
    assertEquals(methodNames(helper.members), Vector("run_inner", "run"))
    assert(!methods(helper.members)("run_inner").isStatic, "an instance method stays one")
    assertEquals(calls(methods(helper.members)("run")), Vector("run_inner"))
    assertEquals(methodNames(owner.members), Vector("main"))
    assert(!nestedLeft(owner))
  }

  test("a method nested in a method of an anonymous class is lifted within that class") {
    val source =
      """class Main {
        |    public static void main(String[] args) {
        |        Runnable task = new Runnable() {
        |            public void run() {
        |                void inner() { System.out.println("inner"); }
        |                inner();
        |            }
        |        };
        |        task.run();
        |    }
        |}""".stripMargin
    assertEquals(lifted(source), Vector(5))
    val owner = liftedClass(source)
    val anonymous = owner.subtree.collect { case JavaNew(_, _, _, Some(body)) => body }.next()
    assertEquals(methodNames(anonymous.statements), Vector("run_inner", "run"))
    assertEquals(calls(methods(anonymous.statements)("run")), Vector("run_inner"))
    assertEquals(methodNames(owner.members), Vector("main"))
    assert(!nestedLeft(owner))
  }
}
