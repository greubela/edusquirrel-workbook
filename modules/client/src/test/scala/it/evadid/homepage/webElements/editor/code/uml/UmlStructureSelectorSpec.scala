package it.evadid.homepage.webElements.editor.code.uml

import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import it.evadid.vm.BeProgram
import it.evadid.vm.structure.{BeUmlDiagram, JavaLibraryClasses}
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.datastructures.uml.*
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured
import org.scalajs.dom

class UmlStructureSelectorSpec extends EditorDomSuite {
  private val labels = UmlDiagramLabels(id => Val(Map("classdiagram-libraryclass" -> "library", "classdiagram-libraryclasshint" -> "view only",
    "classdiagram-unknownclass" -> "unknown", "classdiagram-impliedmemberhint" -> "implied").getOrElse(id.entryKey, id.entryKey)))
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
      |    public Player(String position, int jerseyNumber) { this.position = position; }
      |    public void practice(int hours) { }
      |    public void train() { }
      |}""".stripMargin
  private val state = ProgrammingStateJavaStructured.fromRaw(coach + "\n\n" + player)
  /** The program's class diagram, from its expression, as the editors show it. */
  private def diagramOf(program: ProgrammingState) =
    BeUmlDiagram(BeProgram(program.toBeExpression.expression), Some(it.evadid.core.datastructures.language.AppLanguage.Java))

  test("interfaces show their stereotype") {
    val named = UmlClass(it.evadid.vm.naming.BeEntityName.fromCodeString("Named"), "Named", "", isAbstract = true, Nil, Nil,
      UmlClassOrigin.Program, isInterface = true)
    val selection = Var(Option.empty[UmlEntityKey])
    val unmount = mount(UmlStructureSelector(Val(UmlClassDiagram(Seq(named))), selection.signal, selection.writer.contramap(Some(_)),
      labels = labels).getDomElement())
    try assertEquals(dom.document.querySelector(".uml-class__stereotype").textContent, "«interface»")
    finally unmount()
  }

  test("relationship routes meet the boxes and do not draw self or overlapping arrows") {
    import UmlRelationLayout.*
    val relation = UmlRelation("Child", "Parent", UmlRelation.Kind.Inheritance)
    val upper = UmlRelationBox(0, 0, 100, 50)
    val lower = UmlRelationBox(150, 100, 100, 50)
    assertEquals(route(relation, lower, upper).map(_.path), Some("M 200 100 V 75 H 50 V 50"))
    assertEquals(route(relation, upper, UmlRelationBox(150, 0, 100, 50)).map(_.path), Some("M 100 25 H 125 V 25 H 150"))
    assertEquals(route(relation.copy(to = "Child"), lower, upper), None)
    assertEquals(route(relation, upper, upper), None)
  }

  test("the generated Turtle library is a read-only box beside the program's classes") {
    // As in a downloaded project, which adds the library's class after the program.
    val source = ProgrammingState.fromRaw("forward(10)", it.evadid.core.datastructures.language.AppLanguage.Python).toJavaCode + "\n\n" +
      it.evadid.vm.conversion.dependencies.KnownDependencies.turtle.definition(it.evadid.core.datastructures.language.AppLanguage.Java).get
    assert(source.contains("class Turtle {"), source)
    val program = ProgrammingStateJavaStructured.fromRaw(source)
    val selection = Var(Option.empty[UmlEntityKey])
    // As the structure editor composes it: the program's classes, then its dependencies' read-only boxes.
    val diagram = diagramOf(program).including(JavaLibraryClasses(KnownDependencies.providedIn(program.availableDependencies, ProgrammingEnvironment.all), None))
    val selector = UmlStructureSelector(Val(diagram), selection.signal, selection.writer.contramap(Some(_)),
      classFooter = _ => span(cls := "spec-footer"), labels = labels)
    val unmount = mount(selector.getDomElement())
    try {
      def boxes = (0 until dom.document.querySelectorAll(".uml-class").length).map(dom.document.querySelectorAll(".uml-class")(_))
      def turtle = boxes.find(_.querySelector(".uml-class__header").textContent.contains("Turtle")).getOrElse(fail("No Turtle box"))
      assertEquals(boxes.size, 2)
      assert(turtle.classList.contains("uml-class--library"))
      assertEquals(turtle.querySelector(".uml-class__stereotype").textContent, "«library»")
      assertEquals(turtle.getAttribute("title"), "view only")
      assertEquals(turtle.querySelectorAll("button.uml-entry").length, 0)
      assertEquals(turtle.querySelectorAll(".spec-footer").length, 0)
      assert(turtle.querySelectorAll(".uml-entry--readonly").length > 1)
      assertEquals(dom.document.querySelectorAll(".spec-footer").length, 1)
    } finally unmount()
  }

  test("recognized library members, implied members and unknown classes are told apart") {
    val program = ProgrammingStateJavaStructured.fromRaw("class Main { static void main(String[] a) { System.out.println(1); System.out2.println(2); Helper.run(4); } }")
    val analysis = it.evadid.vm.analysis.ProgramAnalysis.of(program)
    val diagram = diagramOf(program).including(JavaLibraryClasses(KnownDependencies.providedIn(program.availableDependencies, ProgrammingEnvironment.all), analysis.unknownDependency))
    val selection = Var(Option.empty[UmlEntityKey])
    val unmount = mount(UmlStructureSelector(Val(diagram), selection.signal, selection.writer.contramap(Some(_)), labels = labels).getDomElement())
    try {
      def box(name: String) = dom.document.querySelector(s".uml-class[data-uml-class='$name']")
      def implied(name: String) = (0 until box(name).querySelectorAll(".uml-entry--implied").length)
        .map(box(name).querySelectorAll(".uml-entry--implied")(_).textContent)
      assert(box("System").classList.contains("uml-class--library"))
      assertEquals(implied("System"), Seq("+out2: SystemOut2"))
      assertEquals(box("System").querySelector(".uml-entry--implied").getAttribute("title"), "implied")
      assert(box("System").textContent.contains("+out: PrintStream"))
      assert(box("Helper").classList.contains("uml-class--unknown"))
      assertEquals(box("Helper").querySelector(".uml-class__stereotype").textContent, "«unknown»")
      assertEquals(implied("Helper"), Seq("+run(arg0)"))
    } finally unmount()
  }

  test("clicking names, attributes and functions selects them; the selection follows source edits") {
    val source = Var(state)
    val selection = Var(Option.empty[UmlEntityKey])
    val selector = UmlStructureSelector(source.signal.map(diagramOf), selection.signal, selection.writer.contramap(Some(_)), labels = labels)
    val owner = ManualOwner()
    val selected = selector.selectedEntitySignal.observe(using owner)
    val unmount = mount(selector.getDomElement())
    try {
      def entries = (0 until dom.document.querySelectorAll(".uml-entry").length)
        .map(index => dom.document.querySelectorAll(".uml-entry")(index).asInstanceOf[dom.HTMLButtonElement])
      def click(label: String): Unit = entries.find(_.textContent == label).getOrElse(fail(s"No entry '$label'")).click()
      def pressed = entries.filter(_.getAttribute("aria-pressed") == "true").map(_.textContent)

      // The program box, which shows the module code as `main`, then the classes.
      assertEquals(dom.document.querySelectorAll(".uml-class").length, 3)
      assertEquals(selected.now(), None)
      click("Coach")
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Class, "Coach", "")))
      click("+experience: int")
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Attribute, "experience", "")))
      assertEquals(pressed, Seq("+experience: int"))
      click("+train()")
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Function, "train", "")))

      source.set(ProgrammingStateJavaStructured.fromRaw(coach + "\n\n" + player.replace("public void train() { }", "public void train() { practice(2); }")))
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Function, "train", "")))
      assertEquals(pressed, Seq("+train()"))

      source.set(ProgrammingStateJavaStructured.fromRaw(coach))
      assertEquals(selected.now(), None)
      assertEquals(dom.document.querySelectorAll(".uml-class").length, 2)
    } finally {
      unmount()
      owner.killSubscriptions()
    }
  }

  test("class collapse is independent of selection and survives updates to the same class") {
    val source = Var(state)
    val selection = Var(Option.empty[UmlEntityKey])
    val selector = UmlStructureSelector(source.signal.map(diagramOf), selection.signal,
      selection.writer.contramap(Some(_)), labels = labels)
    val unmount = mount(selector.getDomElement())
    try {
      def box(name: String) = dom.document.querySelector(s".uml-class[data-uml-class='$name']")
      def toggle = box("Coach").querySelector(".uml-class__toggle").asInstanceOf[dom.HTMLButtonElement]
      assertEquals(toggle.getAttribute("aria-expanded"), "true")
      toggle.click()
      assert(box("Coach").classList.contains("uml-class--collapsed"))
      assert(!box("Player").classList.contains("uml-class--collapsed"))
      assertEquals(toggle.getAttribute("aria-expanded"), "false")
      assertEquals(selection.now(), None)
      source.set(ProgrammingStateJavaStructured.fromRaw(coach.replace("experience = 3", "experience = 4") + "\n" + player))
      assert(box("Coach").classList.contains("uml-class--collapsed"))
      toggle.click()
      assert(!box("Coach").classList.contains("uml-class--collapsed"))
      assertEquals(toggle.getAttribute("aria-expanded"), "true")
      assertEquals(box("Coach").querySelectorAll(".uml-class__attributes li").length, 3)
      assertEquals(selection.now(), None)
    } finally unmount()
  }
}
