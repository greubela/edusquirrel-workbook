package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, Scala}
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.editing.text.StructureEdits.{Attribute, Refusal, Request}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule
import munit.FunSuite

class StructureEditsSpec extends FunSuite {
  private def owner(name: String) = ProgramOwners.path(BeEntityName.fromCodeString(name))

  /** A Java function's path names its parameter types, a Python function's only its name. */
  private def function(owner: StructurePath, name: String, types: String*) =
    owner / StructureDefinition(StructureType.Function, name, Some(types.toVector))

  private def pythonFunction(owner: StructurePath, name: String) = owner / StructureDefinition(StructureType.Function, name)

  private def variable(owner: StructurePath, name: String) = owner / StructureDefinition(StructureType.Variable, name)

  private def edited(module: SingleModule, request: Request): (SingleModule, StructurePath) =
    StructureEdits.applied(module, request).fold(refusal => fail(s"$request refused: $refusal"), identity)

  test("Java members are added, changed and removed by path; duplicates and shared declarations are refused") {
    val main = owner("Main")
    val start = ProgrammingStateTextBased.readModule("class Main {\n  int size;\n  int a, b;\n\n  void keep() {\n  }\n}\n", Java)

    val (drawn, drawPath) = edited(start, Request.AddFunction(main, StructureEdits.Function("draw", "int length", "void", isStatic = false)))
    assertEquals(drawPath, function(main, "draw", "int"))
    assertEquals(StructureEdits.applied(drawn, Request.AddFunction(main, StructureEdits.Function("draw", "int other", "void", isStatic = true))), Left(Refusal.Exists))
    assertEquals(edited(drawn, Request.AddFunction(main, StructureEdits.Function("draw", "double length", "void", isStatic = true)))._2,
      function(main, "draw", "double"), "overloads differ by their parameter types")
    assertEquals(StructureEdits.applied(drawn, Request.AddFunction(main, StructureEdits.Function("2d", "", "void", isStatic = true))), Left(Refusal.InvalidName))
    assertEquals(StructureEdits.applied(drawn, Request.AddFunction(main, StructureEdits.Function("f", "", " ", isStatic = true))), Left(Refusal.MissingType))

    val (constructed, constructorPath) = edited(drawn, Request.AddConstructor(main, "int size, int other", assignAttributes = true))
    assertEquals(constructorPath, function(main, "Main", "int", "int"))
    assert(constructed.text.contains("  public Main(int size, int other) {\n    this.size = size;\n  }"), constructed.text)
    assertEquals(StructureEdits.applied(constructed, Request.AddConstructor(main, "int x, int y", assignAttributes = false)),
      Left(Refusal.Exists))

    val (counted, countPath) = edited(constructed, Request.SetAttribute(main, None, Attribute("count", "int")))
    assertEquals(countPath, variable(main, "count"))
    assert(counted.text.contains("  private int count;\n"), counted.text)
    assertEquals(StructureEdits.applied(counted, Request.SetAttribute(main, None, Attribute("size", "int"))), Left(Refusal.Exists))
    val (resized, _) = edited(counted, Request.SetAttribute(main, Some(variable(main, "size")),
      Attribute("size", "long", "3", BeVisibility.Package, isStatic = true)))
    assert(resized.text.contains("  static long size = 3;\n"), resized.text)
    assertEquals(StructureEdits.applied(resized, Request.SetAttribute(main, Some(variable(main, "a")), Attribute("a", "int"))),
      Left(Refusal.Ambiguous))
    assertEquals(StructureEdits.attribute(resized, variable(main, "size")).map(_.typeText), Right(Some("long")))

    val (removed, shown) = edited(resized, Request.Remove(function(main, "keep")))
    assertEquals(shown, main)
    assert(!removed.text.contains("keep"), removed.text)
    assert(!removed.text.contains("\n\n\n"), removed.text)
    assertEquals(StructureEdits.applied(removed, Request.Remove(function(main, "keep"))), Left(Refusal.NotFound))
  }

  test("Python members go where Python reads them; an emptied class holds pass") {
    val box = owner("Box")
    val module = StructurePath.moduleCode
    val start = ProgrammingStateTextBased.readModule("class Box:\n    pass\n\ndef main():\n    pass\n\nmain()\n", Python)

    val (helped, helperPath) = edited(start, Request.AddFunction(module, StructureEdits.Function("helper", "n", "int", isStatic = true)))
    assertEquals(helperPath, pythonFunction(module, "helper"))
    assert(helped.text.indexOf("def helper(n) -> int:") < helped.text.indexOf("def main"), helped.text)

    val (constructed, _) = edited(helped, Request.AddConstructor(box, "size", assignAttributes = true))
    assert(constructed.text.contains("class Box:\n    def __init__(self, size):\n        self.size = size\n"), constructed.text)
    assertEquals(StructureEdits.applied(constructed, Request.AddConstructor(box, "", assignAttributes = true)), Left(Refusal.Exists))
    val (sized, sizePath) = edited(constructed, Request.AddFunction(box, StructureEdits.Function("area", "", "", isStatic = false)))
    assertEquals(sizePath, pythonFunction(box, "area"))
    assert(sized.text.contains("    def area(self):\n        pass"), sized.text)
    val (counted, _) = edited(sized, Request.SetAttribute(box, None, Attribute("count", "int", "5")))
    assert(counted.text.contains("    count: int = 5"), counted.text)
    assertEquals(StructureEdits.applied(counted, Request.AddFunction(box, StructureEdits.Function("class", "", "", isStatic = false))), Left(Refusal.InvalidName))

    val emptied = Seq(pythonFunction(box, "__init__"), pythonFunction(box, "area"), variable(box, "count"))
      .foldLeft(counted)((current, path) => edited(current, Request.Remove(path))._1)
    assertEquals(emptied.definedClasses(BeEntityName.fromCodeString("Box")), "class Box:\n    pass")
  }

  test("a new class needs a free, valid name, by the one rule every language reads; placing it is the editor's") {
    val java = ProgrammingStateTextBased.readModule("class Main {\n}\n", Java)
    assertEquals(StructureEdits.newClass(java, " Shape "), Right(("class Shape {\n}\n", owner("Shape"))))
    assertEquals(StructureEdits.newClass(java, "Main"), Left(Refusal.Exists))
    assertEquals(StructureEdits.newClass(java, "a-b"), Left(Refusal.InvalidName))
    assertEquals(StructureEdits.newClass(java, "Größe"), Right(("class Größe {\n}\n", owner("Größe"))))
    assertEquals(StructureEdits.newClass(java, "a$b"), Left(Refusal.InvalidName))
    assertEquals(StructureEdits.newClass(java, "int"), Left(Refusal.InvalidName))
    val python = ProgrammingStateTextBased.readModule("x = 1\n", Python)
    assertEquals(StructureEdits.newClass(python, "Box"), Right(("class Box:\n    pass", owner("Box"))))
    assertEquals(StructureEdits.newClass(python, "Größe"), Right(("class Größe:\n    pass", owner("Größe"))))
    assertEquals(StructureEdits.newClass(python, "def"), Left(Refusal.InvalidName))
  }

  test("Scala members go to the class or its companion; a constructor is the class's parameters") {
    val dog = owner("Dog")
    val start = ProgrammingStateTextBased.readModule("class Dog {\n    private var age: Int = 0\n}\n\n@main def main(): Unit = {\n    println(1)\n}\n", Scala)

    val (barking, barkPath) = edited(start, Request.AddFunction(dog, StructureEdits.Function("bark", "times: Int", "Unit", isStatic = false)))
    assertEquals(barkPath.definitions.last.identifierGiven, "bark")
    assert(barking.text.startsWith("class Dog {\n    private var age: Int = 0\n\n    def bark(times: Int): Unit = {\n"), barking.text)

    val (counted, countPath) = edited(barking, Request.SetAttribute(dog, None, Attribute("count", "Int", isStatic = true)))
    assertEquals(countPath, variable(dog, "count"))
    assert(counted.text.contains("}\n\nobject Dog {\n    private var count: Int = 0\n}\n\n@main"), counted.text)
    val (created, _) = edited(counted, Request.AddFunction(dog, StructureEdits.Function("create", "", "Int", isStatic = true)))
    assert(created.text.contains("  private var count: Int = 0\n\n    def create(): Int = {"), created.text)
    val (moved, _) = edited(created, Request.SetAttribute(dog, Some(countPath), Attribute("count", "Int", "3")))
    assert(moved.text.indexOf("private var count: Int = 3") < moved.text.indexOf("object Dog"), moved.text)

    val (constructed, _) = edited(start, Request.AddConstructor(dog, "name: String, age: Int", assignAttributes = true))
    assert(constructed.text.startsWith("class Dog(var name: String, private var age: Int) {\n}"), constructed.text)
    val (written, _) = edited(start, Request.AddConstructor(dog, "val name: String", assignAttributes = false))
    assert(written.text.startsWith("class Dog(val name: String) {"), written.text)
    assertEquals(StructureEdits.applied(constructed, Request.AddConstructor(dog, "size: Int", assignAttributes = false)), Left(Refusal.Exists))
    val (renamed, _) = edited(constructed, Request.SetAttribute(dog, Some(variable(dog, "name")), Attribute("title", "String", visibility = BeVisibility.Public)))
    assert(renamed.text.startsWith("class Dog(var title: String, private var age: Int)"), renamed.text)

    val (helped, helperPath) = edited(start, Request.AddFunction(StructurePath.moduleCode, StructureEdits.Function("helper", "n: Int", "Int", isStatic = true)))
    assertEquals(helperPath.definitions.last.identifierGiven, "helper")
    assert(helped.text.trim.endsWith("def helper(n: Int): Int = {\n    \n}"), helped.text)
    assertEquals(edited(helped, Request.Remove(helperPath))._1.text.trim, start.text.trim)
    assertEquals(StructureEdits.applied(start, Request.AddFunction(dog, StructureEdits.Function("f", "", "", isStatic = false))), Left(Refusal.MissingType))
  }

  test("Scala classes written by indentation or without a body take members, too") {
    val dog = owner("Dog")
    val bare = ProgrammingStateTextBased.readModule("class Dog(var name: String)\n", Scala)
    assertEquals(edited(bare, Request.AddFunction(dog, StructureEdits.Function("f", "", "Unit", isStatic = false)))._1.text.trim,
      "class Dog(var name: String) {\n    def f(): Unit = {\n        \n    }\n}")
    val indented = ProgrammingStateTextBased.readModule("class Dog:\n    var age: Int = 0\n\n    def g(): Int = age\n", Scala)
    assertEquals(edited(indented, Request.AddFunction(dog, StructureEdits.Function("f", "", "Unit", isStatic = false)))._1.text.trim,
      "class Dog:\n    var age: Int = 0\n\n    def g(): Int = age\n\n    def f(): Unit = {\n        \n    }")
  }
}
