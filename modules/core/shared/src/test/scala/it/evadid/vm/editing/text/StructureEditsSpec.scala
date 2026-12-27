package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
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

    val (drawn, drawPath) = edited(start, Request.AddFunction(main, "draw", "int length", "void", isStatic = false))
    assertEquals(drawPath, function(main, "draw", "int"))
    assertEquals(StructureEdits.applied(drawn, Request.AddFunction(main, "draw", "int other", "void", isStatic = true)), Left(Refusal.Exists))
    assertEquals(edited(drawn, Request.AddFunction(main, "draw", "double length", "void", isStatic = true))._2,
      function(main, "draw", "double"), "overloads differ by their parameter types")
    assertEquals(StructureEdits.applied(drawn, Request.AddFunction(main, "2d", "", "void", isStatic = true)), Left(Refusal.InvalidName))
    assertEquals(StructureEdits.applied(drawn, Request.AddFunction(main, "f", "", " ", isStatic = true)), Left(Refusal.MissingType))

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

    val (helped, helperPath) = edited(start, Request.AddFunction(module, "helper", "n", "int", isStatic = true))
    assertEquals(helperPath, pythonFunction(module, "helper"))
    assert(helped.text.indexOf("def helper(n) -> int:") < helped.text.indexOf("def main"), helped.text)

    val (constructed, _) = edited(helped, Request.AddConstructor(box, "size", assignAttributes = true))
    assert(constructed.text.contains("class Box:\n    def __init__(self, size):\n        self.size = size\n"), constructed.text)
    assertEquals(StructureEdits.applied(constructed, Request.AddConstructor(box, "", assignAttributes = true)), Left(Refusal.Exists))
    val (sized, sizePath) = edited(constructed, Request.AddFunction(box, "area", "", "", isStatic = false))
    assertEquals(sizePath, pythonFunction(box, "area"))
    assert(sized.text.contains("    def area(self):\n        pass"), sized.text)
    val (counted, _) = edited(sized, Request.SetAttribute(box, None, Attribute("count", "int", "5")))
    assert(counted.text.contains("    count: int = 5"), counted.text)
    assertEquals(StructureEdits.applied(counted, Request.AddFunction(box, "class", "", "", isStatic = false)), Left(Refusal.InvalidName))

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
}
