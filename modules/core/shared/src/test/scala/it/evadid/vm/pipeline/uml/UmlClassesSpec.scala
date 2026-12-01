package it.evadid.vm.pipeline.uml

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.pipeline.{ControllerPipelines, PipelineResult, PipelineStepId}
import it.evadid.vm.structure.JavaUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured
import munit.FunSuite

class UmlClassesSpec extends FunSuite {
  private def diagram(code: String): UmlClassDiagram = ControllerPipelines.javaUml(code) match {
    case PipelineResult.Succeeded(output, _) => output.classes
    case failed: PipelineResult.Failed => fail(failed.toString)
  }

  private def box(found: UmlClassDiagram, name: String): UmlClass =
    found.classes.find(_.name == name).getOrElse(fail(found.classes.map(_.name).toString))

  private val coach =
    """public class Coach {
      |    public String name;
      |    public String role;
      |    public int experience = 3;
      |    public void trainTeam() { }
      |    public void makeStrategy() { }
      |}""".stripMargin
  private val player =
    """public class Player {
      |    private static int count;
      |    protected String position;
      |    int jerseyNumber;
      |    public Player(final String position, int jerseyNumber) { this.position = position; }
      |    @Override public String toString() { return position; }
      |    public void train(java.util.Map<String, Integer> plan) { }
      |    public void train() { }
      |    static { count = 0; }
      |}""".stripMargin

  test("the route reads the text, then draws its classes") {
    assertEquals(ControllerPipelines.javaUml.steps.map(_.id), Vector(PipelineStepId("java-syntax"), PipelineStepId("java-uml-classes")))
  }

  test("classes become boxes with attributes and functions in source order, overloads told apart") {
    val state = ProgrammingStateJavaStructured.fromRaw("import java.util.*;\n\n" + coach + "\n\n" + player)
    val found = JavaUmlDiagram(state)
    assertEquals(found.classes.map(_.name), Seq("Coach", "Player"))
    val Seq(coachBox, playerBox) = found.classes: @unchecked
    assertEquals(coachBox.code, coach)
    assertEquals(coachBox.attributes.map(_.label), Seq("+name: String", "+role: String", "+experience: int"))
    assertEquals(coachBox.functions.map(_.label), Seq("+trainTeam(): void", "+makeStrategy(): void"))
    assertEquals(playerBox.attributes.map(_.label), Seq("-count: int", "#position: String", "~jerseyNumber: int"))
    assertEquals(playerBox.attributes.map(_.isStatic), Seq(true, false, false))
    assertEquals(playerBox.functions.map(_.label), Seq("+Player(position: String, jerseyNumber: int)",
      "+toString(): String", "+train(plan: java.util.Map<String, Integer>): void", "+train(): void"))
    assertEquals(playerBox.functions.map(_.key.member.map(_.occurrence)), Seq(Some(0), Some(0), Some(0), Some(1)))
    assertEquals(found.entity(playerBox.key), Some(UmlSelectedEntity(UmlEntityKind.Class, "Player", player)))
    assertEquals(playerBox.attributes.head.entity, UmlSelectedEntity(UmlEntityKind.Attribute, "count", "private static int count;"))
    assertEquals(playerBox.functions(1).entity.fullCode, "@Override public String toString() { return position; }")
    assertEquals(playerBox.functions(2).entity.fullCode, "public void train(java.util.Map<String, Integer> plan) { }")
    assertEquals(found.sourceKey(playerBox.key), Some(BeEntityName.fromCodeString("Player")))
  }

  test("interfaces, inheritance and associations from field types; using a class draws no arrow") {
    val found = diagram("interface Named { String name(); } class Base {} " +
      "class Team extends Base implements Named { java.util.List<Player> players; Coach coach; void act() { Coach.train(); } } " +
      "class Player {} class Coach {}")
    val named = box(found, "Named")
    assert(named.isInterface && named.isAbstract)
    assertEquals(named.functions.map(member => (member.label, member.isAbstract)), Seq("+name(): String" -> true))
    assertEquals(found.relations, Seq(UmlRelation("Team", "Base", UmlRelation.Kind.Inheritance),
      UmlRelation("Team", "Named", UmlRelation.Kind.Realization),
      UmlRelation("Team", "Player", UmlRelation.Kind.Association, Some("players"), many = true),
      UmlRelation("Team", "Coach", UmlRelation.Kind.Association, Some("coach"))))
  }

  test("unsupported declarations are shown from their outlines; nested classes follow their outer class") {
    val found = diagram(
      """public class Student extends Person implements Comparable<Student>, java.io.Serializable {
        |  private String name;
        |  protected static int count = 0;
        |  int a, b = 2;
        |  public static final List<Map<String, Course>> grades = new ArrayList<>();
        |  Tutor[] tutors;
        |
        |  public Student(String name, int age) { this.name = name; }
        |  Student() { }
        |  @Override
        |  public String toString() { return name; }
        |  private static <T> T first(List<T> values, String... rest) { return values.get(0); }
        |  static { count = 1; }
        |  class Inner { void f() { } }
        |}
        |""".stripMargin)
    assertEquals(found.classes.map(_.name), Seq("Student", "Inner"))
    val student = box(found, "Student")
    assertEquals(student.attributes.map(_.label), Seq("-name: String", "#count: int", "~a: int", "~b: int",
      "+grades: List<Map<String, Course>>", "~tutors: Tutor[]"))
    assertEquals(student.attributes(3).code, "int a, b = 2;")
    assertEquals(student.functions.map(_.label), Seq("+Student(name: String, age: int)", "~Student()", "+toString(): String",
      "-first(values: List<T>, rest: String...): T"))
    assert(student.functions.last.isStatic)
    assertEquals(box(found, "Inner").functions.map(_.label), Seq("~f(): void"))
    assertEquals(found.relations, Seq(UmlRelation("Student", "Person", UmlRelation.Kind.Inheritance),
      UmlRelation("Student", "Comparable", UmlRelation.Kind.Realization), UmlRelation("Student", "Serializable", UmlRelation.Kind.Realization),
      UmlRelation("Student", "Course", UmlRelation.Kind.Association, Some("grades"), many = true),
      UmlRelation("Student", "Tutor", UmlRelation.Kind.Association, Some("tutors"), many = true)))
  }

  test("interface members are public, fields static and final, methods without a body abstract") {
    val found = diagram("interface Shape extends Named { double PI = 3.14; double area(); default String label() { return \"shape\"; } } " +
      "abstract class Base { protected abstract void run(); }")
    val shape = box(found, "Shape")
    assertEquals(shape.attributes.map(member => (member.label, member.isStatic)), Seq("+PI: double" -> true))
    assertEquals(shape.functions.map(member => (member.label, member.isAbstract)), Seq("+area(): double" -> true, "+label(): String" -> false))
    val base = box(found, "Base")
    assert(base.isAbstract && !base.isInterface)
    assertEquals(base.functions.map(member => (member.label, member.isAbstract)), Seq("#run(): void" -> true))
    assert(found.relations.contains(UmlRelation("Shape", "Named", UmlRelation.Kind.Inheritance)))
  }

  test("Main is the class as written, with its main method and static members") {
    val found = diagram("class Main {\n  static int count = 0;\n  public static void main(String[] args) { draw(); }\n  static void draw() { }\n}")
    val main = box(found, "Main")
    assertEquals(main.attributes.map(_.label), Seq("~count: int"))
    assertEquals(main.functions.map(_.label), Seq("+main(args: String[]): void", "~draw(): void"))
    assert(main.members.forall(_.isStatic))
  }

  test("a class without a readable class is a box of its text; unreadable members are not shown") {
    val state = ProgrammingStateJavaStructured(Map(BeEntityName.fromCodeString("Open") -> "class Open { void f() {"),
      ProgrammingStateJavaStructured.empty.metaInformation)
    val Seq(open) = JavaUmlDiagram(state).classes: @unchecked
    assertEquals((open.name, open.code, open.members), ("open", "class Open { void f() {", Nil), "named by its entry")
    assertEquals(box(diagram("class A { int x; this is not java; void f() { } }"), "A").members.map(_.label), Seq("~x: int", "~f(): void"))
  }

  test("Python's classes come from the same builder: attributes from the class body and __init__, decorators, underscores") {
    val read = ControllerPipelines.pythonUml(
      """class Shape:
        |    count: int = 0
        |
        |    def __init__(self, size: float):
        |        self.size = size
        |        self._area = 0
        |
        |    @staticmethod
        |    def make() -> "Shape":
        |        return Shape(1)
        |
        |class Square(Shape):
        |    pass
        |
        |def helper(x: int) -> int:
        |    return x
        |""".stripMargin).toOption.getOrElse(fail("not read"))
    val shape = read.classes.classes.find(_.name == "Shape").getOrElse(fail(read.toString))
    assertEquals(shape.attributes.map(member => member.label -> member.isStatic), Seq("+count: int" -> true, "+size" -> false, "#_area" -> false))
    assertEquals(shape.functions.map(member => member.label -> member.isStatic), Seq("+__init__(size: float)" -> false, "+make(): Shape" -> true))
    assertEquals(read.classes.relations, Seq(UmlRelation("Square", "Shape", UmlRelation.Kind.Inheritance)))
    assertEquals(read.module.functions.map(member => member.label -> member.isStatic), Seq("+helper(x: int): int" -> true))
    assertEquals(ControllerPipelines.pythonUml.steps.map(_.id), Vector(PipelineStepId("python-syntax"), PipelineStepId("python-uml-classes")))
  }
}
