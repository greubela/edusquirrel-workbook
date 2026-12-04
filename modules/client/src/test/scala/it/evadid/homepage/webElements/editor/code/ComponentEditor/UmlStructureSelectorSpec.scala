package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.datastructures.uml.*
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import it.evadid.vm.conversion.layer.StructurePath
import org.scalajs.dom

class UmlStructureSelectorSpec extends EditorDomSuite {
  private val labels = UmlStructureSelector.OriginLabels(id => Val(Map("classdiagram-libraryclass" -> "library", "classdiagram-libraryclasshint" -> "view only",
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
      |    public Player(final String position, int jerseyNumber) { this.position = position; }
      |    @Override public String toString() { return position; }
      |    public void train(java.util.Map<String, Integer> plan) { }
      |    public void train() { }
      |    static { count = 0; }
      |}""".stripMargin
  private val state = ProgrammingStateInternalRepresentation.fromRaw("import java.util.*;\n\n" + coach + "\n\n" + player, Java)

  test("an interface box shows its stereotype") {
    val diagram = ProgrammingStateConverter.umlDiagram(ProgrammingStateInternalRepresentation.fromRaw("interface Named { String name(); }", Java))
    val selection = Var(Option.empty[UmlEntityKey])
    val unmount = mount(UmlStructureSelector(Val(diagram), selection.signal, selection.writer.contramap(Some(_)), labels = labels).getDomElement())
    try assertEquals(dom.document.querySelector(".uml-class__stereotype").textContent, "«interface»")
    finally unmount()
  }

  test("relationship routes meet the boxes and do not draw self or overlapping arrows") {
    import UmlRelationLayout.*
    val relation = UmlRelation("Child", "Parent", UmlRelation.Kind.Inheritance)
    val upper = Box(0, 0, 100, 50)
    val lower = Box(150, 100, 100, 50)
    assertEquals(route(relation, lower, upper).map(_.path), Some("M 200 100 V 75 H 50 V 50"))
    assertEquals(route(relation, upper, Box(150, 0, 100, 50)).map(_.path), Some("M 100 25 H 125 V 25 H 150"))
    assertEquals(route(relation.copy(to = "Child"), lower, upper), None)
    assertEquals(route(relation, upper, upper), None)
  }

  test("the generated Turtle library is a read-only box; an edited copy is clickable") {
    // As in a downloaded project, which adds the library's class after the program.
    val source = ProgrammingState.fromRaw("forward(10)", it.evadid.core.datastructures.language.AppLanguage.Python).toJavaCode + "\n\n" +
      it.evadid.vm.conversion.dependencies.KnownDependencies.turtle.definition(it.evadid.core.datastructures.language.AppLanguage.Java).get
    assert(source.contains("class Turtle {"), source)
    val program = Var(ProgrammingStateInternalRepresentation.fromRaw(source, Java))
    val selection = Var(Option.empty[UmlEntityKey])
    // As the structure editor composes it: the program's classes, then its dependencies' read-only boxes.
    val diagram = program.signal.map(state => ProgrammingStateConverter.umlDiagram(state)
      .including(ProgrammingStateConverter.libraryUmlDiagram(AppLanguage.Java, state.availableDependencies)))
    val selector = UmlStructureSelector(diagram, selection.signal, selection.writer.contramap(Some(_)),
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

      program.set(ProgrammingStateInternalRepresentation.fromRaw(source.replace("move(distance);", "move(2 * distance);"), Java))
      assertEquals(boxes.size, 2, "the edited copy replaces the library's box")
      assert(!turtle.classList.contains("uml-class--library"))
      assert(turtle.querySelectorAll("button").length > 1)
      assertEquals(dom.document.querySelectorAll(".spec-footer").length, 2)
    } finally unmount()
  }

  test("library boxes and the analysis's unknown boxes are told apart; the unknown ones fade while pending") {
    val program = ProgrammingStateInternalRepresentation.fromRaw("class Main { static void main(String[] a) { System.out.println(1); System.out2.println(2); Helper.run(4); } }",
      Java, Set(KnownDependencies.system))
    val analysis = it.evadid.vm.analysis.ProgramAnalysis.of(program)
    val diagram = ProgrammingStateConverter.umlDiagram(program).including(ProgrammingStateConverter.libraryUmlDiagram(AppLanguage.Java, program.availableDependencies))
    val unknown = Var(UmlStructureSelector.Unknown(ProgrammingStateConverter.unknownUmlDiagram(analysis.unknownDependency.get), pending = false))
    val selection = Var(Option.empty[UmlEntityKey])
    val unmount = mount(UmlStructureSelector(Val(diagram), selection.signal, selection.writer.contramap(Some(_)), labels = labels,
      unknown = unknown.signal).getDomElement())
    try {
      def library(name: String) = dom.document.querySelector(s".uml-class--library[data-uml-class='$name']")
      def unknownBox(name: String) = dom.document.querySelector(s".uml-unknown-classes > .uml-class--unknown[data-uml-class='$name']")
      def implied(box: dom.Element) = (0 until box.querySelectorAll(".uml-entry--implied").length).map(box.querySelectorAll(".uml-entry--implied")(_).textContent)
      assert(library("System").textContent.contains("+out: PrintStream"))
      assertEquals(implied(library("System")), Seq.empty[String])
      // The program's `out2` is implied by its use but defined nowhere: an unknown `System` box next to the library's.
      assertEquals(implied(unknownBox("System")), Seq("+out2: SystemOut2"))
      assertEquals(unknownBox("System").querySelector(".uml-entry--implied").getAttribute("title"), "implied")
      assertEquals(unknownBox("Helper").querySelector(".uml-class__stereotype").textContent, "«unknown»")
      assertEquals(implied(unknownBox("Helper")), Seq("+run(arg0)"))
      val group = dom.document.querySelector(".uml-unknown-classes")
      assert(!group.classList.contains("uml-unknown-classes--pending"))
      unknown.update(_.copy(pending = true))
      assert(group.classList.contains("uml-unknown-classes--pending"), "the last analysis's boxes stay, marked pending")
      assertEquals(group.getAttribute("aria-busy"), "true")
      assertEquals(unknownBox("Helper").getAttribute("data-uml-class"), "Helper")
      unknown.set(UmlStructureSelector.Unknown.none)
      assertEquals(dom.document.querySelectorAll(".uml-class--unknown").length, 0)
    } finally unmount()
  }

  test("clicking names, attributes and functions selects them; the selection follows source edits") {
    val source = Var(state)
    val selection = Var(Option.empty[UmlEntityKey])
    val selector = UmlStructureSelector(source.signal.map(ProgrammingStateConverter.umlDiagram(_)), selection.signal, selection.writer.contramap(Some(_)), labels = labels)
    val owner = ManualOwner()
    val selected = source.signal.combineWith(selection.signal)
      .map((program, key) => key.flatMap(ProgrammingStateConverter.umlDiagram(program).entity)).observe(using owner)
    val unmount = mount(selector.getDomElement())
    try {
      def entries = (0 until dom.document.querySelectorAll(".uml-entry").length)
        .map(index => dom.document.querySelectorAll(".uml-entry")(index).asInstanceOf[dom.HTMLButtonElement])
      def click(label: String): Unit = entries.find(_.textContent == label).getOrElse(fail(s"No entry '$label'")).click()
      def pressed = entries.filter(_.getAttribute("aria-pressed") == "true").map(_.textContent)

      assertEquals(dom.document.querySelectorAll(".uml-class").length, 2)
      assertEquals(selected.now(), None)
      click("Coach")
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Class, "Coach", coach)))
      click("+experience: int")
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Attribute, "experience", "public int experience = 3;")))
      assertEquals(pressed, Seq("+experience: int"))
      click("+train()")
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Function, "train", "public void train() { }")))

      source.set(ProgrammingStateInternalRepresentation.fromRaw(coach + "\n\n" + player.replace("public void train() { }", "public void train() { run(); }"), Java))
      assertEquals(selected.now(), Some(UmlSelectedEntity(UmlEntityKind.Function, "train", "public void train() { run(); }")))
      assertEquals(pressed, Seq("+train()"))

      source.set(ProgrammingStateInternalRepresentation.fromRaw(coach, Java))
      assertEquals(selected.now(), None)
      assertEquals(dom.document.querySelectorAll(".uml-class").length, 1)
    } finally {
      unmount()
      owner.killSubscriptions()
    }
  }

  test("each main method's row ends in a green flag running it, without choosing the row") {
    val program = ProgrammingStateInternalRepresentation.fromRaw("class First {\n  public static void main(String[] args) {}\n\n  static void helper() {}\n}\n\n" +
      "class Second {\n  public static void main(String[] args) {}\n}\n\nclass Third {\n  void main() {}\n}", Java)
    val mains = Var(ProgrammingStateConverter.mainEntries(program.raw).orThrow.map(_.path).toSet)
    val runs = Var(Vector.empty[StructurePath])
    val selection = Var(Option.empty[UmlEntityKey])
    val unmount = mount(UmlStructureSelector(Val(ProgrammingStateConverter.umlDiagram(program)), selection.signal, selection.writer.contramap(Some(_)),
      labels = labels, mainFlags = Some(UmlStructureSelector.MainFlags(mains.signal, Observer(path => runs.update(_ :+ path))))).getDomElement())
    try {
      def rows = (0 until dom.document.querySelectorAll(".uml-class__member--main").length).map(dom.document.querySelectorAll(".uml-class__member--main")(_))
      def flag(owner: String) = dom.document.querySelector(s".uml-class[data-uml-class='$owner'] .uml-entry__run").asInstanceOf[dom.HTMLButtonElement]
      // The static main(String[]) of each class; an instance main is none.
      assertEquals(rows.map(row => row.closest(".uml-class").getAttribute("data-uml-class") -> row.firstElementChild.textContent),
        Seq("First" -> "+main(args: String[])", "Second" -> "+main(args: String[])"))
      assert(rows.forall(_.lastElementChild.classList.contains("uml-entry__run")), "the flag follows the method's return type")
      assertEquals(dom.document.querySelectorAll(".uml-entry__run .ui-icon").length, 2)
      assertEquals(flag("Second").getAttribute("title"), "classdiagram-runmain")
      assertEquals(flag("Second").getAttribute("aria-label"), "classdiagram-runmain: Second.main(String[])")
      flag("Second").click()
      assertEquals(runs.now().map(_.label), Vector("Second.main(String[])"))
      assertEquals(runs.now(), Vector(ProgrammingStateConverter.mainEntries(program.raw).orThrow(1).path))
      assertEquals(selection.now(), None, "running a main does not choose its row")
      mains.set(Set.empty)
      assertEquals(rows.size, 0)
      assertEquals(dom.document.querySelectorAll(".uml-entry__run").length, 0)
    } finally unmount()
  }

  test("without a way to run, no row has a flag") {
    val program = ProgrammingStateInternalRepresentation.fromRaw("class Main {\n  public static void main(String[] args) {}\n}", Java)
    val selection = Var(Option.empty[UmlEntityKey])
    val unmount = mount(UmlStructureSelector(Val(ProgrammingStateConverter.umlDiagram(program)), selection.signal, selection.writer.contramap(Some(_)),
      labels = labels).getDomElement())
    try assertEquals(dom.document.querySelectorAll(".uml-entry__run").length, 0)
    finally unmount()
  }

  test("class collapse is independent of selection and survives updates to the same class") {
    val source = Var(state)
    val selection = Var(Option.empty[UmlEntityKey])
    val selector = UmlStructureSelector(source.signal.map(ProgrammingStateConverter.umlDiagram(_)), selection.signal,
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
      source.set(ProgrammingStateInternalRepresentation.fromRaw(coach.replace("experience = 3", "experience = 4") + "\n" + player, Java))
      assert(box("Coach").classList.contains("uml-class--collapsed"))
      toggle.click()
      assert(!box("Coach").classList.contains("uml-class--collapsed"))
      assertEquals(toggle.getAttribute("aria-expanded"), "true")
      assertEquals(box("Coach").querySelectorAll(".uml-class__attributes li").length, 3)
      assertEquals(selection.now(), None)
    } finally unmount()
  }
}
