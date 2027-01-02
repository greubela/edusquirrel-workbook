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

  test("Java: the outermost class reaches private members of the classes in it, which other languages write open") {
    def nested(members: String, main: String) =
      s"public class Main {\n    static class Pet {\n        $members\n    }\n    public static void main(String[] args) {\n        $main\n    }\n}\n"

    val read = nested("private String name = \"Mia\"; private int age = 1; int next() { return age + 1; }", "Pet pet = new Pet(); System.out.println(pet.name);")
    assertEquals(unsupported(read, Java), Nil)
    val state = ProgrammingState.fromRaw(read, Java).toBeExpression
    assert(state.toPythonCode.contains("print(pet.name)") && state.toPythonCode.contains("self.__age + 1"), state.toPythonCode)
    assert(state.toJavaCode.contains("    String name = \"Mia\";") && state.toJavaCode.contains("private int age = 1;"), state.toJavaCode)
    assertEquals(unsupported(nested("int x; private Pet() { x = 1; } private int f() { return x; }", "Pet pet = new Pet(); int y = pet.f();"), Java), Nil)
  }

  test("the reason stays with what follows a private member, and a refused call as written") {
    assertEquals(unsupported(javaMain("int length = pet.name.length();"), Java), Seq("pet.name.length()" -> PrivateMember("name", "Pet")))
    assertEquals(unsupported(pythonPet + "print(pet.__name.upper())\n", Python), Seq("pet.__name.upper()" -> PrivateMember("__name", "Pet")))
    assertEquals(unsupported("class A { int x; private A() { x = 1; } }\nclass B extends A { B() { super(); } }", Java).map(_._1), Seq("super()"))
  }

  test("Python: a member is used by its name as written, prefix included") {
    assertEquals(unsupported(pythonPet + "print(pet.kind)\n", Python), Seq("pet.kind" -> UnsupportedReason.UnknownAttribute))
    assertEquals(unsupported(pythonPet + "pet.secret()\n", Python), Seq("pet.secret()" -> UnsupportedReason.NoMethod("Pet", "secret")))
    assertEquals(unsupported("class Pet:\n    def __init__(self):\n        self.__age = 1\n\n    def f(self):\n        print(self.age)\n", Python),
      Seq("self.age" -> UnsupportedReason.UnknownAttribute))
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

  test("Java: an attribute and a method of one name need different visibilities, as Python has one place for both") {
    assertEquals(unsupported("class A { int size = 1; int size() { return size; } }", Java).map(_._2), Seq(MembersSpelledAlike("A", "size", "size()")))
    assertEquals(unsupported("class A { int size = 1; }\nclass B extends A { int size() { return 2; } }", Java).map(_._2), Seq(MembersSpelledAlike("B", "size", "size()")))
    assertEquals(unsupported("class A { int maxSize = 1; int MaxSize() { return 1; } }", Java).map(_._2), Seq(MembersSpelledAlike("A", "maxSize", "MaxSize()")))
    assertEquals(unsupported("class A { private int size = 1; int size() { return size; } }", Java), Nil)
    // Where opening a private attribute would make the two meet, only its use is refused.
    val nested = "public class Main {\n    static class A { private int size = 1; }\n    static class B extends A { int size() { return 2; } }\n" +
      "    public static void main(String[] args) { A a = new A(); System.out.println(a.size); }\n}\n"
    assertEquals(unsupported(nested, Java), Seq("a.size" -> PrivateMember("size", "A")))
  }

  test("a message without a place of its own is at its statement, here the condition's if") {
    val source = "class Pet:\n    def __init__(self, name: str):\n        self.__name = name\n\npet = Pet(\"Mia\")\nprint(pet.__name)\nif pet.__name == \"Mia\":\n    pet.run()\n"
    val diagnostics = ProgramAnalysis.of(ProgrammingState.fromRaw(source, Python)).diagnostics
    assertEquals(diagnostics.map(found => found.location.map(_.span.startLine) -> found.subject),
      Seq(Some(6) -> "pet.__name", Some(7) -> "pet.__name", Some(8) -> "pet.run()"))
    assertEquals(diagnostics.map(_.location.exists(at => at.span.start == at.span.end)), Seq(true, true, false),
      "only the call is a statement of its own, whose code the message names")
    // The point is on the statement's first line, a branch's on the branch's.
    val longer = "class Pet:\n    def __init__(self):\n        self.__age = 1\n\npet = Pet()\nprint(\n    pet.__age)\nif 1 > 2:\n    print(1)\nelif pet.__age > 2:\n    print(2)\n"
    assertEquals(ProgramAnalysis.of(ProgrammingState.fromRaw(longer, Python)).diagnostics.flatMap(_.location.map(_.span.startLine)), Seq(6, 10))
    // An unknown name that is part of another one's text hides nothing.
    val similar = ProgramAnalysis.of(ProgrammingState.fromRaw(source.replace("pet.run()", "name()"), Python)).diagnostics
    assertEquals(similar.map(_.subject), Seq("name", "pet.__name", "pet.__name"))
  }
}
