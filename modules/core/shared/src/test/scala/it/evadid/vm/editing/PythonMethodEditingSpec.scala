package it.evadid.vm.editing

import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStatePythonStructured
import munit.FunSuite

class PythonMethodEditingSpec extends FunSuite {
  test("method edits retain their class indentation and leave the next method untouched") {
    val code = "class Box:\n    def f(self):\n        return 1\n\n    def g(self):\n        return 2\n"
    val method = PythonMethodEditing.functions(code, false).head
    val edited = code.take(method.span.start) + it.evadid.vm.parsing.source.SourceText.indentedLike("def f(self):\n    return 3", method.span.text(code)) +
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

  test("renaming a class in its source renames its stored entry") {
    val state = ProgrammingStatePythonStructured.fromRaw("def main():\n    pass\nmain()\nclass Box:\n    count: int = 2\n")
    val renamed = PythonMethodEditing.updated(state, BeEntityName.fromCodeString("Box"), "class Renamed:\n    pass\n")
    assert(!renamed.definedClasses.contains(BeEntityName.fromCodeString("Box")))
    assert(renamed.definedClasses.contains(BeEntityName.fromCodeString("Renamed")))
  }

  test("source replacement distinguishes the module from class definitions") {
    val state = ProgrammingStatePythonStructured.fromRaw("print(1)\nclass Box:\n    pass\n")
    assertEquals(PythonMethodEditing.source(state, PythonMethodEditing.module), Some(state.mainScript))
    val absent = BeEntityName.fromCodeString("Missing")
    assertEquals(PythonMethodEditing.source(state, absent), None)
    val edited = PythonMethodEditing.updated(state, PythonMethodEditing.module, "print(2)\n")
    assertEquals(edited.mainScript, "print(2)\n")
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
}
