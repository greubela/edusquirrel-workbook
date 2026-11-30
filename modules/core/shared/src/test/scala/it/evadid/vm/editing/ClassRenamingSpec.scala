package it.evadid.vm.editing

import munit.FunSuite

class ClassRenamingSpec extends FunSuite {
  test("Java renames the class, its constructor and type uses, but not same-named fields, parameters or methods") {
    val box = "class Box { Box(int n) {} static int count; int Box() { return 1; } }"
    val main = "public class Main { static int Box = 0; public static void main(String[] args) { Box b = new Box(2); " +
      "java.util.List<Box> all = null; int x = Box + 1; String s = \"Box\"; // Box\n } static void f(Box Box) { Box.count = 1; } }"
    assertEquals(ClassRenaming.java(Seq(box, main), "Box", "Crate"), Some(Seq(
      "class Crate { Crate(int n) {} static int count; int Box() { return 1; } }",
      "public class Main { static int Box = 0; public static void main(String[] args) { Crate b = new Crate(2); " +
        "java.util.List<Crate> all = null; int x = Box + 1; String s = \"Box\"; // Box\n } static void f(Crate Box) { Box.count = 1; } }")))
  }

  test("Java uses of the class in value positions are renamed where nothing shadows it") {
    val main = "public class Main { public static void main(String[] args) { Box.count = Box.make(); } }"
    assertEquals(ClassRenaming.java(Seq(main), "Box", "Crate"),
      Some(Seq("public class Main { public static void main(String[] args) { Crate.count = Crate.make(); } }")))
  }

  test("Python renames the class, its calls and annotations, but not parameters, locals, members, strings or comments") {
    val box = "class Box:\n    def __init__(self, n: int):\n        self.n = n\n    def grow(self, Box: int):\n        return Box\n"
    val main = "def make(n):\n    return Box(n)\ndef keep(Box):\n    return Box\ndef local():\n    Box = 3\n    return Box\n" +
      "b: Box = Box(1)\nprint('Box', b.Box)  # Box\nmake(Box=2)\n"
    assertEquals(ClassRenaming.python(Seq(box, main), "Box", "Crate"), Some(Seq(
      "class Crate:\n    def __init__(self, n: int):\n        self.n = n\n    def grow(self, Box: int):\n        return Box\n",
      "def make(n):\n    return Crate(n)\ndef keep(Box):\n    return Box\ndef local():\n    Box = 3\n    return Box\n" +
        "b: Crate = Crate(1)\nprint('Box', b.Box)  # Box\nmake(Box=2)\n")))
  }

  test("a source with unreadable parts is not renamed") {
    assertEquals(ClassRenaming.python(Seq("class Box(:\n"), "Box", "Crate"), None)
  }
}
