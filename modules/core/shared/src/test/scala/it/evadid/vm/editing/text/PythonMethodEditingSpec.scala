package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.views.PythonUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

class PythonMethodEditingSpec extends FunSuite {
  test("method edits retain their class indentation and leave the next method untouched") {
    val code = "class Box:\n    def f(self):\n        return 1\n\n    def g(self):\n        return 2\n"
    val method = PythonMethodEditing.functions(code, false).head
    val edited = code.take(method.span.start) + it.evadid.vm.conversion.layer.SourceText.indentedLike("def f(self):\n    return 3", method.span.text(code)) +
      code.drop(method.span.end)
    assert(edited.contains("    def f(self):\n        return 3\n"))
    assert(edited.endsWith("    def g(self):\n        return 2\n"))
    assert(PythonMethodEditing.valid(edited))
  }

  test("module helpers are declared before main is called; empty classes accept new methods") {
    val code = "import turtle\ndef main():\n    pass\nmain()\n"
    val edited = PythonMethodEditing.insert(code, "def step():\n    turtle.forward(2)", true)
    assert(edited.indexOf("def step") < edited.indexOf("def main"))
    assert(edited.startsWith("import turtle\n"))
    val owner = PythonMethodEditing.insert("class Box:\n    pass\n", "def f(self):\n    pass", false)
    assert(PythonMethodEditing.valid(owner))
    assertEquals(PythonMethodEditing.functions(owner, false).map(_.name), Vector("f"))
  }

  test("dialog declarations reject keywords and incomplete syntax but accept Unicode names") {
    assert(PythonMethodEditing.validName("Größe"))
    assert(!PythonMethodEditing.validName("class"))
    assert(!PythonMethodEditing.validName("1step"))
    assert(!PythonMethodEditing.valid("def f():\n    x ="))
    assert(!PythonMethodEditing.valid("def f(class):\n    pass"))
  }

  test("Python classes and module functions populate the shared UML model") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("def main():\n    pass\nmain()\nclass Box:\n    count: int = 2\n    def __init__(self, value: float):\n        self.value = value\n    @staticmethod\n    def f(n: float) -> float:\n        return n\n", Python)
    val diagram = PythonUmlDiagram(state)
    assertEquals(diagram.classes.head.functions.map(_.name), Seq("main"))
    val box = diagram.classes.find(_.name == "Box").get
    assertEquals(box.attributes.map(_.name).toSet, Set("count", "value"))
    assert(box.attributes.find(_.name == "count").get.isStatic)
    assert(!box.attributes.find(_.name == "value").get.isStatic)
    assert(box.functions.find(_.name == "f").get.isStatic)
    val renamed = PythonMethodEditing.updated(state, BeEntityName.fromCodeString("Box"), "class Renamed:\n    pass\n")
    assert(!renamed.definedClasses.contains(BeEntityName.fromCodeString("Box")))
    assert(renamed.definedClasses.contains(BeEntityName.fromCodeString("Renamed")))
  }

  test("source replacement distinguishes the module from class definitions") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("print(1)\nclass Box:\n    pass\n", Python)
    assertEquals(PythonMethodEditing.source(state, PythonMethodEditing.module), Some(state.mainScript))
    val absent = BeEntityName.fromCodeString("Missing")
    assertEquals(PythonMethodEditing.source(state, absent), None)
    val edited = PythonMethodEditing.updated(state, PythonMethodEditing.module, "print(2)\n")
    assertEquals(edited.mainScript, "print(2)", "the committed owners are read from the joined text")
    assertEquals(edited.definedClasses, state.definedClasses)
    assertEquals(PythonMethodEditing.ownerAfter(PythonMethodEditing.module, "class Other:\n    pass\n"), PythonMethodEditing.module)
    assertEquals(PythonMethodEditing.ownerAfter(absent, "print(3)"), absent)
  }

  test("empty classes and invalid names cannot produce phantom methods") {
    assertEquals(PythonMethodEditing.functions("class Empty:\n    pass\n", false), Vector.empty)
    assert(!PythonMethodEditing.validName(""))
    assert(!PythonMethodEditing.validName("has-dash"))
    assert(!PythonMethodEditing.valid("def f(:\n"))
    val inserted = PythonMethodEditing.insert("x = 1\n", "def helper():\n    pass", true)
    assert(inserted.startsWith("x = 1\n"))
    assert(inserted.contains("def helper():"))
  }

  test("functions without a shared form are listed through their outline, with whole lines as spans") {
    val code = "def total(*values):\n    return 0\n\nclass Box:\n    @staticmethod\n    def f(n: float) -> float:\n        return n\n"
    val total = PythonMethodEditing.functions(code, true)
    assertEquals(total.map(function => (function.name, function.parameters.map(_.text))), Vector(("total", Vector("*values"))))
    assertEquals(total.head.span.text(code), "def total(*values):\n    return 0\n")
    val methods = PythonMethodEditing.functions(code, false)
    assertEquals(methods.map(function => (function.name, function.decorators, function.returnType)), Vector(("f", Vector("@staticmethod"), Some("float"))))
    assertEquals(methods.head.span.text(code), "    @staticmethod\n    def f(n: float) -> float:\n        return n\n")
  }
  test("validation checks functions in conditional scopes and accepts parameter markers") {
    assert(!PythonMethodEditing.valid("if True:\n    def helper(class):\n        pass\n"))
    assert(PythonMethodEditing.valid("def helper(value, /, *, flag=True):\n    pass\n"))
  }

  test("inserting into an empty class retains trailing comments and surrounding module text") {
    val source = "class Box:\n    pass\n# keep this comment\n"
    val edited = PythonMethodEditing.insert(source, "def helper(self):\n    pass", false)
    assert(edited.contains("# keep this comment"))
    assert(PythonMethodEditing.valid(edited))
    val mixed = "class Box:\n    pass\nprint(1)\n"
    assert(PythonMethodEditing.insert(mixed, "def helper(self):\n    pass", false).contains("print(1)"))
  }

  test("an empty class accepts a decorated method and then an attribute") {
    val initial = "class Box:\n    pass\n"
    val method = PythonMethodEditing.insert(initial, "@staticmethod\ndef size(n: float) -> float:\n    pass", false)
    assertEquals(method, "class Box:\n    @staticmethod\n    def size(n: float) -> float:\n        pass\n")
    assert(PythonMethodEditing.valid(method), method)
    val attribute = PythonMethodEditing.insert(method, "count: int = 5", false)
    assert(PythonMethodEditing.valid(attribute), attribute)
    assert(attribute.contains("count: int = 5"), attribute)
  }

}
