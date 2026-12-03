package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.*
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

/** Java classes as the diagram's model: boxes, their lines, relations and the declarations selections carry. Rendering
  * them is the client's (`UmlStructureSelectorSpec`).
  */
class JavaUmlDiagramSpec extends FunSuite {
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
  private val state = ProgrammingStateInternalRepresentation.fromRaw("import java.util.*;\n\n" + coach + "\n\n" + player, Java)

  test("classes become UML boxes with attribute and function lines in source order") {
    val diagram = JavaUmlDiagram(state)
    assertEquals(diagram.classes.map(_.name), Seq("Coach", "Player"))
    val Seq(coachBox, playerBox) = diagram.classes: @unchecked
    assertEquals(coachBox.code, coach)
    assertEquals(coachBox.attributes.map(_.label), Seq("+name: String", "+role: String", "+experience: int"))
    assertEquals(coachBox.functions.map(_.label), Seq("+trainTeam(): void", "+makeStrategy(): void"))
    assertEquals(playerBox.attributes.map(_.label), Seq("-count: int", "#position: String", "~jerseyNumber: int"))
    assertEquals(playerBox.functions.map(_.label), Seq("+Player(position: String, jerseyNumber: int)",
      "+toString(): String", "+train(plan: java.util.Map<String, Integer>): void", "+train(): void"))
    assertEquals(playerBox.attributes.map(_.isStatic), Seq(true, false, false))
  }

  test("interfaces, inheritance and attribute associations use the shared UML model") {
    val diagram = JavaUmlDiagram(ProgrammingStateInternalRepresentation.fromRaw(
      "interface Named { String name(); } class Base {} " +
        "class Team extends Base implements Named { java.util.List<Player> players; void act() { Coach.train(); } } " +
        "class Player {} class Coach {}", Java))
    val named = diagram.classes.find(_.name == "Named").get
    assert(named.isInterface)
    assert(named.functions.head.isAbstract)
    assert(diagram.relations.contains(UmlRelation("Team", "Base", UmlRelation.Kind.Inheritance)))
    assert(diagram.relations.contains(UmlRelation("Team", "Named", UmlRelation.Kind.Realization)))
    assert(diagram.relations.contains(UmlRelation("Team", "Player", UmlRelation.Kind.Association, Some("players"), many = true)))
    assert(!diagram.relations.exists(_.to == "Coach"), "using a class draws no arrow")
  }

  test("entities carry the full declarations; overloads are told apart") {
    val diagram = JavaUmlDiagram(state)
    val playerBox = diagram.classes(1)
    assertEquals(diagram.entity(playerBox.key), Some(UmlSelectedEntity(UmlEntityKind.Class, "Player", player)))
    assertEquals(playerBox.attributes.head.entity, UmlSelectedEntity(UmlEntityKind.Attribute, "count", "private static int count;"))
    val Seq(_, toString, first, second) = playerBox.functions.map(_.entity): @unchecked
    assertEquals(toString, UmlSelectedEntity(UmlEntityKind.Function, "toString", "@Override public String toString() { return position; }"))
    assertEquals(first.fullCode, "public void train(java.util.Map<String, Integer> plan) { }")
    assertEquals(second.fullCode, "public void train() { }")
    assertEquals(playerBox.functions.map(_.key.member.map(_.occurrence)), Seq(Some(0), Some(0), Some(0), Some(1)))
  }
}
