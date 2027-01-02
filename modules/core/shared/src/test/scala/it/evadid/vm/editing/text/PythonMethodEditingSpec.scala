package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.conversion.views.ModuleCodeUmlDiagram
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite
import it.evadid.vm.conversion.layer.SourceText

class PythonMethodEditingSpec extends FunSuite {
  test("method edits retain their class indentation and leave the next method untouched") {
    val code = "class Box:\n    def f(self):\n        return 1\n\n    def g(self):\n        return 2\n"
    val method = PythonMethodEditing.functions(code, Python, false).head
    val edited = code.take(method.span.start) + SourceText.indentedLike("def f(self):\n    return 3", method.span.text(code)) +
      code.drop(method.span.end)
    assert(edited.contains("    def f(self):\n        return 3\n"))
    assert(edited.endsWith("    def g(self):\n        return 2\n"))
    assert(PythonStructureWriter.readable(edited))
  }

  test("module helpers are declared before main is called; empty classes accept new methods") {
    val code = "import turtle\ndef main():\n    pass\nmain()\n"
    val edited = PythonStructureWriter.insert(code, "def step():\n    turtle.forward(2)", true)
    assert(edited.indexOf("def step") < edited.indexOf("def main"))
    assert(edited.startsWith("import turtle\n"))
    val owner = PythonStructureWriter.insert("class Box:\n    pass\n", "def f(self):\n    pass", false)
    assert(PythonStructureWriter.readable(owner))
    assertEquals(PythonMethodEditing.functions(owner, Python, false).map(_.name), Vector("f"))
  }

  test("dialog declarations reject keywords and incomplete syntax but accept Unicode names") {
    assert(SourceNames.validName("Größe", Python))
    assert(!SourceNames.validName("class", Python))
    assert(!SourceNames.validName("1step", Python))
    assert(!PythonStructureWriter.readable("def f():\n    x ="))
    assert(!PythonStructureWriter.readable("def f(class):\n    pass"))
  }

  test("Python classes and module functions populate the shared UML model") {
    val state = ProgrammingStateTextBased.readModule("def main():\n    pass\nmain()\nclass Box:\n    count: int = 2\n    def __init__(self, value: float):\n        self.value = value\n    @staticmethod\n    def f(n: float) -> float:\n        return n\n", Python)
    val diagram = ModuleCodeUmlDiagram(state.state)
    assertEquals(diagram.classes.head.functions.map(_.name), Seq("main"))
    val box = diagram.classes.find(_.name == "Box").get
    assertEquals(box.attributes.map(_.name).toSet, Set("count", "value"))
    assert(box.attributes.find(_.name == "count").get.isStatic)
    assert(!box.attributes.find(_.name == "value").get.isStatic)
    assert(box.functions.find(_.name == "f").get.isStatic)
  }

  test("a class is stored under the name it declares; module code stays") {
    val absent = BeEntityName.fromCodeString("Missing")
    assertEquals(PythonMethodEditing.ownerAfter(PythonMethodEditing.module, "class Other:\n    pass\n"), PythonMethodEditing.module)
    assertEquals(PythonMethodEditing.ownerAfter(absent, "print(3)"), absent)
  }

  test("empty classes and invalid names cannot produce phantom methods") {
    assertEquals(PythonMethodEditing.functions("class Empty:\n    pass\n", Python, false), Vector.empty)
    assert(!SourceNames.validName("", Python))
    assert(!SourceNames.validName("has-dash", Python))
    assert(!PythonStructureWriter.readable("def f(:\n"))
    val inserted = PythonStructureWriter.insert("x = 1\n", "def helper():\n    pass", true)
    assert(inserted.startsWith("x = 1\n"))
    assert(inserted.contains("def helper():"))
  }

  test("functions without a shared form are listed through their outline, with whole lines as spans") {
    val code = "def total(*values):\n    return 0\n\nclass Box:\n    @staticmethod\n    def f(n: float) -> float:\n        return n\n"
    val total = PythonMethodEditing.functions(code, Python, true)
    assertEquals(total.map(function => (function.name, function.parameters.map(_.text))), Vector(("total", Vector("*values"))))
    assertEquals(total.head.span.text(code), "def total(*values):\n    return 0\n")
    val methods = PythonMethodEditing.functions(code, Python, false)
    assertEquals(methods.map(function => (function.name, function.decorators, function.returnType)), Vector(("f", Vector("@staticmethod"), Some("float"))))
    assertEquals(methods.head.span.text(code), "    @staticmethod\n    def f(n: float) -> float:\n        return n\n")
  }
  test("validation checks functions in conditional scopes and accepts parameter markers") {
    assert(!PythonStructureWriter.readable("if True:\n    def helper(class):\n        pass\n"))
    assert(PythonStructureWriter.readable("def helper(value, /, *, flag=True):\n    pass\n"))
  }

  test("inserting into an empty class retains trailing comments and surrounding module text") {
    val source = "class Box:\n    pass\n# keep this comment\n"
    val edited = PythonStructureWriter.insert(source, "def helper(self):\n    pass", false)
    assert(edited.contains("# keep this comment"))
    assert(PythonStructureWriter.readable(edited))
    val mixed = "class Box:\n    pass\nprint(1)\n"
    assert(PythonStructureWriter.insert(mixed, "def helper(self):\n    pass", false).contains("print(1)"))
  }

  test("an empty class accepts a decorated method and then an attribute") {
    val initial = "class Box:\n    pass\n"
    val method = PythonStructureWriter.insert(initial, "@staticmethod\ndef size(n: float) -> float:\n    pass", false)
    assertEquals(method, "class Box:\n    @staticmethod\n    def size(n: float) -> float:\n        pass\n")
    assert(PythonStructureWriter.readable(method), method)
    val attribute = PythonStructureWriter.insert(method, "count: int = 5", false)
    assert(PythonStructureWriter.readable(attribute), attribute)
    assert(attribute.contains("count: int = 5"), attribute)
  }

}
