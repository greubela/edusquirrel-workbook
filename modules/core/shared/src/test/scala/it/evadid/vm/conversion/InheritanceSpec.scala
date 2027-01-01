package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.core.util.io.JsonText
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeReference}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.code.usage.{BeFunctionCall, BeSuperInstance}
import it.evadid.vm.diagnostics.{DiagnosticKind, UnsupportedReason}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite

/** Classes deriving from a class of the program, in the shared tree, Java and Python. */
class InheritanceSpec extends FunSuite {
  private val python =
    """class Animal:
      |    def __init__(self, name: str):
      |        self.name = name
      |
      |    def sound(self) -> str:
      |        return "..."
      |
      |    def show(self):
      |        print(self.name + ": " + self.sound())
      |
      |class Cat(Animal):
      |    def sound(self) -> str:
      |        return "Meow"
      |
      |class Dog(Animal):
      |    def __init__(self, name: str, age: int):
      |        super().__init__(name)
      |        self.age = age
      |
      |    def sound(self) -> str:
      |        return "Woof after " + super().sound()
      |
      |animals = [Cat("Mia"), Dog("Rex", 3)]
      |for animal in animals:
      |    animal.show()
      |""".stripMargin

  private def tree(source: String, language: ProgrammingLanguage): BeExpression =
    ProgrammingState.fromRaw(source, language).toBeExpression.expression

  private def classes(expression: BeExpression): Map[String, BeDefineClass] =
    expression.subtree.collect { case owner: BeDefineClass => owner.name.getNameIn(English, it.evadid.vm.naming.NamingStyle.CamelCase).capitalize -> owner }.toMap

  /** The reasons `source` is unsupported for, in source order. */
  private def reasons(source: String, language: ProgrammingLanguage): Seq[UnsupportedReason] =
    ProgramAnalysis.of(ProgrammingState.fromRaw(source, language)).diagnostics.map(_.kind).collect { case DiagnosticKind.Unsupported(reason) => reason }

  private def assertHas(code: String, parts: String*): Unit = parts.foreach(part => assert(code.contains(part), s"$part\n$code"))

  private def reference(name: String) = BeReference.OfClass(BeEntityName.fromCodeString(name))

  test("a class names its superclass and holds only what it adds; super is a receiver of its own") {
    val program = tree(python, Python)
    assert(!program.subtree.exists(_.isInstanceOf[BeExpressionUnsupported]), program.toString)
    val dog = classes(program)("Dog")
    assertEquals(dog.superclass, Some(reference("Animal")))
    assertEquals(dog.attributes.map(_.signature.name.universalInterpretation()), List("age"))
    val calls = dog.subtree.collect { case call@BeFunctionCall(_, _, Some(_: BeSuperInstance)) => call }
    assert(calls.forall(_.signature.owner.contains(reference("Animal"))), calls)
    assertEquals(calls.map(_.callsSuperConstructor), Seq(true, false))
  }

  test("a program that inherits is the same tree read from JSON") {
    val program = tree(python, Python)
    assertEquals(JsonText.read[BeExpression](JsonText.write(program)), program)
  }

  test("Java is written with extends, super and @Override; a class made as its superclass gets a constructor") {
    val code = ProgrammingState.fromRaw(python, Python).toJavaCode
    assertHas(code, "class Cat extends Animal {\n    public Cat(String name) {\n        super(name);\n    }\n\n    @Override\n    public String sound() {",
      "class Dog extends Animal {\n    public int age;\n\n    public Dog(String name, int age) {\n        super(name);\n        this.age = age;",
      "return \"Woof after \" + super.sound();", "List<Animal> animals")
    assertEquals(ProgrammingState.fromRaw(code, Java).toBeExpression.toJavaCode, code)
  }

  test("Java reads inherited fields, methods and static members without this, and its silent super()") {
    val code = ProgrammingState.fromRaw(
      """class Account {
        |    private int number;
        |    protected int balance = 10;
        |    static int count = 0;
        |    Account() { count++; }
        |    void pay(int amount) { balance += amount; }
        |}
        |class Savings extends Account {
        |    java.util.ArrayList<Integer> paid = new java.util.ArrayList<>();
        |    Savings() { number = 1; }
        |    private int number;
        |    void add() {
        |        pay(balance / 2);
        |        balance = balance + count;
        |    }
        |}
        |class Main {
        |    public static void main(String[] args) {
        |        Account account = new Savings();
        |        account.pay(3);
        |    }
        |}""".stripMargin, Java).toPythonCode
    assertHas(code, "class Savings(Account):", "super().__init__()\n        self.paid = []\n        self.__number = 1",
      "self.pay(int(self._balance / 2))", "self._balance = self._balance + Account.count", "account: Account = Savings()")
  }

  test("the superclass is written before the classes deriving from it") {
    val code = ProgrammingState.fromRaw("class B extends A { }\nclass A { }\n", Java).toPythonCode
    assert(code.indexOf("class A:") >= 0 && code.indexOf("class A:") < code.indexOf("class B(A):"), code)
  }

  test("a method and those overriding it have one type for each parameter and the result") {
    val code = ProgrammingState.fromRaw(
      """class Shape:
        |    def area(self):
        |        return 0
        |    def show(self, text):
        |        print(text)
        |class Square(Shape):
        |    def __init__(self, side):
        |        self.side = side
        |    def area(self):
        |        return self.side * 0.5
        |    def show(self, text):
        |        super().show(text)
        |Square(2.0).show("a")
        |""".stripMargin, Python).toJavaCode
    assertHas(code, "public double area() {\n        return 0.0;", "@Override\n    public double area()", "public void show(String text) {\n        System.out.println(text)",
      "@Override\n    public void show(String text)", "public Square(double side)")
  }

  test("a constructor without the superclass's call gets it, reported as its language writes it, and needs it written where it takes values") {
    val code = ProgrammingState.fromRaw("class A:\n    def f(self):\n        pass\nclass B(A):\n    def __init__(self):\n        self.x = 1\n", Python)
    assertHas(code.toBeExpression.toPythonCode, "def __init__(self):\n        super().__init__()\n        self.x = 1")
    val running = ProgrammingState.fromRaw("class A:\n    def __init__(self):\n        self.y = 1\nclass B(A):\n    def __init__(self):\n        self.x = 1\n", Python)
    assertHas(running.toBeExpression.toPythonCode, "def __init__(self):\n        super().__init__()\n        self.x = 1")
    assertHas(running.toJavaCode, "public B() {\n        super();\n        this.x = 1;")

    def reported(state: ProgrammingState) = Seq(state).collect { case text: ProgrammingStateTextBased => text }
      .flatMap(ProgrammingStateConverter.read(_).orThrow.appliedPatterns)
      .filter(_.patternId.value.endsWith("super-constructor-written")).map(_.description)

    val call = Messages.code("super().__init__()")
    assertEquals(reported(code).toList, List(Messages("SuperConstructorWritten", call)))
    assertEquals(reported(running).toList, List(Messages("SuperConstructorRuns", call, Messages.code("A"))))
    val silent = ProgrammingState.fromRaw("class A { int y; A() { y = 1; } }\nclass B extends A { B() { y = 2; } }", Java)
    assertEquals(reported(silent).toList, List(Messages("SuperConstructorWritten", Messages.code("super();"))))
    val explicit = silent.toBeExpression.toJavaCode
    assertHas(explicit, "class A {\n    int y;\n\n    A() {\n        this.y = 1;", "B() {\n        super();\n        this.y = 2;")
    assertEquals(reported(ProgrammingState.fromRaw(explicit, Java)).toList, Nil)
    assertEquals(ProgrammingState.fromRaw(explicit, Java).toBeExpression.toJavaCode, explicit)
    assertEquals(reasons("class A:\n    def __init__(self, y: int):\n        self.y = y\nclass B(A):\n    def __init__(self):\n        self.x = 1\n", Python),
      Seq(UnsupportedReason.SuperConstructorMissing))
    assertEquals(reasons("class A { int y; A(int y) { this.y = y; } }\nclass B extends A { B() { } }", Java), Seq(UnsupportedReason.SuperConstructorMissing))
  }

  test("inheriting otherwise is unsupported, with the reason, as are classes deriving from such a class") {
    val animal = "class A:\n    x: int = 1\n    def f(self, a: int) -> int:\n        return a\n"
    Seq(
      "class B(A):\n    x: int = 2\n" -> Seq(UnsupportedReason.AttributeRedeclared("x")),
      "class B(A):\n    def f(self) -> int:\n        return 1\nclass C(B):\n    pass\n" ->
        Seq(UnsupportedReason.OverridesOtherwise("f"), UnsupportedReason.SuperclassUnknown("B")),
      "class B(A):\n    def f(self, a: str) -> int:\n        return 1\n" -> Seq(UnsupportedReason.OverridesOtherwise("f")),
      "class B(A):\n    def f(self, a: int) -> str:\n        return \"\"\n" -> Seq(UnsupportedReason.OverridesOtherwise("f")),
      "class B(A):\n    def __init__(self):\n        self.y = 1\n        super().__init__()\n" -> Seq(UnsupportedReason.SuperConstructorFirst),
      "class B(Exception):\n    pass\n" -> Seq(UnsupportedReason.SuperclassUnknown("Exception")),
      "class B(C):\n    pass\nclass C(B):\n    pass\n" -> Seq(UnsupportedReason.SuperclassUnknown("C"), UnsupportedReason.SuperclassUnknown("B")),
      "class B(A, C):\n    pass\n" -> Seq(UnsupportedReason.OneSuperclass)
    ).foreach((source, expected) => assertEquals(reasons(animal + source, Python), expected, source))
    val java = "class A { private int x = 1; void f() { } }\n"
    Seq(
      "class B extends A { @Override void g() { } }" -> Seq(UnsupportedReason.OverridesNothing("g")),
      "class B extends A { protected void f() { } }" -> Seq(UnsupportedReason.OverridesOtherwise("f")),
      "class B extends A implements Runnable { }" -> Seq(UnsupportedReason.Interfaces)
    ).foreach((source, expected) => assertEquals(reasons(java + source, Java), expected, source))
  }

  test("a method returning nothing stays so, whatever one overriding it returns") {
    Seq("pass" -> "return 0.5", "return 0.5" -> "pass").foreach { (first, second) =>
      val source = s"class Shape:\n    def area(self):\n        $first\nclass Square(Shape):\n    def area(self):\n        $second\n"
      assertEquals(reasons(source, Python), Seq(UnsupportedReason.OverridesOtherwise("area")), source)
    }
  }

  test("a class refused for its types is not reported as getting the superclass's constructor call") {
    val source = "class A:\n    def f(self, a: int) -> int:\n        return a\n" +
      "class B(A):\n    def __init__(self):\n        self.y = 1\n    def f(self, a: str) -> int:\n        return 1\n"
    val state = ProgrammingStateTextBased.fromRaw(source, Python)
    val patterns = ProgrammingStateConverter.read(state).orThrow.appliedPatterns.map(_.patternId.value)
    assert(!patterns.exists(_.contains("super-constructor")), patterns)
    assertEquals(reasons(source, Python), Seq(UnsupportedReason.OverridesOtherwise("f")))
  }

  test("a dictionary of objects of several classes holds their nearest common superclass") {
    val source = "class Animal:\n    def sound(self) -> str:\n        return \"\"\nclass Cat(Animal):\n    pass\nclass Dog(Animal):\n    pass\n" +
      "print({\"a\": Cat(), \"b\": Dog()}[\"a\"].sound())\n"
    assertEquals(reasons(source, Python), Nil)
  }

  test("members the shared tree spells like inherited ones are unsupported") {
    val methods = "class A:\n    def getName(self) -> str:\n        return \"a\"\nclass B(A):\n    def get_name(self) -> str:\n        return \"b\"\n"
    assertEquals(reasons(methods, Python), Seq(UnsupportedReason.MembersSpelledAlike("B", "getName", "get_name")))
    val fields = "class A { int myName = 1; }\nclass B extends A { int my_name = 2; }"
    assertEquals(reasons(fields, Java), Seq(UnsupportedReason.MembersSpelledAlike("B", "myName", "my_name")))
  }

  test("one overload of several is overridden, and Python writes it under the overridden one's name") {
    val start = "class A { void f(int a) { } void f(int a, int b) { } }\n"
    val main = "\nclass Main { public static void main(String[] args) { A a = new B(); a.f(1); a.f(1, 2); } }"
    Seq("void f(int a)" -> "def f(self, a: int)", "void f(int a, int b)" -> "def f_2(self, a: int, b: int)").foreach { (method, written) =>
      val state = ProgrammingState.fromRaw(s"${start}class B extends A { @Override $method { } }$main", Java)
      assertHas(state.toBeExpression.toPythonCode, s"class B(A):\n    $written", "a.f(1)", "a.f_2(1, 2)")
    }
  }

  test("super() is a receiver only, and its constructor takes no named arguments") {
    val source = "class A:\n    def __init__(self, n: int):\n        self.n = n\nclass B(A):\n"
    assertEquals(reasons(source + "    def g(self):\n        p = super()\n", Python), Seq(UnsupportedReason.Construct("super()")))
    assertEquals(reasons(source + "    def __init__(self, n: int):\n        super().__init__(n=n)\n", Python), Seq(UnsupportedReason.Construct("n=n")))
  }

  test("an inherited static attribute is the superclass's; Python assigns it only there") {
    val java = "class A { static int n = 0; }\nclass B extends A { }\nclass Main { public static void main(String[] args) { B.n = 3; System.out.println(B.n); } }"
    assertHas(ProgrammingState.fromRaw(java, Java).toBeExpression.toPythonCode, "A.n = 3", "print(A.n)")
    val python = "class A:\n    n: ClassVar[int] = 0\nclass B(A):\n    pass\n"
    assertEquals(reasons(python + "A.n = 2\nprint(B.n)\n", Python), Nil)
    assertEquals(tree(python + "B.n = 2\n", Python).subtree.collect { case part: BeExpressionUnsupported => part.reason }.toList,
      List(UnsupportedReason.UnknownMember("B.n")))
  }

  test("a private attribute of the superclass is unknown to the classes deriving from it") {
    val source = "class A { private int x = 1; }\nclass B extends A { int g() { return this.x; } }"
    assertEquals(tree(source, Java).subtree.collect { case part: BeExpressionUnsupported => part.reason }.toList, List(UnsupportedReason.UnknownAttribute))
  }

  test("a superclass of another file is found, in any order of the files") {
    def program(language: ProgrammingLanguage, format: ModuleFormat, files: (String, String)*) = ProgrammingStateTextBased(
      files.map((name, text) => TextBasedProgramModule(ModuleIdPathBased(name), format, text)).toVector, Set.empty)

    val fromPython = program(Python, ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source),
      "main.py" -> "from cat import Cat\nCat(\"Mia\").show()\n", "cat.py" -> "from animal import Animal\nclass Cat(Animal):\n    pass\n",
      "animal.py" -> "class Animal:\n    def __init__(self, name: str):\n        self.name = name\n    def show(self):\n        print(self.name)\n")
    assertHas(fromPython.toJavaCode, "class Cat extends Animal {\n    public Cat(String name) {\n        super(name);")
    val fromJava = program(Java, ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source),
      "Cat.java" -> "class Cat extends Pet {\n    Cat() { super(\"Mia\"); }\n}\n", "Main.java" -> "class Main {\n    public static void main(String[] args) {\n        new Cat().show();\n    }\n}\n",
      "Pet.java" -> "class Pet {\n    String name;\n    Pet(String name) { this.name = name; }\n    void show() { System.out.println(name); }\n}\n")
    assertHas(fromJava.toPythonCode, "class Pet:", "print(self.name)\n\nclass Cat(Pet):\n    def __init__(self):\n        super().__init__(\"Mia\")")
  }
}
