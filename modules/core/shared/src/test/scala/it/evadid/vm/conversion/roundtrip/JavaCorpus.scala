package it.evadid.vm.conversion.roundtrip

import it.evadid.vm.conversion.roundtrip.RoundTripCase.*

/** Short Java programs, one construct each: everything the shared expression represents, and what it does not. */
object JavaCorpus {
  /** A class Main whose `main` holds `lines`, after the class's other `members`. */
  private def main(lines: String*): String = withMembers()(lines *)

  private def withMembers(members: String*)(lines: String*): String =
    "public class Main {\n" + members.map(member => member.linesIterator.map("    " + _).mkString("\n") + "\n").mkString +
      "    public static void main(String[] args) {\n" + lines.map("        " + _ + "\n").mkString + "    }\n}\n"

  /** Other classes before Main. */
  private def withClasses(classes: String*)(lines: String*): String = classes.mkString("", "\n\n", "\n\n") + main(lines *)

  val literals: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: int literal, double literal, negative literal, hex literal, binary literal, underscore literal, exponent literal.
    supported("literals: single expressions 1", main("System.out.println(3);", "System.out.println(2.5);", "System.out.println(-4);", "System.out.println(0x1F);", "System.out.println(0b101);", "System.out.println(1_000);", "System.out.println(1e3);")),
    supported("long literal", main("long big = 10L;", "System.out.println(big);")),
    supported("boolean literals", main("System.out.println(true);", "System.out.println(false);")),
    // One program for the single expressions: text, text escapes, escaped quote, single quote in text, empty text, octal literal, decimal without leading digit, unicode escape, text with a line break.
    supported("literals: single expressions 2", main("""System.out.println("hi");""", """System.out.println("a\tb\\c");""", """System.out.println("say \"hi\"");""", """System.out.println("it's");""", """System.out.println("");""", "System.out.println(017);", "System.out.println(.5);", """System.out.println("caf\u00e9");""", """System.out.println("a\nb");""")),
    supported("null", main("String s = null;", "System.out.println(s == null);")),
    supported("not null", main("String s = \"a\";", "System.out.println(s != null);")),
    unsupported("char literal", main("char c = 'a';", "System.out.println(1);"), "char c = 'a';")
  )

  val printing: Seq[RoundTripCase] = Seq(
    supported("empty line", main("System.out.println();", "System.out.println(1);")),
    supported("print without line break", main("""System.out.print("a");""", """System.out.println("b");""")),
    supported("print values on one line", main("for (int i = 1; i <= 3; i++) {", "System.out.print(i + \" \");", "}", "System.out.println();")),
    supported("error stream without line break", main("""System.err.print("a");""", """System.err.println("b");""")),
    supported("joined values", main("""System.out.println(1 + " " + "a" + " " + 2.5);""")),
    supported("error stream", main("""System.err.println("oops");""")),
    supported("line comment", main("// a note", "System.out.println(1);")),
    supported("comment after code", main("System.out.println(1); // a note")),
    supported("block comment", main("/* a note */", "System.out.println(1);")),
    supported("several values", main("""System.out.println("a" + 1 + 2);""", """System.out.println(1 + 2 + "a");""")),
    supported("text and boolean", main("""System.out.println("ok: " + true);""")),
    unsupported("printf", main("""System.out.printf("%d%n", 3);"""), "printf"),
    unsupported("format", main("""String s = String.format("%d", 3);"""), "String.format")
  )

  val arithmetic: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: precedence, parentheses, subtraction, integer division, negative integer division, decimal division, remainder, decimal product, negated sum.
    supported("arithmetic: single expressions 1", main("System.out.println(1 + 2 * 3);", "System.out.println((1 + 2) * 3);", "System.out.println(7 - 10);", "System.out.println(7 / 2);", "System.out.println(-7 / 2);", "System.out.println(7.0 / 2);", "System.out.println(7 % 3);", "System.out.println(2.5 * 2);", "System.out.println(-(3 + 4));")),
    supported("decimal sum", main("double x = 0.1 + 0.2;", "System.out.println(x);")),
    supported("int and double", main("System.out.println(3 + 0.5);")),
    supported("reassigned operands divide as in Python", main("int a = 7;", "int b = 2;", "a = 9;", "b = -2;", "System.out.println(a / b);")),
    supported("constant divided by a variable", main("int b = 2;", "b = 3;", "System.out.println(7 / b);", "System.out.println(-7 / b);")),
    // One program for the single expressions: power, floor division, floor modulo, negative remainder, decimal remainder, division chain.
    supported("arithmetic: single expressions 2", main("System.out.println(Math.pow(2, 10));", "System.out.println(Math.floorDiv(-7, 2));", "System.out.println(Math.floorMod(-7, 3));", "System.out.println(-7 % 3);", "System.out.println(7.5 % 2);", "System.out.println(100 / 5 / 2);")),
    supported("long arithmetic", main("long n = 3;", "n = n * 4;", "System.out.println(n);")),
    supported("variable division", main("int a = 7;", "int b = 2;", "System.out.println(a / b);", "System.out.println((double) a / b);")),
    supported("unary plus", main("int a = 7;", "System.out.println(+a);"))
  )

  val comparisons: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: less, less or equal, greater, greater or equal, equal, not equal, and, or, not.
    supported("comparisons: single expressions", main("System.out.println(1 < 2);", "System.out.println(2 <= 2);", "System.out.println(3 > 4);", "System.out.println(3 >= 4);", "System.out.println(3 == 3);", "System.out.println(3 != 3);", "System.out.println(true && false);", "System.out.println(true || false);", "System.out.println(!true);")),
    supported("text equality", main("""System.out.println("a".equals("a"));""", """System.out.println(!"a".equals("b"));""")),
    supported("text order", main("""System.out.println("apple".compareTo("banana") < 0);""")),
    supported("range check", main("int x = 3;", "System.out.println(x > 2 && x < 5);")),
    supported("boolean precedence", main("System.out.println(true || false && false);")),
    supported("negated comparison", main("int x = 3;", "System.out.println(!(x > 2));")),
    supported("boolean variable in a condition", main("boolean ok = 3 > 2;", "if (ok) {", "    System.out.println(1);", "}")),
    supported("comparing decimals", main("double a = 0.5;", "System.out.println(a == 0.5);"))
  )

  val bitwise: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: bitwise and, bitwise or, bitwise xor, shift left, shift right, bitwise not.
    supported("bitwise: single expressions", main("System.out.println(6 & 3);", "System.out.println(6 | 3);", "System.out.println(6 ^ 3);", "System.out.println(1 << 4);", "System.out.println(64 >> 2);", "System.out.println(~5);")),
    unsupported("unsigned shift", main("System.out.println(-8 >>> 1);"), ">>>")
  )

  val variables: Seq[RoundTripCase] = Seq(
    supported("int variable", main("int x = 3;", "System.out.println(x);")),
    supported("double variable", main("double x = 2.5;", "System.out.println(x);")),
    supported("double from a whole number", main("double x = 2;", "System.out.println(x);")),
    supported("text variable", main("""String name = "Ada";""", """System.out.println("Hi " + name);""")),
    supported("boolean variable", main("boolean done = false;", "System.out.println(done);")),
    supported("declaration then assignment", main("int x;", "x = 3;", "System.out.println(x);")),
    supported("reassignment", main("int x = 1;", "x = x + 1;", "System.out.println(x);")),
    supported("add assign", main("int x = 1;", "x += 2;", "System.out.println(x);")),
    supported("subtract assign", main("int x = 5;", "x -= 2;", "System.out.println(x);")),
    supported("multiply assign", main("int x = 5;", "x *= 2;", "System.out.println(x);")),
    supported("integer divide assign", main("int x = 7;", "x /= 2;", "System.out.println(x);")),
    supported("decimal divide assign", main("double x = 7;", "x /= 2;", "System.out.println(x);")),
    supported("increment", main("int x = 1;", "x++;", "System.out.println(x);")),
    supported("decrement", main("int x = 1;", "x--;", "System.out.println(x);")),
    supported("shift assign", main("int x = 1;", "x <<= 3;", "System.out.println(x);")),
    supported("text append", main("""String s = "a";""", """s += "b";""", "System.out.println(s);")),
    supported("remainder assign", main("int x = 7;", "x %= 3;", "System.out.println(x);")),
    supported("bitwise assigns", main("int x = 6;", "x &= 3;", "x |= 8;", "x ^= 1;", "System.out.println(x);")),
    supported("two declarations", main("int a = 1;", "int b = a + 1;", "System.out.println(a + b);")),
    unsupported("several declarators", main("int a = 1, b = 2;", "System.out.println(a + b);"), "int a = 1, b = 2;"),
    supported("declaration in a block", main("if (true) {", "    int y = 2;", "    System.out.println(y);", "}")),
    supported("double from an int variable", main("int n = 3;", "double x = n;", "System.out.println(x);")),
    supported("assignment chain over lines", main("int x = 1", "    + 2;", "System.out.println(x);")),
    unsupported("assignment in an expression", main("int x;", "int y = x = 3;"), "x = 3"),
    supported("final", main("final int size = 4;", "System.out.println(size * 2);")),
    supported("float suffix", main("double x = 2.5f;", "System.out.println(x);")),
    unsupported("char variable", main("""char c = "ab".charAt(0);"""), """char c = "ab".charAt(0);"""),
    unsupported("byte", main("byte b = 1;"), "byte b = 1;"),
    unsupported("prefix increment in an expression", main("int x = 1;", "int y = ++x;", "System.out.println(y);"), "++x"),
    unsupported("increment in an expression", main("int x = 1;", "System.out.println(x++);"), "x++"),
    unsupported("var", main("var x = 3;", "System.out.println(x);"), "var x = 3;")
  )

  val conversions: Seq[RoundTripCase] = Seq(
    supported("cast to int", main("System.out.println((int) 3.9);", "System.out.println((int) -3.9);")),
    supported("cast to double", main("int n = 3;", "System.out.println((double) n);")),
    supported("parse int", main("""System.out.println(Integer.parseInt("42") + 1);""")),
    supported("parse double", main("""System.out.println(Double.parseDouble("2.5") * 2);""")),
    supported("text of int", main("""System.out.println(String.valueOf(42) + "!");""")),
    supported("text of double", main("""System.out.println("n=" + 3.5);""")),
    supported("cast in an expression", main("double d = 7.9;", "int n = (int) d + 1;", "System.out.println(n);")),
    supported("boolean text", main("""System.out.println(String.valueOf(true));""")),
    unsupported("char cast", main("System.out.println((char) 65);"), "(char) 65"),
    unsupported("integer to text", main("System.out.println(Integer.toString(3));"), "Integer.toString(3)")
  )

  val maths: Seq[RoundTripCase] = Seq(
    supported("abs", main("System.out.println(Math.abs(-3));", "System.out.println(Math.abs(-2.5));")),
    supported("min and max", main("System.out.println(Math.min(3, 1));", "System.out.println(Math.max(3, 1));")),
    supported("sqrt", main("System.out.println(Math.sqrt(16));")),
    supported("pi", main("System.out.println(Math.PI);")),
    supported("round", main("System.out.println(Math.round(2.5));", "System.out.println(Math.round(-2.5));")),
    supported("random number", main("double r = Math.random();", "System.out.println(r < 1);")),
    supportedInternal("random integer", main("int r = WorkbookHelper.randomBetween(1, 6);", "System.out.println(r >= 1 && r <= 6);")),
    supported("abs of a variable", main("int n = -3;", "System.out.println(Math.abs(n) + 1);")),
    supported("max of decimals", main("System.out.println(Math.max(2.5, 1));")),
    supported("sqrt in an expression", main("double h = Math.sqrt(3 * 3 + 4 * 4);", "System.out.println(h);")),
    unsupported("sin", main("System.out.println(Math.sin(0));"), "Math.sin(0)"),
    unsupported("hypot", main("System.out.println(Math.hypot(3, 4));"), "Math.hypot(3, 4)"),
    unsupported("floor", main("System.out.println(Math.floor(2.7));"), "Math.floor(2.7)"),
    unsupported("ceil", main("System.out.println(Math.ceil(2.1));"), "Math.ceil(2.1)"),
    unsupported("log", main("System.out.println(Math.log(2.1));"), "Math.log(2.1)")
  )

  val texts: Seq[RoundTripCase] = Seq(
    supported("length", main("""System.out.println("hello".length());""")),
    supported("letter", main("""String s = "hello";""", "System.out.println(String.valueOf(s.charAt(1)));")),
    supported("upper and lower", main("""System.out.println("Ab".toUpperCase());""", """System.out.println("Ab".toLowerCase());""")),
    supported("trim", main("""System.out.println("  x ".trim());""")),
    supported("strip", main("""System.out.println("  x ".strip());""")),
    supported("contains", main("""System.out.println("hello".contains("ell"));""")),
    supported("empty check", main("""String s = "";""", "System.out.println(s.isEmpty());")),
    supported("repeat", main("""System.out.println("ab".repeat(3));""")),
    supported("last letter", main("""String s = "hello";""", "System.out.println(String.valueOf(s.charAt(s.length() - 1)));")),
    supported("concatenation with numbers", main("int n = 3;", """System.out.println("n is " + n + "!");""")),
    supportedInternal("split", main("""java.util.List<String> parts = WorkbookHelper.split("a,b", ",");""", "System.out.println(parts.size());")),
    supportedInternal("characters", main("""java.util.List<String> letters = WorkbookHelper.characters("aÄ😀");""", "System.out.println(letters.get(2));",
      """for (String letter : WorkbookHelper.characters("ab")) {""", "    System.out.println(letter);", "}")),
    supported("loops over toCharArray", main("""String text = "Banana'"; String turned = "";""", "int found = 0;", "for (char c : text.toLowerCase().toCharArray()) {",
      """    if (c == 'a' || c == '\'') found++;""", "    turned = c + turned;", "    for (final char d : \"an\".toCharArray()) {",
      "        if (c == d && c >= 'a') System.out.println(d + \": \" + String.valueOf(c) + Character.toString(d));", "    }", "}",
      "System.out.println(found + turned);")),
    supported("loop over split into letters", main("""for (String c : "ab".split("")) {""", "    System.out.println(c);", "}")),
    supportedInternal("letters of toCharArray", main("""for (char c : "5b".toCharArray()) {""", "    System.out.println(Character.isLetter(c));", "}")),
    supported("text comparison chain", main("""String a = "x";""", """System.out.println(a.equals("x") && !a.isEmpty());""")),
    unsupported("char of a text", main("""System.out.println("hello".charAt(1));"""), "charAt"),
    unsupported("string builder", main("StringBuilder b = new StringBuilder();"), "StringBuilder"),
    unsupported("join", main("""System.out.println(String.join(",", "a", "b"));"""), "String.join"),
    unsupported("ends with", main("""System.out.println("abc".endsWith("c"));"""), "endsWith"),
    supported("substring", main("""System.out.println("hello".substring(1));""", """System.out.println("hello".substring(1, 3));""")),
    unsupported("index of a text", main("""System.out.println("hello".indexOf("l"));"""), "indexOf"),
    unsupported("replace", main("""System.out.println("abc".replace("a", "b"));"""), "replace"),
    unsupported("starts with", main("""System.out.println("abc".startsWith("a"));"""), "startsWith"),
    unsupported("split into an array", main("""String[] parts = "a,b".split(",");"""), "split"),
    supported("text block", main("String s = \"\"\"", "    hi\"\"\";", "System.out.println(s);"))
  )

  val control: Seq[RoundTripCase] = Seq(
    supported("if", main("int x = 5;", "if (x > 3) {", """    System.out.println("big");""", "}")),
    supported("if else", main("int x = 1;", "if (x > 3) {", """    System.out.println("big");""", "} else {", """    System.out.println("small");""", "}")),
    supported("else if", main("int x = 3;", "if (x > 3) {", """    System.out.println("big");""", "} else if (x == 3) {",
      """    System.out.println("three");""", "} else {", """    System.out.println("small");""", "}")),
    supported("nested if", main("int x = 4;", "if (x > 1) {", "    if (x % 2 == 0) {", """        System.out.println("even");""", "    }", "}")),
    supported("if without braces", main("int x = 5;", "if (x > 3) System.out.println(x);")),
    supported("while", main("int i = 0;", "while (i < 3) {", "    System.out.println(i);", "    i++;", "}")),
    supported("counting for", main("for (int i = 0; i < 3; i++) {", "    System.out.println(i);", "}")),
    supported("for from", main("for (int i = 2; i < 5; i++) {", "    System.out.println(i);", "}")),
    supported("for with a step", main("for (int i = 0; i < 10; i += 3) {", "    System.out.println(i);", "}")),
    supported("for down", main("for (int i = 5; i > 0; i--) {", "    System.out.println(i);", "}")),
    supported("for to a bound", main("for (int i = 1; i <= 3; i++) {", "    System.out.println(i);", "}")),
    supported("nested for", main("for (int i = 0; i < 2; i++) {", "    for (int j = 0; j < 2; j++) {", "        System.out.println(i * 2 + j);", "    }", "}")),
    supported("sum in a loop", main("int total = 0;", "for (int i = 1; i < 5; i++) {", "    total += i;", "}", "System.out.println(total);")),
    supported("for each over an array", main("int[] items = {3, 1, 2};", "for (int v : items) {", "    System.out.println(v);", "}")),
    supported("while flag", main("boolean going = true;", "int n = 0;", "while (going) {", "    n++;", "    if (n == 3) {", "        going = false;", "    }", "}",
      "System.out.println(n);")),
    supported("while with a compound condition", main("int i = 0;", "while (i < 10 && i * i < 20) {", "    i++;", "}", "System.out.println(i);")),
    supported("counter after the loop", main("int i;", "for (i = 0; i < 3; i++) {", "    System.out.println(i);", "}", "System.out.println(i);")),
    supported("for without a body", main("int s = 0;", "for (int i = 0; i < 3; i++) s += i;", "System.out.println(s);")),
    supported("for over a variable bound", main("int n = 3;", "for (int i = 0; i < n; i++) {", "    System.out.println(i);", "}")),
    supported("for with two updates", main("int j = 0;", "for (int i = 0; i < 3; i++, j += 2) {", "    System.out.println(i + j);", "}")),
    supported("else if chain", main("int x = 7;", "if (x < 3) {", "    System.out.println(1);", "} else if (x < 5) {", "    System.out.println(2);",
      "} else if (x < 9) {", "    System.out.println(3);", "}")),
    supported("empty statement", main(";", "System.out.println(1);")),
    supported("for each into a variable", main("int last = 0;", "int[] items = {4, 5};", "for (int v : items) {", "    last = v;", "}",
      "System.out.println(last);")),
    supported("item copied into a variable", main("int v = 0;", "int[] items = {4, 5};", "for (int v2 : items) {", "    v = v2;",
      "    System.out.println(v);", "}", "System.out.println(v);")),
    unsupported("labeled break", main("outer:", "for (int i = 0; i < 2; i++) {", "    break outer;", "}"), "outer:"),
    unsupported("switch expression", main("int x = 1;", "int y = switch (x) { case 1 -> 2; default -> 3; };"), "switch"),
    unsupported("nested block", main("{", "    System.out.println(1);", "}"), "System.out.println(1);"),
    unsupported("do while", main("int i = 0;", "do {", "    i++;", "} while (i < 3);"), "do"),
    unsupported("break", main("while (true) {", "    break;", "}"), "break"),
    unsupported("continue", main("for (int i = 0; i < 3; i++) {", "    continue;", "}"), "continue"),
    unsupported("switch", main("int x = 1;", "switch (x) {", "    case 1:", "        System.out.println(1);", "        break;", "}"), "switch"),
    unsupported("ternary", main("int x = 1;", "int y = x > 0 ? 1 : 2;", "System.out.println(y);"), "x > 0 ? 1 : 2")
  )

  val methods: Seq[RoundTripCase] = Seq(
    supported("procedure", withMembers("static void greet() {\n    System.out.println(\"hi\");\n}")("greet();")),
    supported("function", withMembers("static int twice(int n) {\n    return n * 2;\n}")("System.out.println(twice(4));")),
    supported("two parameters", withMembers("static int add(int a, int b) {\n    return a + b;\n}")("System.out.println(add(2, 3));")),
    supported("recursion", withMembers("static int fact(int n) {\n    if (n <= 1) {\n        return 1;\n    }\n    return n * fact(n - 1);\n}")(
      "System.out.println(fact(5));")),
    supported("early return", withMembers("static void show(int x) {\n    if (x < 0) {\n        return;\n    }\n    System.out.println(x);\n}")(
      "show(-1);", "show(2);")),
    supported("static field", withMembers("static int count = 0;", "static void inc() {\n    count++;\n}")("inc();", "inc();", "System.out.println(count);")),
    supported("returning boolean", withMembers("static boolean even(int n) {\n    return n % 2 == 0;\n}")("System.out.println(even(4));")),
    supported("returning text", withMembers("static String hello(String name) {\n    return \"Hi \" + name;\n}")("System.out.println(hello(\"Bo\"));")),
    supported("double parameter", withMembers("static double half(double x) {\n    return x / 2;\n}")("System.out.println(half(5));")),
    supported("array parameter", withMembers("static int total(int[] items) {\n    int s = 0;\n    for (int v : items) {\n        s += v;\n    }\n    return s;\n}")(
      "System.out.println(total(new int[] {1, 2, 3}));")),
    supported("calling a method in a method", withMembers("static int twice(int n) {\n    return n * 2;\n}", "static int four(int n) {\n    return twice(twice(n));\n}")(
      "System.out.println(four(1));")),
    supported("module variable", withMembers("static int total = 5;")("total = total + 1;", "System.out.println(total);")),
    supported("private method", withMembers("private static int one() {\n    return 1;\n}")("System.out.println(one());")),
    supported("method comment", withMembers("// doubles\nstatic int twice(int n) {\n    return n * 2;\n}")("System.out.println(twice(2));")),
    supported("void method changing a list", withMembers("static void fill(java.util.List<Integer> items) {\n    items.add(1);\n}")(
      "java.util.List<Integer> items = new java.util.ArrayList<>();", "fill(items);", "System.out.println(items.size());")),
    unsupported("generic method", withMembers("static <T> T same(T value) {\n    return value;\n}")("System.out.println(1);"), "<T>"),
    supported("throws clause", withMembers("static void f() throws IllegalStateException {\n    System.out.println(1);\n}")("f();")),
    unsupported("method reference", main("Runnable r = System.out::println;"), "System.out::println"),
    supported("overloading by number of parameters", withMembers("static int f(int a) {\n    return a;\n}", "static int f(int a, int b) {\n    return a + b;\n}")(
      "System.out.println(f(1));", "System.out.println(f(1, 2));")),
    unsupported("overloading with as many parameters", withMembers("static int f(int a) {\n    return a;\n}", "static double f(double a) {\n    return a;\n}")(
      "System.out.println(f(1));"), "static double f(double a)"),
    unsupported("varargs", withMembers("static int sum(int... values) {\n    return 0;\n}")("System.out.println(sum(1, 2));"), "int... values"),
    unsupported("lambda", main("Runnable r = () -> System.out.println(1);"), "() -> System.out.println(1)")
  )

  val lists: Seq[RoundTripCase] = Seq(
    supported("array literal", main("int[] items = {1, 2, 3};", "System.out.println(items[1]);")),
    supported("array length", main("int[] items = {1, 2, 3};", "System.out.println(items.length);")),
    supported("array item set", main("int[] items = {1, 2};", "items[1] = 5;", "System.out.println(items[0] + items[1]);")),
    supported("new array", main("int[] zeros = new int[3];", "System.out.println(zeros[2]);")),
    supported("text array", main("""String[] names = {"a", "b"};""", "System.out.println(names[1]);")),
    supported("loop by index", main("int[] items = {7, 8};", "for (int i = 0; i < items.length; i++) {", "    System.out.println(items[i]);", "}")),
    supported("array list", main("java.util.List<Integer> items = new java.util.ArrayList<>();", "items.add(4);", "items.add(5);",
      "System.out.println(items);")),
    supported("list get set size", main("java.util.List<Integer> items = new java.util.ArrayList<>(java.util.List.of(1, 2));", "items.set(1, 5);",
      "System.out.println(items.get(0) + items.get(1) + items.size());")),
    supported("list contains and index", main("java.util.List<Integer> items = new java.util.ArrayList<>(java.util.List.of(4, 5));",
      "System.out.println(items.contains(5));", "System.out.println(items.indexOf(5));")),
    supported("list insert and remove", main("java.util.List<Integer> items = new java.util.ArrayList<>(java.util.List.of(1, 2, 3));",
      "items.add(0, 9);", "items.remove(1);", "System.out.println(items);")),
    supported("for each over a list", main("java.util.List<Integer> items = new java.util.ArrayList<>(java.util.List.of(4, 5));",
      "for (int v : items) {", "    System.out.println(v * 2);", "}")),
    supported("list of lists", main("java.util.List<java.util.List<Integer>> grid = new java.util.ArrayList<>();",
      "grid.add(new java.util.ArrayList<>(java.util.List.of(1, 2)));", "System.out.println(grid.get(0).get(1));")),
    supported("last item", main("java.util.List<Integer> items = new java.util.ArrayList<>(java.util.List.of(4, 5));",
      "System.out.println(items.get(items.size() - 1));")),
    supported("list of texts", main("java.util.List<String> names = new java.util.ArrayList<>();", """names.add("a");""", "System.out.println(names.get(0));")),
    supported("list of decimals", main("java.util.List<Double> values = new java.util.ArrayList<>();", "values.add(1.5);", "System.out.println(values.get(0));")),
    supported("array of decimals", main("double[] values = new double[2];", "values[0] = 2.5;", "System.out.println(values[0] + values[1]);")),
    supported("array of booleans", main("boolean[] flags = new boolean[2];", "System.out.println(flags[1]);")),
    unsupported("list clear", main("java.util.List<Integer> items = new java.util.ArrayList<>();", "items.clear();"), "items.clear()"),
    unsupported("array of texts with nulls", main("String[] names = new String[2];"), "new String[2]"),
    supported("array of arrays", main("double[][] grid = {{1, 2}, {3, 4.5}};", "int[][] cells = new int[][] {{0, 1}, {1, 0}};", "grid[1][0] = 2.5;",
      "cells[0][0] += 3;", "System.out.println(grid[1][0] + grid[1][1]);", "System.out.println(cells[0][0]);", "System.out.println(cells[1].length);")),
    supported("array of arrays by its sizes", main("int[][] grid = new int[2][3];", "double[][] parts = new double[grid.length][2];", "grid[1][2] = 7;",
      "parts[0][1] += 1.5;", "System.out.println(grid[1][2] + grid[0][2]);", "System.out.println(parts[0][1] + parts[1][1]);")),
    unsupported("three dimensions", main("int[][][] grid = new int[2][2][2];"), "new int[2][2][2]"),
    unsupported("sort", main("java.util.List<Integer> items = new java.util.ArrayList<>(java.util.List.of(2, 1));",
      "java.util.Collections.sort(items);"), "sort"),
    supported("map", main("java.util.Map<String, Integer> m = new java.util.HashMap<>();"))
  )

  val classes: Seq[RoundTripCase] = Seq(
    supported("class with a field", withClasses("class Box {\n    int size;\n    Box(int size) {\n        this.size = size;\n    }\n}")(
      "Box b = new Box(3);", "System.out.println(b.size);")),
    supported("method", withClasses("class Box {\n    int size;\n    Box(int size) {\n        this.size = size;\n    }\n    int twice() {\n        return size * 2;\n    }\n}")(
      "System.out.println(new Box(3).twice());")),
    supported("changing a field", withClasses("class Counter {\n    int n = 0;\n    void inc() {\n        n++;\n    }\n}")(
      "Counter c = new Counter();", "c.inc();", "c.inc();", "System.out.println(c.n);")),
    supported("static method in a class", withClasses("class Calc {\n    static int twice(int n) {\n        return 2 * n;\n    }\n}")(
      "System.out.println(Calc.twice(4));")),
    supported("private members", withClasses("class Box {\n    private int size = 2;\n    private int secret() {\n        return size;\n    }\n    int show() {\n        return secret();\n    }\n}")(
      "System.out.println(new Box().show());")),
    supported("objects in a list", withClasses("class P {\n    int v;\n    P(int v) {\n        this.v = v;\n    }\n}")(
      "java.util.List<P> ps = new java.util.ArrayList<>();", "ps.add(new P(1));", "ps.add(new P(2));", "System.out.println(ps.get(1).v);")),
    supported("class using a class", withClasses("class A {\n    int v = 1;\n}", "class B {\n    A a = new A();\n}")("System.out.println(new B().a.v);")),
    supported("fields without a value", withClasses("class Node {\n    int value;\n    double weight;\n    boolean marked;\n    Node next;\n    static int made;\n" +
      "    Node(int v) {\n        value = v;\n        made = made + 1;\n    }\n    void visit() {\n        value = value + 1;\n        marked = true;\n    }\n}")(
      "Node a = new Node(3);", "System.out.println(a.marked);", "System.out.println(a.weight);", "System.out.println(a.next == null);", "a.next = new Node(4);",
      "a.visit();", "System.out.println(a.next.value + a.value);", "System.out.println(Node.made);")),
    supported("fields of its own classes, one list per object", withClasses("class Desk {\n    Stack left = new Stack();\n    String label = \"\";\n    void put(int x) {\n        left.push(x);\n    }\n    boolean used() {\n        return !left.isEmpty() && label.isEmpty();\n    }\n}", "class Stack {\n    java.util.List<Integer> items = new java.util.ArrayList<>();\n    void push(int x) {\n        items.add(x);\n    }\n    boolean isEmpty() {\n        return items.isEmpty();\n    }\n}")(
      "Desk a = new Desk();", "Desk b = new Desk();", "a.put(3);", "System.out.println(a.used());", "System.out.println(b.used());")),
    supported("class naming itself", withClasses("class Vertex {\n    java.util.List<Vertex> others = new java.util.ArrayList<>();\n    void connect(Vertex other) {\n        others.add(other);\n    }\n    Vertex first() {\n        return others.get(0);\n    }\n}")(
      "Vertex a = new Vertex();", "Vertex b = new Vertex();", "a.connect(b);", "System.out.println(a.first().others.size());", "System.out.println(a.others.size());")),
    supported("own compareTo", withClasses("class Point {\n    int x;\n    Point(int x) {\n        this.x = x;\n    }\n    int compareTo(Point other) {\n        return x - other.x;\n    }\n}")(
      "System.out.println(new Point(1).compareTo(new Point(2)) < 0);")),
    supported("comment above a class", withClasses("// A box.\nclass Box {\n    int size = 2;\n}")("System.out.println(new Box().size);")),
    supported("empty class", withClasses("class Empty {\n}")("Empty e = new Empty();", "System.out.println(1);")),
    supported("static field of a class", withClasses("class Club {\n    static int members = 0;\n}")("Club.members += 1;", "System.out.println(Club.members);")),
    supported("public members", withClasses("class Box {\n    public int size = 2;\n    public int twice() {\n        return size * 2;\n    }\n}")(
      "System.out.println(new Box().twice());")),
    supported("this in a method", withClasses("class P {\n    int v;\n    P(int v) {\n        this.v = v;\n    }\n    int plus(int w) {\n        return this.v + w;\n    }\n}")(
      "System.out.println(new P(1).plus(2));")),
    supported("overloaded methods", withClasses("class Box {\n    int size = 2;\n    int scaled() {\n        return size;\n    }\n    int scaled(int factor) {\n        return size * factor;\n    }\n}")(
      "Box b = new Box();", "System.out.println(b.scaled() + b.scaled(3));")),
    unsupported("two constructors", withClasses("class P {\n    int v;\n    P() {\n        v = 0;\n    }\n    P(int v) {\n        this.v = v;\n    }\n}")(
      "System.out.println(1);"), "class P"),
    unsupported("record", withClasses("record Point(int x, int y) {}")("System.out.println(1);"), "record Point"),
    unsupported("abstract class", withClasses("abstract class Shape {\n}")("System.out.println(1);"), "abstract class Shape"),
    supported("inheritance", withClasses("class Dog extends Animal {\n    int age;\n    Dog(String name, int age) {\n        super(name);\n        this.age = age;\n    }\n" +
      "    @Override\n    String sound() {\n        return \"Woof after \" + super.sound() + age;\n    }\n}",
      "class Animal {\n    String name;\n    static int made = 0;\n    Animal(String name) {\n        this.name = name;\n        made++;\n    }\n" +
        "    String sound() {\n        return \"...\";\n    }\n    void show() {\n        System.out.println(name + sound());\n    }\n}")(
      "Animal animal = new Dog(\"Rex\", 3);", "animal.show();", "System.out.println(Animal.made);")),
    unsupported("inheritance from a library", withClasses("class Wrong extends Exception {\n}")("System.out.println(1);"), "class Wrong extends Exception"),
    unsupported("interface", withClasses("interface Shape {\n    double area();\n}")("System.out.println(1);"), "interface Shape"),
    unsupported("to string", withClasses("class P {\n    public String toString() {\n        return \"P\";\n    }\n}")(
      "System.out.println(new P());"), "toString"),
    unsupported("enum", withClasses("enum Color { RED, GREEN }")("System.out.println(1);"), "enum Color")
  )

  val errors: Seq[RoundTripCase] = Seq(
    supported("throw and catch", withMembers("static int checked(int value) {\n    if (value < 0) {\n        throw new IllegalArgumentException(\"negative\");\n    }\n    return value;\n}")(
      "try {", "    System.out.println(checked(3));", "    System.out.println(checked(-1));", "} catch (IllegalArgumentException e) {",
      "    System.out.println(e.getMessage());", "} catch (RuntimeException e) {", "    System.out.println(\"other\");", "}")),
    supported("errors of the language", main("int[] values = {1, 2};", "try {", "    System.out.println(values[5]);", "} catch (IndexOutOfBoundsException e) {",
      "    System.out.println(\"no such item\");", "}", "try {", "    System.out.println(Integer.parseInt(\"z\"));", "} catch (IllegalArgumentException e) {",
      "    System.out.println(\"no number\");", "}")),
    unsupported("finally", main("try {", "    System.out.println(1);", "} finally {", "    System.out.println(2);", "}"), "finally")
  )

  val turtle: Seq[RoundTripCase] = Seq(
    supportedInternal("turtle", main("Turtle.forward(100);", "Turtle.turnRight(90);")),
    supportedInternal("turtle square", main("for (int i = 0; i < 4; i++) {", "    Turtle.forward(50);", "    Turtle.turnRight(90);", "}")),
    supportedInternal("turtle pen", main("Turtle.penUp();", "Turtle.forward(10);", "Turtle.penDown();", "Turtle.turnLeft(45);")),
    supportedInternal("turtle in a method", withMembers("static void side(int n) {\n    Turtle.forward(n);\n    Turtle.turnRight(90);\n}")("side(10);", "side(20);"))
  )

  val loose: Seq[RoundTripCase] = Seq(
    // Loose code is the editor's snippet form, not a Java program: it runs only through the shared program.
    supportedInternal("loose statements", "int x = 3;\nSystem.out.println(x * 2);\n"),
    supportedInternal("loose method", "static int twice(int n) {\n    return n * 2;\n}\nSystem.out.println(twice(4));\n")
  )

  val broken: Seq[RoundTripCase] = Seq(
    unparsable("missing operand", main("int x = ;", "System.out.println(1);"), "int x = ;"),
    unparsable("missing semicolon", main("int x = 1", "System.out.println(x);"), "int x = 1"),
    unparsable("unclosed call", main("System.out.println(1;", "System.out.println(2);"), "System.out.println(1;")
  )

  val cases: Seq[RoundTripCase] =
    literals ++ printing ++ arithmetic ++ comparisons ++ bitwise ++ variables ++ conversions ++ maths ++ texts ++ control ++
      methods ++ lists ++ classes ++ errors ++ turtle ++ loose ++ broken
}
