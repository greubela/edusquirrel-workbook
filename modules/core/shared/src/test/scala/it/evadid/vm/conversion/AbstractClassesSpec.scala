package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.core.util.io.JsonText
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeFunctionWithoutBody}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.diagnostics.{DiagnosticKind, UnsupportedReason}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite

/** Abstract classes: a class is abstract by a method without code, its own or an inherited one. */
class AbstractClassesSpec extends FunSuite {
  private val python =
    """from abc import ABC, abstractmethod
      |
      |class Animal(ABC):
      |    name: str
      |
      |    def __init__(self, name: str):
      |        self.name = name
      |
      |    @abstractmethod
      |    def sound(self, times: int) -> str:
      |        pass
      |
      |    def show(self):
      |        print(self.name + ": " + self.sound(2))
      |
      |class Pet(Animal):
      |    def home(self) -> str:
      |        return "house"
      |
      |class Cat(Pet):
      |    def sound(self, times: int) -> str:
      |        return "Meow" * times
      |
      |cat: Animal = Cat("Mia")
      |cat.show()
      |""".stripMargin

  private def tree(source: String, language: ProgrammingLanguage): BeExpression =
    ProgrammingState.fromRaw(source, language).toBeExpression.expression

  private def reasons(source: String, language: ProgrammingLanguage): Seq[UnsupportedReason] =
    ProgramAnalysis.of(ProgrammingState.fromRaw(source, language)).diagnostics.map(_.kind).collect { case DiagnosticKind.Unsupported(reason) => reason }

  private def assertHas(code: String, parts: String*): Unit = parts.foreach(part => assert(code.contains(part), s"$part\n$code"))

  private def java(members: String, rest: String = ""): String = s"abstract class A {\n$members\n}\n$rest"

  private def inPython(members: String, rest: String = ""): String =
    s"from abc import ABC, abstractmethod\n\nclass A(ABC):\n$members\n$rest"

  test("an abstract method has no body in the tree, also when it is saved") {
    val program = tree(python, Python)
    assertEquals(program.subtree.collect { case BeFunctionWithoutBody(signature) => signature.name.spelling() }, Seq("sound"))
    assertEquals(JsonText.read[BeExpression](JsonText.write[BeExpression](program)), program)
  }

  test("abstract classes are written in Java and in Python, and read from there as the same program") {
    val state = ProgrammingState.fromRaw(python, Python).toBeExpression
    val inJava = state.toJavaCode
    assertHas(inJava, "abstract class Animal {", "public abstract String sound(int times);", "abstract class Pet extends Animal {", "\nclass Cat extends Pet {")
    val again = ProgrammingState.fromRaw(inJava, Java).toBeExpression.toPythonCode
    assertHas(state.toPythonCode, "from abc import ABC, abstractmethod", "class Animal(ABC):", "    @abstractmethod\n    def sound(self, times: int) -> str:\n        pass",
      "class Pet(Animal):", "class Cat(Pet):")
    assertHas(again, "from abc import ABC, abstractmethod", "class Animal(ABC):", "    @abstractmethod\n    def sound(self, times: int) -> str:\n        pass",
      "class Pet(Animal):", "class Cat(Pet):")
    assertEquals(reasons(python, Python) ++ reasons(inJava, Java), Nil)
  }

  test("Python: a class deriving from one that is not abstract marks itself, and a method says it has no code in several ways") {
    val source = "from abc import ABC, abstractmethod\n\nclass A:\n    pass\n\nclass B(A, ABC):\n    @abstractmethod\n    def f(self):\n        \"\"\"Does it.\"\"\"\n" +
      "\n    @abstractmethod\n    def g(self):\n        ...\n"
    assertEquals(reasons(source, Python), Nil)
    assertHas(ProgrammingState.fromRaw(source, Python).toBeExpression.toPythonCode, "class B(A, ABC):", "def f(self):\n        pass", "def g(self):\n        pass")
  }

  test("an abstract method without hints takes the types of the methods overriding it") {
    val source = inPython("    @abstractmethod\n    def f(self, x):\n        pass\n", "class B(A):\n    def f(self, x):\n        return x + 1\n\nprint(B().f(2))\n")
    assertHas(ProgrammingState.fromRaw(source, Python).toBeExpression.toJavaCode, "public abstract int f(int x);", "public int f(int x) {")
  }

  test("a class called abstract without an abstract method is written without that, and says so") {
    def found(source: String, language: ProgrammingLanguage) =
      Seq(ProgrammingState.fromRaw(source, language)).collect { case text: ProgrammingStateTextBased => text }
        .flatMap(ProgrammingStateConverter.read(_).orThrow.appliedPatterns).map(_.patternId.value).filter(_.endsWith("abstract-without-methods-left-out"))

    assertEquals(found("abstract class A {\n}\n", Java), Seq("java-abstract-without-methods-left-out"))
    assertEquals(found(inPython("    pass"), Python), Seq("python-abstract-without-methods-left-out"))
    assertEquals(found(python, Python), Nil)
  }

  test("a program's own class ABC is no mark of an abstract class, and Python's keeps its name") {
    val own = "class ABC:\n    def f(self) -> int:\n        return 1\n\nclass A(ABC):\n    pass\n\nprint(A().f())\n"
    assertEquals(reasons(own, Python), Nil)
    assert(ProgrammingState.fromRaw(own, Python).toBeExpression.toJavaCode.contains("class A extends ABC {"))
    assertEquals(reasons("class ABC:\n    pass\n\nclass B:\n    pass\n\nclass A(B, ABC):\n    pass\n", Python), Seq(UnsupportedReason.OneSuperclass))
    val python = ProgrammingState.fromRaw("abstract class ABC { abstract int f(); }\nclass B extends ABC { int f() { return 1; } }", Java).toBeExpression.toPythonCode
    assert(python.contains("class ABC_(ABC):") && python.contains("class B(ABC_):"), python)
  }

  test("each module's own classes and imports say whether its ABC marks an abstract class") {
    def derived(modules: (String, String)*) =
      ProgrammingStateTextBased(modules.toVector.map((path, text) => TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)), Set.empty)
        .toBeExpression.expression.subtree.collect { case defined: BeDefineClass => defined.name.spelling() -> defined.superclass.nonEmpty }.toMap

    val base = "base.py" -> "class ABC:\n    def g(self) -> int:\n        return 1\n"
    val f = "    @abstractmethod\n    def f(self) -> int:\n        pass\n"
    assertEquals(derived(base, "main.py" -> "from base import ABC\n\nclass A(ABC):\n    pass\n").get("A"), Some(true))
    assertEquals(derived(base, "main.py" -> s"from abc import ABC, abstractmethod\n\nclass A(ABC):\n$f").get("A"), Some(false))
  }

  test("what no language runs as an abstract class is unsupported, with its reason") {
    val f = "    abstract void f();"
    Seq(
      "class A {\n    abstract void f();\n}" -> UnsupportedReason.AbstractMethodOpen("A", "f"),
      java(f, "class B extends A { }") -> UnsupportedReason.AbstractMethodOpen("B", "f"),
      java("    abstract void f() { }") -> UnsupportedReason.AbstractMethodWithBody("f"),
      java("    private abstract void f();") -> UnsupportedReason.AbstractNotOverridable("f"),
      java("    void f();") -> UnsupportedReason.MethodsWithoutBody,
      java(f, "class Main {\n    public static void main(String[] args) {\n        A a = new A();\n    }\n}") -> UnsupportedReason.AbstractObject("A", "f"),
      java(f, "class B extends A {\n    void f() {\n        super.f();\n    }\n}") -> UnsupportedReason.SuperMethodAbstract("f")
    ).foreach((source, reason) => assertEquals(reasons(source, Java), Seq(reason), source))
    val g = "    @abstractmethod\n    def f(self):\n"
    Seq(
      s"class A:\n$g        pass\n" -> UnsupportedReason.AbstractMethodOpen("A", "f"),
      inPython(s"$g        print(1)\n") -> UnsupportedReason.AbstractMethodWithBody("f"),
      inPython("    @abstractmethod\n    def __init__(self):\n        pass\n") -> UnsupportedReason.AbstractNotOverridable("__init__"),
      inPython("    @abstractmethod\n    def __f(self):\n        pass\n") -> UnsupportedReason.AbstractNotOverridable("__f"),
      inPython(s"$g        pass\n", "a = A()\n") -> UnsupportedReason.AbstractObject("A", "f"),
      inPython(s"$g        pass\n", "class B(A):\n    def f(self):\n        super().f()\n") -> UnsupportedReason.SuperMethodAbstract("f"),
      "class B:\n    pass\n\nclass A(B, C):\n    pass\n" -> UnsupportedReason.OneSuperclass
    ).foreach((source, reason) => assertEquals(reasons(source, Python), Seq(reason), source))
  }
}
