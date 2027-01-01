package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.MapTexts.english
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression}
import munit.FunSuite

/** Readable code the shared expression cannot represent converts with the smallest statement or expression that has no
  * shared form as an unsupported part; unreadable syntax is an unparsable part. The syntax tree keeps the program as
  * written; the stages after it (lowering and binding) decide what has no shared form.
  */
class UnsupportedPartsSpec extends FunSuite {
  private def parts(expression: ProgrammingStateBeExpression) =
    expression.expression.subtree.collect { case part: BeExpressionUnsupported => part.originalSource -> part.reason.english }.toList

  private def java(source: String) = parts(ProgrammingState.fromRaw(source, Java).toBeExpression)

  private def module(members: String, body: String) =
    s"class Main {\n$members\n    public static void main(String[] args) {\n$body\n    }\n}\n"

  private def assertParts(found: List[(String, String)], expected: (String, String)*): Unit = {
    assertEquals(found.map(_._1), expected.map(_._1).toList)
    found.zip(expected).foreach { case ((_, reason), (_, part)) => assert(reason.contains(part), s"$reason should mention $part") }
  }

  test("a local hiding a module field is unsupported where it is declared and used") {
    assertParts(java(module("    static int n = 7;", "        int n = 5;\n        System.out.println(n);\n        System.out.println(Main.n);")),
      "int n = 5;" -> "hides a module field", "n" -> "hides a module field", "Main.n" -> "hides a module field")
  }

  test("program arguments are unsupported where they are used; the rest of the class converts") {
    assertParts(java(module("", "        for (String word : args) { System.out.println(word); }\n        System.out.println(1);")),
      "args" -> "Program arguments")
  }

  test("helper methods main of as many parameters are unsupported; the start and helpers of other numbers of parameters convert") {
    val overloaded = "class Main {\n    static void main(int a) { }\n    static void main(double b) { }\n    static void main() { }\n" +
      "    public static void main(String[] args) { System.out.println(1); }\n}\n"
    assertParts(java(overloaded), "static void main(int a) { }" -> "an overload with as many parameters",
      "static void main(double b) { }" -> "an overload with as many parameters")
  }

  test("a static member declared by two classes with a start is unsupported in the later one") {
    val two = "class Main {\n    static int n = 1;\n    public static void main(String[] args) { System.out.println(n); }\n}\n" +
      "class Other {\n    static int n = 2;\n    public static void main(String[] args) { System.out.println(2); }\n}\n"
    assertParts(java(two), "static int n = 2;" -> "several classes with a main method")
  }

  test("instance members beside static ones in the program's class are unsupported members") {
    assertParts(java(module("    int size;\n    void grow() { size++; }", "        System.out.println(1);")),
      "int size;" -> "Instance members", "void grow() { size++; }" -> "Instance members")
  }

  test("types and arrays without a shared form are unsupported at their declaration or creation") {
    assertParts(java(module("    static int count(char c) { return 1; }", "        String[] names = new String[2];\n        System.out.println(1);")),
      "static int count(char c) { return 1; }" -> "char", "new String[2]" -> "explicit initial items")
  }

  test("a loop over toCharArray converts; what its variable needs Java's char for is unsupported where it stands") {
    val loop = module("    static int code(int c) { return c; }", """        int n = 0;
      |        for (char c : "ab".toCharArray()) {
      |            System.out.println(c + 1);
      |            n = (int) c;
      |            int digit = c - '0';
      |            if (c == 97) System.out.println(c + 'b');
      |            n = code(c);
      |            c = 'x';
      |            c++;
      |            System.out.println("" + c);
      |        }""".stripMargin)
    assertParts(java(loop), Seq("c", "c", "c", "c", "c", "c", "'x'", "c++").map(_ -> "char")*)
    val own = "class Box {\n    String toCharArray() { return \"\"; }\n}\n" + module("", "        for (char c : \"a\".toCharArray()) { System.out.println(c); }")
    assertParts(java(own), "for (char c : \"a\".toCharArray()) { System.out.println(c); }" -> "char")
  }

  test("calls that cannot be bound keep their source") {
    val classes = "class Box {\n    int size;\n    void grow() { }\n    static Box make() { return new Box(); }\n}\n"
    val found = java(classes + module("", "        Box box = Box.make();\n        box.shrink();\n        Box.grow();\n" +
      "        box.grow(3);"))
    assertParts(found, "box.shrink()" -> "has no method shrink", "Box.grow()" -> "needs an object",
      "box.grow(3)" -> "expects 0 arguments")
  }

  test("a Python method without self is static; a constructor without self is an unsupported class") {
    val static = ProgrammingState.fromRaw("class Box:\n    def grow(size):\n        print(size)\n\nBox.grow(1)\n", Python).toBeExpression
    assertParts(parts(static))
    assert(static.toPythonCode.contains("    @staticmethod\n    def grow(size"), static.toPythonCode)
    val state = ProgrammingState.fromRaw("class Box:\n    def __init__(size):\n        pass\n\nprint(1)\n", Python)
    assertParts(parts(state.toBeExpression), "class Box:\n    def __init__(size):\n        pass" -> "needs self as its first parameter")
    assert(state.toBeExpression.toPythonCode.contains("print(1)"))
  }

  test("unreadable Java is an unparsable part, never an unsupported one") {
    val program = ProgrammingState.fromRaw(module("", "        System.out.println(1"), Java).toBeExpression
    assert(program.expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]), program.expression.toString)
    assertEquals(parts(program), Nil)
  }

  test("a function main beside a class Main stays the function") {
    val python = ProgrammingState.fromRaw("class Main:\n    pass\n\ndef main():\n    print(1)\n\nmain()\n", Python).toBeExpression.toPythonCode
    assert(python.linesIterator.map(_.trim).contains("main()") && !python.contains("Main()"), python)
  }
}
