package it.evadid.vm.conversion.layer

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.javacode.{JavaAstElement, JavaFrontend}
import it.evadid.vm.conversion.pythoncode.{PythonAstElement, PythonFrontend}
import munit.FunSuite
import scala.compiletime.testing.typeCheckErrors

class DeclarationQueriesSpec extends FunSuite {
  test("one consumer reads names, signatures, flags and source spans in both languages") {
    def signature(declarations: ProgramDeclarations): Vector[(String, String, Vector[String], Option[String], BeVisibility, Boolean)] =
      declarations.classes.flatMap(owner => owner.functions.map(function =>
        (owner.name, function.name, function.parameters.filterNot(_.name == "self").flatMap(_.typeText), function.returnType,
          function.modifiers.visibility, function.modifiers.isStatic)))

    val java = "class Box { public static int twice(int value) { return value * 2; } }"
    val python = "class Box:\n    @staticmethod\n    def twice(value: int) -> int:\n        return value * 2\n"
    val j = ProgrammingStateConverter.source(java, Java)
    val p = ProgrammingStateConverter.source(python, Python)
    assertEquals(signature(j.declarations), signature(p.declarations))
    for (source, declarations) <- Seq(java -> j.declarations, python -> p.declarations) do {
      val function = declarations.classes.head.functions.head
      assert(function.span.contains(function.syntaxSpan))
      assert(function.span.text(source).contains("twice"))
      assert(function.body.get.text(source).contains("return value * 2"))
      assertEquals(function.owner, Some("Box"))
    }
  }

  test("Java queries preserve constructors, overloads, interface defaults and nested ownership") {
    val source = "interface Shape { double PI = 3.14; void draw(); } class Box extends Base implements Shape { Box() {} int f(int n) { return n; } int f(String n) { return 1; } class Inner {} }"
    val declarations = ProgrammingStateConverter.source(source, Java).declarations
    assertEquals(declarations.topLevelClasses.map(_.name), Vector("Shape", "Box"))
    assertEquals(declarations.classes.map(_.outer), Vector(None, None, Some("Box")))
    val shape = declarations.classes.head
    assert(shape.isInterface && shape.modifiers.isAbstract)
    val field = shape.attributes.head
    assertEquals(field.modifiers, DeclarationModifiers(BeVisibility.Public, isStatic = true, isFinal = true))
    assertEquals(field.initializer, Some("3.14"))
    assert(shape.functions.head.modifiers.isAbstract && !shape.functions.head.hasBody)
    val box = declarations.classes(1)
    assertEquals(box.baseTypes, Vector("Base"))
    assertEquals(box.interfaces, Vector("Shape"))
    assert(box.functions.head.isConstructor)
    assertEquals(box.functions.filter(_.name == "f").map(_.parameters.head.typeText), Vector(Some("int"), Some("String")))
    assertEquals(declarations.functions, Vector.empty)
    assertEquals(declarations.allFunctions.size, 4)
  }

  test("Python queries keep module scope, nested functions and attributes separate") {
    val source =
      """limit: int = 2
        |def helper(value: int = 3, *, flag: bool = True):
        |    def nested():
        |        return value
        |    return nested()
        |class Box:
        |    count: int = 0
        |    def __init__(self):
        |        self.value = 1
        |        self.value = 2
        |    @abstractmethod
        |    def _draw(self):
        |        pass
        |    class Inner:
        |        pass
        |""".stripMargin
    val declarations = ProgrammingStateConverter.source(source, Python).declarations
    assertEquals(declarations.functions.map(_.name), Vector("helper"))
    assertEquals(declarations.functions.head.nestedFunctions.map(_.name), Vector("nested"))
    assertEquals(declarations.functions.head.parameters.map(_.text), Vector("value: int = 3", "*", "flag: bool = True"))
    assert(declarations.functions.head.parameters(1).isMarker)
    assertEquals(declarations.attributes.map(_.name), Vector("limit"))
    assertEquals(declarations.topLevelClasses.map(_.name), Vector("Box"))
    assertEquals(declarations.classes.map(_.outer), Vector(None, Some("Box")))
    val box = declarations.classes.head
    assertEquals(box.attributes.map(value => value.name -> value.modifiers.isStatic), Vector("count" -> true, "value" -> false))
    assertEquals(box.attributes.last.initializer, Some("1"))
    assert(box.functions.head.isConstructor)
    assertEquals(box.functions.last.modifiers.visibility, BeVisibility.Protected)
    assert(box.functions.last.modifiers.isAbstract)
    assertEquals(declarations.allFunctions.map(_.name), Vector("helper", "nested", "__init__", "_draw"))
  }

  test("a function-local class is not exposed as a module class") {
    val source = "def factory():\n    class Local:\n        pass\n    return Local\nclass Box:\n    pass\n"
    val declarations = ProgrammingStateConverter.source(source, Python).declarations
    assertEquals(declarations.topLevelClasses.map(_.name), Vector("Box"))
    assertEquals(declarations.classes.map(value => value.name -> value.outer), Vector("Local" -> Some("factory"), "Box" -> None))
    assertEquals(declarations.functions.map(_.name), Vector("factory"))
  }

  test("typed child traversal retains every parsed node and its source range") {
    def verify[T](tree: T)(using children: Children[T]): Unit = {
      val descendants = children.subtree(tree).toVector
      assertEquals(descendants.head, tree)
      assert(descendants.size > 5)
      val root = children.span(tree)
      assert(descendants.forall(node => children.span(node).start >= root.start && children.span(node).end <= root.end))
    }

    val j = JavaFrontend.parse(JavaFrontend.single("class Box { int f(int n) { return n + 1; } }")).orThrow.program.classDefinitions.head
    val p = PythonFrontend.parse(PythonFrontend.single("def f(n):\n    return n + 1\n")).orThrow.program.globalCode.head
    verify[JavaAstElement[Phase.Parsed]](j)
    verify[PythonAstElement[Parsed]](p)
  }

  test("adjusted language trees cannot be passed to Parsed queries or traversal") {
    assert(typeCheckErrors(
      """summon[it.evadid.vm.conversion.layer.Children[
      it.evadid.vm.conversion.javacode.JavaAstElement[it.evadid.vm.conversion.layer.Phase.Adjusted]]]""").nonEmpty)
    assert(typeCheckErrors(
      """summon[it.evadid.vm.conversion.layer.Declarations[
      it.evadid.vm.conversion.javacode.JavaAstElement[it.evadid.vm.conversion.layer.Phase.Adjusted]]]""").nonEmpty)
    assert(typeCheckErrors(
      """summon[it.evadid.vm.conversion.layer.Children[
      it.evadid.vm.conversion.pythoncode.PythonAstElement[it.evadid.vm.conversion.layer.Phase.Adjusted]]]""").nonEmpty)
    assert(typeCheckErrors(
      """summon[it.evadid.vm.conversion.layer.Declarations[
      it.evadid.vm.conversion.pythoncode.PythonAstElement[it.evadid.vm.conversion.layer.Phase.Adjusted]]]""").nonEmpty)
  }
}
