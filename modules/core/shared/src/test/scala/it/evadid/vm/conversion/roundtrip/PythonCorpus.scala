package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Scala}
import it.evadid.vm.conversion.roundtrip.RoundTripCase.*

/** Short Python programs, one construct each: everything the shared expression represents, and what it does not. */
object PythonCorpus {
  /** `text` as the program's form through each of `languages`. */
  private def through(text: String, languages: ProgrammingLanguage*): Map[ProgrammingLanguage, String] = languages.map(_ -> text).toMap

  private def py(lines: String*): String = lines.mkString("", "\n", "\n")

  val literals: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: int literal, float literal, negative literal, hex literal, binary literal, underscore literal, exponent literal.
    supported("literals: single expressions 1", py("print(3)", "print(2.5)", "print(-4)", "print(0x1F)", "print(0b101)", "print(1_000)", "print(1e3)")),
    supported("bool literals", py("print(True)", "print(False)")),
    // One program for the single expressions: double-quoted text, single-quoted text, text escapes, escaped double quote, escaped single quote, single quote in double quotes, triple-quoted text.
    supported("literals: single expressions 2", py("print(\"hi\")", "print('hi')", "print(\"a\\tb\\\\c\")", "print(\"say \\\"hi\\\"\")", "print('it\\'s')", "print(\"it's\")", "print('''abc''')")),
    supported("multi-line triple-quoted text", py("print(\"\"\"a", "b\"\"\")")),
    // One program for the single expressions: empty text, adjacent texts.
    supported("literals: single expressions 3", py("print(\"\")", "print(\"a\" \"b\")")),
    supported("none", py("x = None", "print(x is None)", "print(x is not None)")),
    supported("comparing with none", py("x = None", "print(x == None)"))
  )

  val printing: Seq[RoundTripCase] = Seq(
    supported("print without arguments", py("print()", "print(1)")),
    supported("print several values", py("print(1, \"a\", 2.5)")).copy(
      normalizedThrough = through(py("print(str(1) + \" \" + \"a\" + \" \" + str(2.5))"), Java, Scala)),
    supported("print to stderr", py("import sys", "print(\"oops\", file=sys.stderr)")),
    supported("comment line", py("# a note", "print(1)")),
    supported("comment after code", py("print(1)  # a note")),
    supported("module docstring", py("\"\"\"What this does.\"\"\"", "print(1)")),
    supported("print end", py("print(1, end=\"\")", "print(2)")),
    supported("print end text", py("for i in range(3):", "    print(i, end=\" \")", "print()")),
    // Java and Scala join several values to one text and print at least the empty text, as for print.
    supported("print end several values", py("print(\"a\", 1, end=\", \")", "print(end=\"\")", "print(2, end=\"\\n\")")).copy(
      normalizedThrough = through(py("print((\"a\" + \" \") + (str(1) + \", \"), end=\"\")", "print(\"\", end=\"\")", "print(2)"), Java, Scala)),
    supported("print end to stderr", py("import sys", "print(\"oops\", end=\"\", file=sys.stderr)", "print(\"!\", file=sys.stderr)")),
    unsupported("print end variable", py("ending = \";\"", "print(1, end=ending)"), "end="),
    unsupported("print sep", py("print(1, 2, sep=\",\")"), "sep=")
  )

  val arithmetic: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: precedence, parentheses, subtraction, true division, floor division, negative floor division, remainder, negative remainder, power, float power, negative integer power.
    supported("arithmetic: single expressions 1", py("print(1 + 2 * 3)", "print((1 + 2) * 3)", "print(7 - 10)", "print(7 / 2)", "print(7 // 2)", "print(-7 // 2)", "print(7 % 3)", "print(-7 % 3)", "print(2 ** 10)", "print(2 ** 0.5)", "print(2 ** -1)")),
    supported("math power always returns float", py("import math", "print(math.pow(2, 3))")),
    supported("math remainder always returns float", py("import math", "print(math.fmod(7, 3))")),
    // One program for the single expressions: float product, negated sum, division chain.
    supported("arithmetic: single expressions 2", py("print(2.5 * 2)", "print(-(3 + 4))", "print(10 / 4 * 2)")),
    supported("float sum", py("x = 0.1 + 0.2", "print(x)")),
    supported("int and float", py("print(3 + 0.5)"))
  )

  val comparisons: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: less, less or equal, greater, greater or equal, equal, not equal, chained comparison, and, or, not, boolean precedence.
    supported("comparisons: single expressions", py("print(1 < 2)", "print(2 <= 2)", "print(3 > 4)", "print(3 >= 4)", "print(3 == 3)", "print(3 != 3)", "print(1 < 2 < 3)", "print(True and False)", "print(True or False)", "print(not True)", "print(not 1 < 2 or 3 > 2 and True)")),
    supported("text equality", py("print(\"a\" == \"a\")", "print(\"a\" != \"b\")")),
    supported("text order", py("print(\"apple\" < \"banana\")")),
    supported("range check", py("x = 3", "print(x > 2 and x < 5)"))
  )

  val bitwise: Seq[RoundTripCase] = Seq(
    // One program for the single expressions: bitwise and, bitwise or, bitwise xor, shift left, shift right, bitwise not.
    supported("bitwise: single expressions", py("print(6 & 3)", "print(6 | 3)", "print(6 ^ 3)", "print(1 << 4)", "print(64 >> 2)", "print(~5)"))
  )

  val variables: Seq[RoundTripCase] = Seq(
    supported("int variable", py("x = 3", "print(x)")),
    supported("annotated int", py("x: int = 3", "print(x)")),
    supported("annotated float", py("x: float = 2.5", "print(x)")),
    supported("whole value in a decimal slot", py("x: float = 3.0", "print(x)")),
    supported("text variable", py("name = \"Ada\"", "print(\"Hi \" + name)")),
    supported("bool variable", py("done = False", "print(done)")),
    supported("reassignment", py("x = 1", "x = x + 1", "print(x)")),
    supported("add assign", py("x = 1", "x += 2", "print(x)")),
    supported("subtract assign", py("x = 5", "x -= 2", "print(x)")),
    supported("multiply assign", py("x = 5", "x *= 2", "print(x)")),
    supported("divide assign", py("x = 7.0", "x /= 2", "print(x)")),
    supported("floor divide assign", py("x = 7", "x //= 2", "print(x)")),
    supported("remainder assign", py("x = 7", "x %= 3", "print(x)")),
    supported("power assign", py("x = 3", "x **= 2", "print(x)")),
    supported("shift assign", py("x = 1", "x <<= 3", "print(x)")),
    supported("bitwise assigns", py("x = 12", "x &= 10", "x |= 1", "x ^= 3", "print(x)")),
    supported("text append", py("s = \"a\"", "s += \"b\"", "print(s)")),
    supported("two variables", py("a = 2", "b = 3", "print(a * b)")),
    supported("semicolons", py("x = 1; y = 2", "print(x + y)")),
    supported("line continuation", py("x = 1 + \\", "    2", "print(x)")),
    supported("parenthesized lines", py("x = (1 +", "     2)", "print(x)")),
    unsupported("changing type", py("x = 1", "x = \"a\"", "print(x)"), "\"a\""),
    unsupported("chained assignment", py("a = b = 0", "print(a)"), "a = b = 0"),
    unsupported("unpacking", py("a, b = 1, 2", "print(a)"), "a, b = 1, 2"),
    unsupported("starred unpacking", py("*a, b = [1, 2]", "print(b)"), "*a, b = [1, 2]"),
    unsupported("walrus", py("if (n := 3) > 2:", "    print(n)"), "n := 3"),
    unsupported("del", py("x = 1", "del x"), "del x")
  )

  val conversions: Seq[RoundTripCase] = Seq(
    supported("int of text", py("print(int(\"42\") + 1)")),
    supported("float of text", py("print(float(\"2.5\") * 2)")),
    supported("text of int", py("print(str(42) + \"!\")")),
    supported("int truncates", py("print(int(3.9))", "print(int(-3.9))")),
    supported("float of int", py("print(float(3))")),
    supported("text of float", py("print(\"n=\" + str(3.5))")),
    supported("bool of number", py("print(bool(0))", "print(bool(2))")),
    supported("conversions of a variable", py("size = 7.5", "print(int(size) * 2)", "print(abs(int(-size)) + float(1))",
      "print(abs(size - 10))", "print(max(size, 3) - min(size, int(size)))")),
    unsupported("round", py("print(round(2.5))"), "round(2.5)"),
    unsupported("round to digits", py("print(round(2.567, 2))"), "round(2.567, 2)"),
    supported("chr", py("print(chr(65))")),
    supported("ord", py("print(ord(\"A\"))")),
    unsupported("isinstance", py("print(isinstance(1, int))"), "isinstance(1, int)"),
    unsupported("type", py("print(type(1))"), "type(1)"),
    supportedInternal("input", py("x = input()", "print(x)", "print(input(\"Tag:\"))")),
    unsupported("complex number", py("x = 3j"), "3j"),
    unsupported("ellipsis", py("x = ..."), "...")
  )

  val maths: Seq[RoundTripCase] = Seq(
    supported("abs", py("print(abs(-3))", "print(abs(-2.5))")),
    supported("min and max", py("print(min(3, 1))", "print(max(3, 1))")),
    supported("sqrt", py("import math", "print(math.sqrt(16))")),
    supported("pi", py("import math", "print(math.pi)")),
    supported("rounding half up", py("import math", "print(math.floor(2.5 + 0.5))")),
    supported("random integer", py("import random", "x = random.randint(1, 6)", "print(1 <= x <= 6)")),
    supported("random number", py("import random", "x = random.random()", "print(x < 1)")),
    unsupported("sum", py("print(sum([1, 2]))"), "sum([1, 2])"),
    unsupported("sorted", py("print(sorted([2, 1]))"), "sorted([2, 1])"),
    unsupported("max of a list", py("print(max([1, 2]))"), "max([1, 2])"),
    unsupported("floor", py("import math", "print(math.floor(2.7))"), "math.floor(2.7)"),
    unsupported("ceil", py("import math", "print(math.ceil(2.1))"), "math.ceil(2.1)"),
    unsupported("random choice", py("import random", "print(random.choice([1, 2]))"), "random.choice([1, 2])"),
    unsupported("list of range", py("print(list(range(3)))"), "list(range(3))")
  )

  val texts: Seq[RoundTripCase] = Seq(
    supported("length", py("print(len(\"hello\"))")),
    supported("letter", py("s = \"hello\"", "print(s[1])")),
    supported("last letter", py("s = \"hello\"", "print(s[-1])")),
    supported("upper and lower", py("print(\"Ab\".upper())", "print(\"Ab\".lower())")),
    supported("strip", py("print(\"  x \".strip())")),
    supported("contains", py("print(\"ell\" in \"hello\")")),
    supported("repetition", py("print(\"ab\" * 3)")),
    supported("split", py("parts = \"a,b\".split(\",\")", "print(parts[1])")),
    supported("characters as a list", py("letters = list(\"aÄ😀\")", "print(len(letters))", "print(letters[2])")),
    supported("concatenation with numbers", py("print(\"x\" + str(1) + \"y\")")),
    unsupported("replace", py("print(\"abc\".replace(\"a\", \"b\"))"), "replace"),
    unsupported("find", py("print(\"abc\".find(\"b\"))"), "find"),
    unsupported("join", py("print(\",\".join([\"a\"]))"), "join"),
    unsupported("startswith", py("print(\"abc\".startswith(\"a\"))"), "startswith"),
    supported("text slice", py("s = \"hello\"", "print(s[1:])", "print(s[:2])", "print(s[1:3])")),
    supported("f-string", py("x = 1", "print(f\"x is {x}, {{x}} is {x + 1}\")")),
    unsupported("f-string with a format", py("x = 1.5", "print(f\"{x:.2f}\")"), "f\"{x:.2f}\""),
    unsupported("raw text", py("print(r\"a\\n\")"), "r\"a\\n\""),
    unsupported("bytes", py("x = b\"a\""), "b\"a\""),
    unsupported("formatting", py("print(\"%d\" % 3)"), "\"%d\" % 3"),
  )

  val control: Seq[RoundTripCase] = Seq(
    supported("loop over text", py("for c in \"aÄ\":", "    print(ord(c))")),
    supported("if", py("x = 5", "if x > 3:", "    print(\"big\")")),
    supported("if else", py("x = 1", "if x > 3:", "    print(\"big\")", "else:", "    print(\"small\")")),
    supported("elif", py("x = 3", "if x > 3:", "    print(\"big\")", "elif x == 3:", "    print(\"three\")", "else:", "    print(\"small\")")),
    supported("nested if", py("x = 4", "if x > 1:", "    if x % 2 == 0:", "        print(\"even\")")),
    supported("one-line if", py("if True: print(1)")),
    supported("pass", py("if True:", "    pass", "print(1)")),
    supported("while", py("i = 0", "while i < 3:", "    print(i)", "    i += 1")),
    supported("while flag", py("running = True", "while running:", "    running = False", "print(running)")),
    supported("range", py("for i in range(3):", "    print(i)")),
    supported("range from", py("for i in range(2, 5):", "    print(i)")),
    supported("range step", py("for i in range(0, 10, 3):", "    print(i)")),
    supported("range down", py("for i in range(5, 0, -1):", "    print(i)")),
    supported("range down by three", py("for i in range(10, 0, -3):", "    print(i)")),
    supported("nested loops", py("for i in range(2):", "    for j in range(2):", "        print(i * 2 + j)")),
    supported("sum in loop", py("total = 0", "for i in range(1, 5):", "    total += i", "print(total)")),
    supported("counter after loop", py("for i in range(3):", "    pass", "print(i)")),
    supported("loop over list", py("for v in [3, 1, 2]:", "    print(v)")),
    supported("loop over list variable", py("items = [4, 5]", "for v in items:", "    print(v * 2)")),
    supported("item after loop", py("for v in [4, 5]:", "    pass", "print(v)")),
    supported("item variable in a function", py("def last(items: list[int]) -> int:", "    v = 0", "    for v in items:", "        pass", "    return v",
      "print(last([1, 2]))")),
    unsupported("break", py("while True:", "    break"), "break"),
    unsupported("continue", py("for i in range(3):", "    continue"), "continue"),
    unsupported("while else", py("while False:", "    pass", "else:", "    print(1)"), "else"),
    unsupported("for else", py("for i in range(1):", "    pass", "else:", "    print(1)"), "else"),
    unsupported("enumerate", py("for i, v in enumerate([1]):", "    print(v)"), "enumerate"),
    unsupported("conditional expression", py("x = 1 if True else 2"), "1 if True else 2"),
    unsupported("with", py("with open(\"f\") as f:", "    pass"), "with open"),
    unsupported("match", py("match 3:", "    case 3:", "        pass"), "match 3"),
    unsupported("assert", py("assert 1 == 1"), "assert")
  )

  val functions: Seq[RoundTripCase] = Seq(
    supported("procedure", py("def greet():", "    print(\"hi\")", "greet()")),
    supported("typed function", py("def double(n: int) -> int:", "    return n * 2", "print(double(4))")),
    supported("untyped function", py("def double(n):", "    return n * 2", "print(double(4))")),
    supported("two parameters", py("def add(a: int, b: int) -> int:", "    return a + b", "print(add(2, 3))")),
    supported("recursion", py("def fact(n: int) -> int:", "    if n <= 1:", "        return 1", "    return n * fact(n - 1)", "print(fact(5))")),
    supported("calling a function", py("def sq(n: int) -> int:", "    return n * n", "def sum_sq(a: int, b: int) -> int:",
      "    return sq(a) + sq(b)", "print(sum_sq(2, 3))")),
    supported("early return", py("def show(x: int):", "    if x < 0:", "        return", "    print(x)", "show(-1)", "show(2)")),
    supported("global", py("count = 0", "def inc():", "    global count", "    count += 1", "inc()", "inc()", "print(count)")),
    supported("returning bool", py("def even(n: int) -> bool:", "    return n % 2 == 0", "print(even(4))")),
    supported("returning text", py("def hello(name: str) -> str:", "    return \"Hi \" + name", "print(hello(\"Bo\"))")),
    supported("main", py("def main():", "    print(1)", "main()")),
    supported("main guard", py("def main():", "    print(1)", "", "if __name__ == \"__main__\":", "    main()")),
    supported("function docstring", py("def f() -> int:", "    \"\"\"Answers.\"\"\"", "    return 42", "print(f())")),
    supported("list parameter", py("def total(items: list[int]) -> int:", "    s = 0", "    for v in items:", "        s += v", "    return s",
      "print(total([1, 2, 3]))")),
    unsupported("lambda", py("f = lambda y: y", "print(1)"), "lambda y: y"),
    unsupported("redefining a function with other parameters", py("def f(a):", "    return a", "def f(a, b):", "    return a + b", "print(f(1, 2))"),
      "def f(a, b):"),
    unsupported("star parameters", py("def f(*args):", "    pass"), "def f(*args)"),
    unsupported("default parameter", py("def f(x=1):", "    return x", "print(f())"), "def f(x=1)"),
    unsupported("keyword arguments", py("def f(a: int, b: int) -> int:", "    return a - b", "print(f(b=1, a=2))"), "f(b=1, a=2)"),
    unsupported("nested function", py("def f() -> int:", "    def g() -> int:", "        return 1", "    return g()", "print(f())"), "def g()"),
    unsupported("async function", py("async def f():", "    pass"), "async def f()"),
    unsupported("generator", py("def g():", "    yield 1"), "yield 1"),
    unsupported("yield value", py("def g():", "    x = (yield)"), "(yield)"),
    unsupported("nonlocal", py("def f():", "    x = 0", "    def g():", "        nonlocal x"), "nonlocal")
  )

  val lists: Seq[RoundTripCase] = Seq(
    supported("list literal", py("items = [1, 2, 3]", "print(items)")),
    supported("append and length", py("items = [1, 2]", "items.append(3)", "print(len(items))")),
    supported("get and set", py("items = [1, 2]", "items[1] = 5", "print(items[0] + items[1])")),
    supported("last item", py("items = [1, 2]", "print(items[-1])")),
    supported("contains item", py("print(2 in [1, 2])")),
    supported("insert", py("items = [1, 2]", "items.insert(0, 9)", "print(items)")),
    supported("remove at", py("items = [1, 2, 3]", "items.pop(0)", "print(items)")),
    supported("remove value", py("items = [1, 2]", "items.remove(1)")),
    supported("pop last", py("items = [1, 2]", "print(items.pop())")),
    supportedInternal("index of", py("items = [4, 5]", "print(index_of(items, 5))")),
    supported("empty annotated list", py("items: list[int] = []", "items.append(4)", "print(items)")),
    supported("filled list", py("zeros = [0] * 3", "print(zeros)")),
    supported("list of texts", py("names = [\"a\", \"b\"]", "print(names[1])")),
    supported("loop by index", py("items = [7, 8]", "for i in range(len(items)):", "    print(items[i])")),
    supported("list of lists", py("grid = [[1, 2], [3, 4]]", "print(grid[1][0])")),
    supported("table", py("rows = 2", "grid = [[0] * 3 for _ in range(rows)]", "grid[1][2] = 7", "print(grid[1][2] + grid[0][2])", "print(len(grid[0]))")),
    supported("one cell of a list of lists", py("grid = [[1, 2], [3, 4]]", "grid[1][0] = 5", "grid[0][1] += 2", "print(grid[1][0] + grid[0][1])")),
    supported("multi-line list", py("items = [", "    1,", "    2,", "]", "print(len(items))")),
    supported("changing a list argument", py("def fill(items: list[int]):", "    items.append(1)", "xs: list[int] = []", "fill(xs)", "print(xs)")),
    unsupported("tuple", py("p = (1, 2)", "print(1)"), "(1, 2)"),
    supported("dict", py("d = {\"a\": 1}", "print(1)")),
    supported("set", py("s = {1, 2}", "print(1)")),
    unsupported("list comprehension", py("x = [i for i in range(3)]"), "[i for i in range(3)]"),
    unsupported("concatenating lists", py("print([1] + [2])"), "[1] + [2]"),
    unsupported("sort", py("items = [2, 1]", "items.sort()"), "sort"),
    unsupported("reverse", py("items = [2, 1]", "items.reverse()"), "reverse"),
    unsupported("copy", py("items = [1]", "other = items.copy()"), "copy"),
    unsupported("count", py("items = [1]", "print(items.count(1))"), "count"),
    unsupported("index method", py("items = [1, 2]", "print(items.index(2))"), "index(2)"),
    unsupported("unpacking call", py("print(*[1, 2])"), "*[1, 2]")
  )

  val classes: Seq[RoundTripCase] = Seq(
    supported("class with field", py("class Box:", "    def __init__(self, size: int):", "        self.size = size", "b = Box(3)", "print(b.size)")),
    supported("method", py("class Box:", "    def __init__(self, size: int):", "        self.size = size", "    def double(self) -> int:",
      "        return self.size * 2", "print(Box(3).double())")),
    supported("changing a field", py("class Counter:", "    def __init__(self):", "        self.n = 0", "    def inc(self):", "        self.n += 1",
      "c = Counter()", "c.inc()", "c.inc()", "print(c.n)")),
    RoundTripCase("untyped constructor and method parameters", py("class Walker:", "    def __init__(self, step):", "        self.step = step",
      "    def walk(self, times):", "        print(self.step * times)", "w = Walker(15)", "w.walk(3)"), RoundTripCase.Expected.Supported),
    supported("static method", py("class Calc:", "    @staticmethod", "    def twice(n: int) -> int:", "        return 2 * n", "print(Calc.twice(4))")),
    supported("class variable", py("from typing import ClassVar", "class Club:", "    members: ClassVar[int] = 0", "Club.members += 1", "print(Club.members)")),
    supported("private method", py("class Box:", "    def __secret(self) -> int:", "        return 1", "    def show(self) -> int:",
      "        return self.__secret()", "print(Box().show())")),
    supported("protected field", py("class Box:", "    def __init__(self):", "        self._size = 2", "print(Box()._size)")),
    supported("objects in a list", py("class P:", "    def __init__(self, v: int):", "        self.v = v", "ps = [P(1), P(2)]", "print(ps[1].v)")),
    supported("class using a class", py("class A:", "    def __init__(self):", "        self.v = 1", "class B:", "    def __init__(self):",
      "        self.a = A()", "print(B().a.v)")),
    supported("empty class", py("class Empty:", "    pass", "e = Empty()", "print(1)")),
    supported("class attribute named like a loop counter", py("from typing import ClassVar", "class Club:", "    i: ClassVar[int] = 0", "    @staticmethod",
      "    def grow():", "        for _ in range(3):", "            Club.i = Club.i + 1", "Club.grow()", "print(Club.i)")),
    supported("field default", py("class C:", "    size: int = 3", "print(C().size)")),
    supported("linked list of untyped objects", py("class Node:", "    def __init__(self, value):", "        self.value = value", "        self.next = None",
      "class Chain:", "    def __init__(self):", "        self.head = None", "    def add(self, value):", "        node = Node(value)", "        node.next = self.head",
      "        self.head = node", "    def first(self):", "        return self.head.value", "    def total(self):", "        result = 0",
      "        current = self.head", "        while current is not None:", "            result = result + current.value", "            current = current.next",
      "        return result", "chain = Chain()", "chain.add(4)", "chain.add(5)", "print(chain.total() + chain.first())")),
    supported("attribute filled from outside", py("class Node:", "    def __init__(self, value):", "        self.value = value", "        self.next = None",
      "a = Node(1)", "a.next = Node(2)", "print(a.next.value)")),
    supported("class docstring", py("class C:", "    \"\"\"A thing.\"\"\"", "    def f(self) -> int:", "        return 1", "print(C().f())")),
    supported("inheritance", py("class Animal:", "    def __init__(self, name: str):", "        self.name = name", "    def sound(self) -> str:",
      "        return \"...\"", "    def show(self):", "        print(self.name + self.sound())", "class Cat(Animal):", "    def __init__(self, name: str):", "        super().__init__(name)", "    def sound(self) -> str:",
      "        return \"Meow\"", "class Dog(Animal):", "    def __init__(self, name: str, age: int):", "        super().__init__(name)",
      "        self.age = age", "    def sound(self) -> str:", "        return \"Woof after \" + super().sound()",
      "for animal in [Cat(\"Mia\"), Dog(\"Rex\", 3)]:", "    animal.show()")),
    unsupported("inheritance from a library", py("class Wrong(Exception):", "    pass"), "class Wrong(Exception)"),
    unsupported("dataclass", py("from dataclasses import dataclass", "@dataclass", "class A:", "    x: int"), "@dataclass"),
    unsupported("property", py("class A:", "    @property", "    def x(self) -> int:", "        return 1"), "@property"),
    unsupported("classmethod", py("class A:", "    @classmethod", "    def make(cls):", "        return cls()"), "@classmethod"),
    unsupported("str method", py("class P:", "    def __str__(self) -> str:", "        return \"P\"", "print(P())"), "__str__"),
    unsupported("constructor without self", py("class Box:", "    def __init__(size):", "        pass"), "def __init__(size)")
  )

  val errors: Seq[RoundTripCase] = Seq(
    supported("raise and except", py("def checked(value: int) -> int:", "    if value < 0:", "        raise ValueError(\"negative\")", "    return value",
      "try:", "    print(checked(3))", "    print(checked(-1))", "except ValueError as e:", "    print(str(e))", "except Exception as error:", "    print(\"other\")")),
    supported("errors of the language", py("values = [1, 2]", "try:", "    print(values[5])", "except IndexError as e:", "    print(\"no such item\")",
      "try:", "    print(int(\"z\"))", "except ValueError as e:", "    print(\"no number\")")),
    // Java and Scala declare a variable before the block that makes it.
    supported("variables made in blocks", py("def price(drink: str) -> float:", "    if drink == \"water\":", "        cost = 1.0", "    elif drink == \"juice\":",
      "        cost = 1.5", "    else:", "        raise ValueError(drink)", "    return cost", "def amount(text: str) -> int:", "    try:", "        number = int(text)", "    except ValueError as e:", "        number = 3", "    return number",
      "print(price(\"juice\") * amount(\"z\"))")).copy(
      normalizedThrough = Map(Java -> py("def price(drink: str) -> float:", "    cost: float", "    if drink == \"water\":", "        cost = 1.0", "    elif drink == \"juice\":",
        "        cost = 1.5", "    else:", "        raise ValueError(drink)", "    return cost", "def amount(text: str) -> int:", "    number: int", "    try:", "        number = int(text)", "    except ValueError as e:", "        number = 3", "    return number",
        "print(price(\"juice\") * amount(\"z\"))"),
        Scala -> py("def price(drink: str) -> float:", "    cost: float = 0.0", "    if drink == \"water\":", "        cost = 1.0", "    elif drink == \"juice\":",
        "        cost = 1.5", "    else:", "        raise ValueError(drink)", "    return cost", "def amount(text: str) -> int:", "    number: int = 0", "    try:", "        number = int(text)", "    except ValueError as e:", "        number = 3", "    return number",
        "print(price(\"juice\") * amount(\"z\"))"))),
    // Java and Scala name every caught error.
    supported("except without a name", py("try:", "    raise KeyError(\"x\")", "except Exception:", "    print(1)")).copy(
      normalizedThrough = Map(Java -> py("try:", "    raise Exception(\"x\")", "except Exception as e:", "    print(1)"),
        Scala -> py("try:", "    raise KeyError(\"x\")", "except Exception as e:", "    print(1)"))),
    unsupported("finally", py("try:", "    print(1)", "finally:", "    print(2)"), "finally"),
    unsupported("bare except", py("try:", "    print(1)", "except:", "    print(2)"), "except")
  )

  val turtle: Seq[RoundTripCase] = Seq(
    supportedInternal("turtle star import", py("from turtle import *", "forward(100)", "right(90)")),
    supportedInternal("turtle module", py("import turtle", "turtle.forward(50)", "turtle.left(45)")),
    supportedInternal("turtle pen", py("from turtle import *", "penup()", "forward(10)", "pendown()", "forward(10)")),
    supportedInternal("turtle square", py("from turtle import *", "for _ in range(4):", "    forward(50)", "    right(90)"))
  )

  val broken: Seq[RoundTripCase] = Seq(
    unparsable("missing operand", py("x = = 1", "print(2)"), "x = = 1"),
    unparsable("unclosed call", py("print(1", "x = 2"), "print(1"),
    unparsable("stray indentation", py("print(1)", "    y = 2", "print(3)"), "y = 2"),
    unparsable("stray indentation in a function", py("def f():", "    x = 1", "        y = 2", "    print(x)", "f()"), "y = 2")
  )

  val cases: Seq[RoundTripCase] =
    literals ++ printing ++ arithmetic ++ comparisons ++ bitwise ++ variables ++ conversions ++ maths ++ texts ++ control ++
      functions ++ lists ++ classes ++ errors ++ turtle ++ broken
}
