package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeFunctionKind}
import it.evadid.vm.conversion.dependencies.UnknownDependencies
import it.evadid.vm.conversion.dependencies.UnknownDependencies.UnknownCall
import it.evadid.vm.types.BeDataType
import it.evadid.vm.state.*
import munit.FunSuite

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.naming.BeEntityName

class UnknownDependencySpec extends FunSuite {
  private val program =
    """class Main {
      |  public static void main(String[] args) {
      |    System.out2.println("x");
      |    System.out2.println("x", 2);
      |    int size = Helper.size(3);
      |    String text = Config.screen.title.read();
      |    Object limit = Config.screen.limit;
      |    Config.screen.limit = size + 1;
      |    log(size, text);
      |    System.out.println(size);
      |  }
      |}""".stripMargin

  private def dependency(source: String, language: AppLanguage.ProgrammingLanguage = Java) =
    ProgrammingState.fromRaw(source, language, KnownDependencies.libraries).toBeExpression.unknownDependency

  test("unresolved calls are collected with their written paths; known and user definitions are not") {
    val calls = UnknownDependencies.calls(ProgramFixtures.java(program).toBeExpression.expression)
    assertEquals(calls.toSet, Set(UnknownCall(Seq("System", "out2", "println"), 1), UnknownCall(Seq("System", "out2", "println"), 2),
      UnknownCall(Seq("Helper", "size"), 1), UnknownCall(Seq("Config", "screen", "title", "read"), 0), UnknownCall(Seq("log"), 2)))
    assertEquals(dependency("class Main { static void main(String[] args) { Turtle.forward(10); System.out.println(1); draw(); }\n" +
      "  static void draw() {} }"), None, "turtle, system output and the program's own method are defined")
    assertEquals(dependency("from turtle import *\ndef draw():\n    forward(10)\n\ndraw()\nprint(1)", Python), None)
  }

  test("unknown attribute reads become attributes of the same classes; bound names are not unknown") {
    val expression = ProgramFixtures.java(program).toBeExpression.expression
    assertEquals(UnknownDependencies.attributes(expression), Seq(UnknownDependencies.UnknownAttribute(Seq("Config", "screen", "limit"))))
    val screen = dependency(program).get.memberClasses.find(_.name.spelling() == "ConfigScreen").get
    assertEquals(screen.attributes.map(attribute => attribute.signature.name.spelling() -> attribute.signature.attributeType),
      List("title" -> BeDataType.ClassType(BeEntityName.fromLiteral("ConfigScreenTitle")), "limit" -> BeDataType.AnyType))
    assertEquals(dependency("class Main { int size = 3; void f(Main other) { Object x = other.missing; } }"), None,
      "a member of a known parameter is a type error, not a missing dependency")
  }

  test("assignments to unknown attributes keep their source and make the attribute unknown") {
    val java = ProgramFixtures.java("class Main { static void main(String[] args) { int a = 2; Settings.limit = a * 3; } }").toBeExpression
    assertEquals(UnknownDependencies.attributes(java.expression), Seq(UnknownDependencies.UnknownAttribute(Seq("Settings", "limit"))))
    assert(ProgramFixtures.java("class Main { static void main(String[] args) { int a = 2; Settings.limit = a * 3; } }")
      .toBeExpression.toJavaCode.contains("Settings.limit = a * 3;"))
    val python = ProgramFixtures.python("a = 2\nSettings.limit = a * 3\n").toBeExpression
    assertEquals(python.unknownDependency.map(_.rootClasses.flatMap(_.attributes.map(_.signature.name.spelling()))), Some(List("limit")))
    assert(python.toPythonCode.contains("Settings.limit = a * 3"), python.toPythonCode)
    // A comparison is not an assignment, and a bound receiver is the program's own object.
    assertEquals(UnknownDependencies.attributes(ProgramFixtures.python("class P:\n    pass\n\np = P()\np.size = 2\n").toBeExpression.expression), Nil)
  }

  test("qualified paths become a static root class, attribute classes and their methods") {
    val unknown = dependency(program).getOrElse(fail("unknown calls expected"))

    def names(classes: List[BeDefineClass]) = classes.map(_.name.spelling())

    assertEquals(names(unknown.rootClasses), List("System", "Helper", "Config"))
    assertEquals(names(unknown.memberClasses), List("SystemOut2", "ConfigScreen", "ConfigScreenTitle"))
    val system = unknown.rootClasses.head
    assertEquals(system.attributes.map(attribute => attribute.signature.name.spelling() -> attribute.signature.attributeType),
      List("out2" -> BeDataType.ClassType(BeEntityName.fromLiteral("SystemOut2"))))
    val println = unknown.memberClasses.head.methods
    assertEquals(println.map(method => method.signature.name.spelling() -> method.signature.inputs.size), List("println" -> 1, "println" -> 2))
    assert(println.forall(_.signature.kind.isInstanceOf[BeFunctionKind.Method]))
    assert(unknown.rootClasses(1).methods.forall(_.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod]))
    assertEquals(unknown.definedFunctions.map(_.signature.name.spelling()), List("log"))
    val serialized: BeExpression = unknown
    assertEquals(upickle.default.read[BeExpression](upickle.default.write(serialized)), serialized)
  }
}
