package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.diagnostics.UnsupportedReason.{MembersSpelledAlike, PrivateMember}
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

/** Private members used inside and outside their class, and Python members that differ in their prefix alone. */
class PrivateMembersSpec extends FunSuite {
  private val javaPet =
    """class Pet {
      |    private String name;
      |    int age;
      |    private int secret() { return 1; }
      |    static String nameOf(Pet pet) { return pet.name; }
      |    boolean sameAs(Pet other) { return other.name == this.name && other.secret() == secret(); }
      |}
      |""".stripMargin

  private val pythonPet =
    """class Pet:
      |    def __init__(self, name: str):
      |        self.__name = name
      |        self._kind = "pet"
      |
      |    def name(self) -> str:
      |        return self.__name
      |
      |    def __secret(self):
      |        print(1)
      |
      |pet = Pet("Mia")
      |""".stripMargin

  private def unsupported(source: String, language: ProgrammingLanguage): Seq[(String, UnsupportedReason)] =
    ProgrammingState.fromRaw(source, language).toBeExpression.expression.subtree.collect {
      case part: BeExpressionUnsupported => part.originalSource.linesIterator.next() -> part.reason
    }

  private def javaMain(statement: String): String =
    s"${javaPet}public class Main { public static void main(String[] args) { Pet pet = new Pet(); $statement } }"

  test("Java: private members are usable in their class alone, also on other objects and in static methods") {
    assertEquals(unsupported(javaMain("int age = pet.age; String name = Pet.nameOf(pet);"), Java), Nil)
    assertEquals(unsupported(javaMain("String name = pet.name;"), Java), Seq("pet.name" -> PrivateMember("name", "Pet")))
    assertEquals(unsupported(javaMain("pet.name = \"Mia\";"), Java), Seq("pet.name = \"Mia\";" -> PrivateMember("name", "Pet")))
    assertEquals(unsupported(javaMain("int secret = pet.secret();"), Java), Seq("pet.secret()" -> PrivateMember("secret", "Pet")))
  }

  test("Java: a subclass does not reach private members, and a private constructor is its class's own") {
    assertEquals(unsupported(javaPet + "class Cat extends Pet { String a() { return this.name; } int b() { return super.secret(); } }", Java),
      Seq("this.name" -> PrivateMember("name", "Pet"), "super.secret()" -> PrivateMember("secret", "Pet")))
    val single = "class One { int x; private One() { x = 1; } static One make() { return new One(); } }\n"
    assertEquals(unsupported(single + "public class Main { public static void main(String[] args) { One a = One.make(); One b = new One(); } }", Java),
      Seq("new One()" -> PrivateMember("One", "One")))
  }

  test("Python: names with two underscores are private, names with one stay usable") {
    assertEquals(unsupported(pythonPet + "print(pet._kind)\npet._kind = \"cat\"\n", Python), Nil)
    assertEquals(unsupported(pythonPet + "print(pet.__name)\n", Python), Seq("pet.__name" -> PrivateMember("__name", "Pet")))
    assertEquals(unsupported(pythonPet + "pet.__name = \"Tom\"\n", Python), Seq("pet.__name = \"Tom\"" -> PrivateMember("__name", "Pet")))
    assertEquals(unsupported(pythonPet + "pet.__secret()\n", Python), Seq("pet.__secret()" -> PrivateMember("__secret", "Pet")))
  }

  test("Python: a public method named like a private attribute keeps its visibility") {
    val state = ProgrammingState.fromRaw(pythonPet + "print(pet.name())\n", Python).toBeExpression
    assert(state.toPythonCode.contains("def name(self) -> str:\n        return self.__name"), state.toPythonCode)
    assert(state.toPythonCode.contains("print(pet.name())"), state.toPythonCode)
    assert(state.toJavaCode.contains("public String name() {\n        return this.name;"), state.toJavaCode)
  }

  test("Python: two attributes that differ in their prefix alone are refused, also an inherited one") {
    val both = "class Pet:\n    def __init__(self):\n        self.name = 1\n        self.__name = 2\n"
    assertEquals(unsupported(both, Python), Seq("class Pet:" -> MembersSpelledAlike("Pet", "name", "__name")))

    def derived(inherited: String) = s"class Pet:\n    def __init__(self):\n        self.$inherited = 1\n\nclass Cat(Pet):\n" +
      "    def __init__(self):\n        super().__init__()\n        self.__name = 2\n"

    assertEquals(unsupported(derived("name"), Python), Seq("class Cat(Pet):" -> MembersSpelledAlike("Cat", "name", "__name")))
    assertEquals(unsupported(derived("__name"), Python), Nil)
  }

  test("a message without a place of its own is at its statement, here the condition's if") {
    val source = "class Pet:\n    def __init__(self, name: str):\n        self.__name = name\n\npet = Pet(\"Mia\")\nprint(pet.__name)\nif pet.__name == \"Mia\":\n    pet.run()\n"
    val diagnostics = ProgramAnalysis.of(ProgrammingState.fromRaw(source, Python)).diagnostics
    assertEquals(diagnostics.map(found => found.location.map(_.span.startLine) -> found.subject),
      Seq(Some(6) -> "pet.__name", Some(7) -> "pet.__name", Some(8) -> "pet.run()"))
  }
}
