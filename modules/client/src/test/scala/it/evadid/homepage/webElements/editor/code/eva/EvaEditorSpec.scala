package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.*
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.homepage.control.analysis.LocalWorker
import it.evadid.vm.state.*
import org.scalajs.dom
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import java.time.Instant
import it.evadid.vm.state.snap.SnapScalaModel
import it.evadid.homepage.webElements.InteractionEditorTexts
import it.evadid.homepage.webElements.editor.AnswerHistory

class EvaEditorSpec extends EditorDomSuite {
  private val specLabels = EvaEditorLabels.fromContent(_ => Val("_"), InteractionEditorTexts.messages)

  test("the history buttons reset to the default and step back and forward through the written answers") {
    import it.evadid.homepage.webElements.editor.abstractions.Editor
    import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{TaskEditorShell, WorkbookEvaEditor}
    import it.evadid.workbook.control.InteractionSignals.*
    import it.evadid.workbook.history.events.AnswerRestoredEvent
    import it.evadid.workbook.interactions.programming.ProgrammingExercise
    import it.evadid.workbook.sync.UpdateImportance

    val exercise = ProgrammingExercise.free(ElementId("reset-program"))
    inOpenWorkbook(exercise) {
      val start = Instant.now().minusSeconds(60)
      val written = Seq("print(1)", "print(2)").map(ProgrammingStateTextBased.fromRaw(_, Python))
      written.zipWithIndex.foreach((answer, second) =>
        pageInfo.interactions.setStateFromUserInteraction(exercise, answer, UpdateImportance.MINOR, start.plusSeconds(second)))
      val labels = specLabels.copy(history = AnswerHistory.Labels(Val("history"), Val("reset"), Val("back"), Val("forward"),
        Val("latest")))
      val environment = WorkbookEvaEditor.environment(pageInfo, exercise).copy(labels = labels)
      val editor = EvaEditor(pageInfo.interactions.boundVar(exercise, UpdateImportance.TEMPORARY),
        Var(EvaEditorConfig()), environment)
      // The history sits in Eva's toolbar.
      val side = editor.getDomElement()
      val close = mount(side)

      def history(name: String) = side.ref.querySelector(s".answer-history button[aria-label='$name']").asInstanceOf[dom.HTMLButtonElement]

      def enabled = Seq("reset", "back", "forward", "latest").filterNot(history(_).disabled)

      try {
        assertEquals(enabled, Seq("reset", "back"))
        history("back").click()
        assertEquals(pageInfo.interactions.currentValue(exercise), written.head)
        assertEquals(enabled, Seq("reset", "back", "forward", "latest"))
        history("reset").click()
        assertEquals(pageInfo.interactions.currentValue(exercise), exercise.defaultValue)
        assert(pageInfo.interactions.currentHistory(exercise).answerEvents.exists {
          case event: AnswerRestoredEvent[?] => event.restoredFrom.isEmpty && event.updateImportance == UpdateImportance.MINOR
          case _ => false
        }, "a reset restores the default")
        assertEquals(editor.answer.now(), exercise.defaultValue)
        assertEquals(enabled, Seq("forward", "latest"))
        history("latest").click()
        assertEquals(pageInfo.interactions.currentValue(exercise), written.last)

        // In a task's shell every other editor gets the same buttons from the shell; Eva keeps only its own.
        def historyGroups(opened: Editor[ProgrammingState]): Int = {
          val shell = TaskEditorShell.of(pageInfo, exercise, opened).getDomElement()
          val closeShell = mount(shell)
          try shell.ref.querySelectorAll(".answer-history").length finally closeShell()
        }

        val plain = new Editor[ProgrammingState] {
          override val answer: Var[ProgrammingState] = pageInfo.interactions.boundVar(exercise, UpdateImportance.MINOR)

          override def getDomElement(): Element = div()
        }
        assertEquals(historyGroups(plain), 1)
        assertEquals(historyGroups(EvaEditor(pageInfo.interactions.boundVar(exercise, UpdateImportance.TEMPORARY),
          Var(EvaEditorConfig()), environment)), 1)
      } finally close()
    }
  }

  private class Fixture(source: ProgrammingState, languages: List[ProgrammingLanguage] = List(SnapLanguage, Python, Java),
      forms: ProgramForms = PageWorkers.programForms, human: Signal[HumanLanguage] = Val(English),
      workbookLanguage: Option[Var[ProgrammingLanguage]] = None,
      tabContent: EvaEditorTab.Binding => Modifier[HtmlElement] = _ => emptyMod) {
    val state = Var(source)
    val created = Var(Vector.empty[ProgrammingLanguage])
    val mounted = Var(Set.empty[ProgrammingLanguage])
    val observed = Var(Vector.empty[(ProgrammingLanguage, ProgrammingState)])
    val maximum = Var(0)
    val choices = languages.distinct.map { lang =>
      new EvaEditorTab {
        override val language = lang

        override def icon: UiIcon = UiIcon.Source

        override def content(binding: EvaEditorTab.Binding): HtmlAppElement = {
          created.update(_ :+ lang)
          HtmlAppElement(div(
            dataAttr("spec-editor") := lang.name,
            // Var updates inside the replacing transaction are deferred; the document shows what is mounted.
            onMountCallback { _ =>
              mounted.update(_ + lang)
              maximum.update(_ max dom.document.querySelectorAll("[data-spec-editor]").length)
            },
            onUnmountCallback(_ => mounted.update(_ - lang)),
            binding.answer.signal --> (value => observed.update(_ :+ (lang -> value))),
            tabContent(binding)
          ))
        }
      }
    }
    val editor = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = languages)), EvaTestContext.environment(
      EvaEditorLabels.fromContent(_ => Val("_"), human.map(language => InteractionEditorTexts.messagesIn(language))), human), Some(choices),
      language = workbookLanguage.map(WorkbookLanguage(_, Val(languages))), forms = forms)
    val close = mount(editor.getDomElement())
  }

  test("startup creates only the matching editor; changes update it without creating another") {
    val source = ProgrammingState.fromRaw("class Unfinished {", Java)
    val f = new Fixture(source)
    try {
      assertEquals(f.created.now(), Vector(Java))
      assertEquals(f.mounted.now(), Set[ProgrammingLanguage](Java))
      val restored = ProgrammingState.fromRaw("class Restored {\n", Java)
      f.state.set(restored)
      assertEquals(f.created.now(), Vector(Java))
      assertEquals(f.observed.now().last, Java -> restored)
    } finally f.close()
    assertEquals(f.mounted.now(), Set.empty)
  }
  test("startup follows each state representation independently of tab order") {
    val sources = Seq[ProgrammingState](
      ProgrammingState.fromRaw("unfinished(", Python),
      ProgrammingStateTextBased.fromRaw("from turtle import *\n\nforward(1)", Python),
      ProgrammingState.fromRaw("class Unfinished {", Java),
      ProgrammingStateTextBased.fromRaw("class Drawing {}", Java),
      ProgrammingStateSnapStructured.mini,
      ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python).toBeExpression)
    sources.foreach { source =>
      val f = new Fixture(source, List(Java, EvaLanguage, Python, SnapLanguage))
      try {
        assertEquals(f.editor.selectedLanguage, Some(source.associatedLanguage))
        assertEquals(f.created.now(), Vector(source.associatedLanguage))
        assertEquals(f.state.now(), source)
      } finally f.close()
    }
  }

  test("the toolbar holds only the selected editor's controls; Snap adds none") {
    def tab(lang: ProgrammingLanguage, controls: Boolean): EvaEditorTab = new EvaEditorTab {
      override val language = lang

      override def icon: UiIcon = UiIcon.Source

      override def content(binding: EvaEditorTab.Binding): HtmlAppElement =
        if controls then new HtmlAppElement with EvaToolbarControls {
          override def getDomElement(): Element = div("editor")

          override lazy val toolbarControls: Element = div(dataAttr("spec-controls") := lang.name)
        } else HtmlAppElement(div("plain"))
    }

    val state = Var[ProgrammingState](ProgrammingStateTextBased.fromRaw("class Drawing {}", Java))
    val editor = EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(SnapLanguage, Java))), EvaTestContext.environment(specLabels),
      Some(List(tab(SnapLanguage, controls = false), tab(Java, controls = true))))
    val close = mount(editor.getDomElement())

    def toolbar = dom.document.querySelector(".eva-editor__toolbar")

    def controls = toolbar.querySelectorAll("[data-spec-controls]").toList.map(_.getAttribute("data-spec-controls"))

    assertEquals(controls, List("Java"))
    state.set(ProgrammingStateSnapStructured.mini)
    try assertEquals(controls, Nil) finally close()
  }

  test("a missing native tab leaves the answer intact until an external entity selects one") {
    val source = ProgrammingStateTextBased.fromRaw("from turtle import *\n\nforward(1)", Python)
    val f = new Fixture(source, List(Java))
    assertEquals(f.state.now(), source)
    assertEquals(f.created.now(), Vector.empty)
    assertEquals(f.editor.selectedLanguage, None)
    f.editor.setActiveTab(Java).map { _ =>
      assertEquals(f.editor.selectedLanguage, Some(Java))
      assertEquals(f.state.now(), source.toJavaState)
      assertEquals(f.created.now(), Vector(Java))
    }.andThen { case _ => f.close() }
  }

  test("switching converts the central answer and replaces the editor; returning creates a fresh one") {
    val source = ProgrammingState.fromRaw("from turtle import *\n\nforward(12)", Python)
    val f = new Fixture(source)
    f.editor.setActiveTab(Java).flatMap { _ =>
      assertEquals(f.state.now(), source.toJavaState)
      assertEquals(f.created.now(), Vector(Python, Java))
      assertEquals(f.mounted.now(), Set[ProgrammingLanguage](Java))
      f.editor.setActiveTab(Python)
    }.map { _ =>
      assertEquals(f.created.now(), Vector(Python, Java, Python))
      assertEquals(f.mounted.now(), Set[ProgrammingLanguage](Python))
      assert(f.maximum.now() <= 1)
    }.andThen { case _ => f.close() }
  }
  test("switching tabs keeps a program built from reporters: Snap blocks, Java methods and back to Python") {
    val source = ProgrammingState.fromRaw("from turtle import *\n\ndef double(x: float) -> float:\n    return x * 2\n\ndef big(n: float) -> bool:\n    return n > 5\n\nif big(double(3)):\n    forward(double(5))\n", Python,
      KnownDependencies.libraries)

    val expected = drawing(source)
    assertEquals(expected.flatMap(_.args), List(10.0))
    val f = new Fixture(source)
    f.editor.setActiveTab(SnapLanguage).flatMap { _ =>
      assertEquals(f.state.now().associatedLanguage, SnapLanguage)
      assertEquals(drawing(f.state.now()), expected)
      val types = f.state.now().toSnapStructured.toSnapStructured.model.root.descendants.collect {
        case definition: SnapScalaModel.BlockDefinition => definition.blockType.map(_.xml)
      }
      assertEquals(types.toSet, Set[Option[String]](Some("reporter"), Some("predicate")))
      f.editor.setActiveTab(Java)
    }.flatMap { _ =>
      assert(f.state.now().toString.contains("static double double_(double x)"), f.state.now().toString)
      assert(f.state.now().toString.contains("static boolean big(double n)"), f.state.now().toString)
      assertEquals(drawing(f.state.now()), expected)
      f.editor.setActiveTab(Python)
    }.map { _ =>
      assert(f.state.now().toString.contains("def double(x: float) -> float:"), f.state.now().toString)
      assertEquals(drawing(f.state.now()), expected)
      assertEquals(f.editor.error, None)
    }.andThen { case _ => f.close() }
  }

  test("a Java answer edited to public class Main keeps it through Python and back") {
    def main(modifier: String) = ProgrammingState.fromRaw(
      s"${modifier}class Main {\n  public static void main(String[] args) {\n    Turtle.forward(1);\n  }\n}", Java,
      KnownDependencies.libraries)

    val f = new Fixture(main(""), List(Java, Python))
    f.state.set(main("public "))
    f.editor.setActiveTab(Python).flatMap { _ =>
      assertEquals(f.state.now().associatedLanguage, Python)
      f.editor.setActiveTab(Java)
    }.map { _ =>
      assert(f.state.now().toString.startsWith("public class Main {"), f.state.now().toString)
      assertEquals(f.editor.error, None)
    }.andThen { case _ => f.close() }
  }

  test("all central changes are observed without an editor-specific edit channel") {
    val f = new Fixture(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python))
    try {
      f.state.set(ProgrammingState.fromRaw("from turtle import *\n\nforward(2)", Python))
      f.state.set(ProgrammingState.fromRaw("from turtle import *\n\nforward(3)", Python))
      assertEquals(f.observed.now().map(_._2), Vector(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python),
        ProgrammingState.fromRaw("from turtle import *\n\nforward(2)", Python), ProgrammingState.fromRaw("from turtle import *\n\nforward(3)", Python)))
    } finally f.close()
  }
  test("failed conversion retains the draft and mounted editor") {
    val source = ProgrammingState.fromRaw("class Unfinished {", Java)
    val f = new Fixture(source)
    f.editor.setActiveTab(Python).map { _ =>
      assertEquals(f.state.now(), source)
      assertEquals(f.created.now(), Vector(Java))
      assertEquals(f.mounted.now(), Set[ProgrammingLanguage](Java))
      assert(f.editor.error.nonEmpty)
    }.andThen { case _ => f.close() }
  }
  test("external language restores replace the active editor and release its subscription") {
    val f = new Fixture(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python))
    try {
      f.state.set(ProgrammingState.fromRaw("unfinished class", Java))
      val count = f.observed.now().count(_._1 == Python)
      f.state.set(ProgrammingState.fromRaw("restored class", Java))
      assertEquals(f.created.now(), Vector(Python, Java))
      assertEquals(f.observed.now().count(_._1 == Python), count)
      assertEquals(f.mounted.now(), Set[ProgrammingLanguage](Java))
    } finally f.close()
  }
  test("the latest requested conversion wins") {
    val f = new Fixture(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python))
    val first = f.editor.setActiveTab(Java)
    val last = f.editor.setActiveTab(SnapLanguage)
    Future.sequence(List(first, last)).map { _ =>
      assertEquals(f.editor.selectedLanguage, Some(SnapLanguage))
      assertEquals(f.created.now(), Vector(Python, SnapLanguage))
    }.andThen { case _ => f.close() }
  }
  test("state changes and unmount cancel pending conversions, including A-to-B-to-A") {
    val original = ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python)
    val f = new Fixture(original)
    val pending = f.editor.setActiveTab(Java)
    f.state.set(ProgrammingState.fromRaw("from turtle import *\n\nforward(2)", Python))
    f.state.set(original)
    pending.flatMap { _ =>
      assertEquals(f.created.now(), Vector(Python))
      val closed = f.editor.setActiveTab(Java)
      f.close()
      closed
    }.map(_ => assertEquals(f.state.now(), original))
  }
  test("empty configurations do not create any editor") {
    val f = new Fixture(ProgrammingState.fromRaw("unfinished(", Python), Nil)
    try assertEquals(f.created.now(), Vector.empty) finally f.close()
  }

  private def tabsInDom: Seq[dom.Element] = {
    val nodes = dom.document.querySelectorAll(".eva-editor .html-tabs__list button")
    (0 until nodes.length).map(index => nodes.item(index).asInstanceOf[dom.Element])
  }

  private def tab(label: String): dom.Element =
    tabsInDom.find(_.getAttribute("aria-label") == label).getOrElse(throw new AssertionError(s"Missing tab $label"))

  private def click(element: dom.Element): Unit = element.asInstanceOf[js.Dynamic].click()

  /** What a tab's explanation box says (empty without one). */
  private def explanation(tab: dom.Element): String =
    Option(tab.querySelector(".availability-explanation")).fold("")(_.textContent)

  test("other tabs stay disabled until the analysis arrives; a blocked tab then names its reason and cannot be chosen") {
    val source = ProgrammingState.fromRaw("class Unfinished {", Java)
    val f = new Fixture(source, forms = LocalWorker.programForms())
    val others = tabsInDom.filterNot(_.getAttribute("aria-selected") == "true")
    assertEquals(others.map(_.getAttribute("aria-disabled")), Seq("true", "true"), "pending")
    assertEquals(tab("Java").getAttribute("aria-disabled"), "false", "the answer's own language")
    pollUntil(others.forall(explanation(_).contains(":")), "the analysis blocks the other tabs", attempts = 1000).flatMap { _ =>
      assert(others.forall(_.getAttribute("aria-disabled") == "true"), "unreadable code converts to no other language")
      click(others.head)
      laterOnPage(50)
    }.map { _ =>
      assertEquals(f.state.now(), source)
      assertEquals(f.editor.error, None, "a disabled tab starts no switch")
      assertEquals(f.created.now(), Vector(Java))
    }.andThen { case _ => f.close() }
  }

  test("a tab converting with changes is marked with a warning listing them by definition, and switches") {
    val source = ProgrammingState.fromRaw(
      """class Main {
        |  static void draw(int size) {
        |    size += 2;
        |    Turtle.forward(size);
        |  }
        |}""".stripMargin, Java)
    val f = new Fixture(source, List(Java, Python), forms = LocalWorker.programForms())
    pollUntil(tab("Python").getAttribute("aria-disabled") == "false", "the analysis enables Python", attempts = 1000).flatMap { _ =>
      val python = tab("Python")
      assert(python.querySelector(".availability-sign--warning") != null, "a warning icon beside the language icon")
      val description = python.querySelector(".availability-explanation").textContent
      assert(description.contains("Main.draw(int), ") && description.contains("size += 2; – "), description)
      assertEquals(tab("Java").querySelector(".availability-sign--warning"), null)
      click(python)
      pollUntil(f.state.now().associatedLanguage == Python, "the switch converts", attempts = 1000)
    }.andThen { case _ => f.close() }
  }

  test("an answer in another language than the workbook's converts at once when nothing changes; otherwise Eva asks to convert it, listing the changes, or to choose its language") {
    val changing = ProgrammingState.fromRaw(
      """class Main {
        |  static void draw(int size) {
        |    size += 2;
        |    Turtle.forward(size);
        |  }
        |}""".stripMargin, Java)
    val workbook = Var[ProgrammingLanguage](Python)
    val f = new Fixture(changing, List(Java, Python), forms = LocalWorker.programForms(), workbookLanguage = Some(workbook))

    def dialog = Option(dom.document.querySelector(".eva-editor [role=alertdialog]"))

    def button(css: String) = dialog.get.querySelector(css).asInstanceOf[dom.HTMLButtonElement]

    pollUntil(dialog.exists(_.querySelector("li") != null), "Eva lists what converting changes", attempts = 1000).flatMap { _ =>
      assertEquals(f.state.now().associatedLanguage, Java, "nothing converts before the student chooses")
      click(button(".eva-state-dialog__original"))
      assertEquals(workbook.now(), Java, "the answer's language becomes the workbook's")
      assertEquals(dialog, None)
      workbook.set(Python)
      pollUntil(dialog.exists(_ => !button(".eva-state-dialog__convert").disabled), "Eva asks again", attempts = 1000)
    }.flatMap { _ =>
      click(button(".eva-state-dialog__convert"))
      pollUntil(f.state.now().associatedLanguage == Python && dialog.isEmpty, "converting answers the question", attempts = 1000)
    }.flatMap { _ =>
      f.state.set(ProgrammingState.fromRaw("import turtle\n\nturtle.forward(12)", Python, KnownDependencies.libraries))
      workbook.set(Java)
      pollUntil(f.state.now().associatedLanguage == Java, "a conversion without changes needs no question", attempts = 1000)
    }.andThen { case _ => f.close() }
  }

  test("a starting program follows the workbook's language, each time, without becoming an answer of the student's") {
    import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.WorkbookEvaEditor
    import it.evadid.workbook.control.InteractionSignals.*
    import it.evadid.workbook.interactions.programming.ProgrammingExercise
    import it.evadid.workbook.reports.InteractionReport
    import it.evadid.workbook.sync.UpdateImportance

    val exercise = ProgrammingExercise.free(ElementId("unanswered-start")).copy(initProgram = ProgrammingState.fromRaw("import turtle\n\nturtle.forward(12)", Python))
    val workbook = Var[ProgrammingLanguage](Java)
    val languages = List(Java, Python)
    inOpenWorkbookAsync(exercise) {
      val editor = EvaEditor(pageInfo.interactions.boundVar(exercise, UpdateImportance.MAJOR), Var(EvaEditorConfig(enabledLanguages = languages)),
        WorkbookEvaEditor.environment(pageInfo, exercise).copy(labels = specLabels),
        language = Some(WorkbookLanguage(workbook, Val(languages))), forms = LocalWorker.programForms())
      val close = mount(editor.getDomElement())

      def shown = pageInfo.interactions.currentValue(exercise).associatedLanguage
      def report = InteractionReport.of(exercise, pageInfo.interactions.currentHistory(exercise))

      pollUntil(shown == Java, "the starting program is converted", attempts = 1000).flatMap { _ =>
        assert(!report.interacted, "opening answers nothing")
        workbook.set(Python)
        pollUntil(shown == Python, "it follows again", attempts = 1000)
      }.map { _ =>
        assert(!report.interacted && pageInfo.interactions.currentHistory(exercise).latestGiven.isEmpty, "following again answers nothing")
      }.andThen(_ => close())
    }
  }

  test("a switch's changes are one expandable line that can be closed") {
    // Python defines one function per name, so the switch reports the overload it renames.
    val source = ProgrammingState.fromRaw(
      """class Main {
        |  static void draw(double size) { Turtle.forward(size); }
        |  static void draw(double size, double angle) { Turtle.turnRight(angle); Turtle.forward(size); }
        |}""".stripMargin, Java)
    val f = new Fixture(source, List(Java, Python), forms = LocalWorker.programForms())

    def notice = Option(dom.document.querySelector(".eva-editor__error--warning"))

    pollUntil(tab("Python").getAttribute("aria-disabled") == "false", "the analysis enables Python", attempts = 1000).flatMap { _ =>
      click(tab("Python"))
      pollUntil(notice.nonEmpty, "the switch reports what it changes", attempts = 1000)
    }.map { _ =>
      assert(notice.get.textContent.contains("Python defines one function per name"), notice.get.textContent)
      // One closed line naming the switch and its changes, expanding to them as the tab listed them (D4).
      val line = notice.get.querySelector("details.eva-editor__notice")
      assert(line != null && !line.hasAttribute("open"), notice.get.outerHTML)
      val items = notice.get.querySelectorAll("li")
      assert(line.querySelector("summary").textContent.contains("Python"), line.querySelector("summary").textContent)
      assert(items.length > 0 && items(0).textContent.contains("draw_2"), items(0).textContent)
      click(notice.get.querySelector(".eva-editor__dismiss"))
      assertEquals(notice, None)
      assertEquals(f.state.now().associatedLanguage, Python, "closing keeps the converted answer")
    }.andThen { case _ => f.close() }
  }

  test("normalizing gets the same notice line as a switch: its changes, expandable, until closed (D4)") {
    val source = ProgrammingStateTextBased.fromRaw("class math:\n\n    def gotcha():\n        print(\"ha, gotcha\")\n\n\nmath.gotcha()\n", Python)
    val done = ProgrammingStateConverter.normalization(source).get
    // As the commit button normalizes: the answer is written, then Eva is told.
    val f = new Fixture(source, List(Python), tabContent = binding => button(cls := "spec-normalize", onClick --> { _ =>
      binding.answer.set(done.state)
      binding.context.normalized(source, done)
    }))

    def notice = Option(dom.document.querySelector(".eva-editor__error--warning"))

    pollUntil(dom.document.querySelector(".spec-normalize") != null, "the editor is shown").map { _ =>
      click(dom.document.querySelector(".spec-normalize"))
      assertEquals(f.state.now(), done.state)
      val line = notice.get.querySelector("details.eva-editor__notice")
      assert(line != null && !line.hasAttribute("open"), notice.get.outerHTML)
      val items = notice.get.querySelectorAll("li")
      assertEquals(line.querySelector("summary").textContent, items.length.toString, "the summary counts the changes")
      assert(items.length > 0 && items.toSeq.exists(_.textContent.contains("@staticmethod")), notice.get.outerHTML)
      click(notice.get.querySelector(".eva-editor__dismiss"))
      assertEquals(notice, None)
    }.andThen { case _ => f.close() }
  }

  test("a download commits the editor's drafts first; drafts that stay behind save nothing and say so in the notices row") {
    val drafted = ProgrammingState.fromRaw("print(2)\n", Python)
    val state = Var[ProgrammingState](ProgrammingState.fromRaw("print(1)\n", Python))
    val committable = Var(false)
    val pending = Var(true)
    val drafting = new EvaEditorTab {
      override val language = Python

      override def icon: UiIcon = UiIcon.Source

      override def content(binding: EvaEditorTab.Binding): HtmlAppElement = new HtmlAppElement with EvaCommitControls {
        override val commitPreview: Signal[CommitPreview] = pending.signal.combineWith(binding.answer.signal)
          .map((left, answer) => CommitPreview(left, analysed = true, if left then drafted else answer, Seq.empty))

        override def getDomElement(): Element = div(binding.context.commitRequests.filter(_ => committable.now()) --> { _ =>
          binding.answer.set(drafted)
          pending.set(false)
        })
      }
    }
    val saved = Var(Vector.empty[String])
    val listener: js.Function1[dom.Event, Unit] = event =>
      Option(event.target.asInstanceOf[dom.Element].getAttribute("download")).foreach { name =>
        saved.update(_ :+ name.split('.').last)
        event.preventDefault()
      }
    dom.document.addEventListener("click", listener, useCapture = true)
    val labels = EvaEditorLabels.fromContent(id => Val(InteractionEditorTexts(id)), InteractionEditorTexts.messages)
    val close = mount(EvaEditor(state, Var(EvaEditorConfig(enabledLanguages = List(Python))), EvaTestContext.environment(labels), Some(Seq(drafting))).getDomElement())

    def notice = Option(dom.document.querySelector(".eva-editor__notices [role=alert]"))

    click(dom.document.querySelector(".eva-editor__download"))
    pollUntil(notice.nonEmpty, "a draft that cannot commit is reported").flatMap { _ =>
      assertEquals(saved.now(), Vector.empty)
      committable.set(true)
      click(dom.document.querySelector(".eva-editor__download"))
      pollUntil(saved.now().nonEmpty, "the committed answer is saved")
    }.map { _ =>
      assertEquals((saved.now(), state.now(), notice), (Vector("py"), drafted, None))
    }.andThen { case _ =>
      dom.document.removeEventListener("click", listener, useCapture = true)
      close()
    }
  }

  test("a tab blocked by an overload names it, in the page's language") {
    val source = ProgrammingState.fromRaw(
      """class Main {
        |  static void draw(int size) { }
        |  static void draw(double size) { }
        |}""".stripMargin, Java)
    val f = new Fixture(source, List(Java, Python), forms = LocalWorker.programForms(), human = Val(German))
    pollUntil(explanation(tab("Python")).contains("Überladung"), "the analysis blocks Python", attempts = 1000).map { _ =>
      val python = tab("Python")
      assertEquals(python.getAttribute("aria-disabled"), "true")
      val description = python.querySelector(".availability-explanation").textContent
      assert(description.contains("Die Methode draw(int) hat eine Überladung mit ebenso vielen Parametern"), description)
    }.andThen { case _ => f.close() }
  }

  test("other tabs follow the current draft: enabled when it reads completely, blocked when unfinished, the latest draft decides") {
    val valid = ProgrammingState.fromRaw(
      "public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(12);\n  }\n}\n\n\t  ", Java,
      KnownDependencies.libraries)
    val unfinished = ProgrammingState.fromRaw(
      "public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(12);\n  }\n\n\t  ", Java,
      KnownDependencies.libraries)
    val f = new Fixture(valid, forms = LocalWorker.programForms())

    def others = Seq("Python", "Snap!").map(tab)

    /** Python and Snap! once the analysis of the current draft offers them, or blocks them naming its reason. */
    def offered(enabled: Boolean, clue: String): Future[Unit] = pollUntil(others.forall(other =>
      if enabled then other.getAttribute("aria-disabled") == "false"
      else other.getAttribute("aria-disabled") == "true" && explanation(other).contains(":")), clue, attempts = 1000)

    offered(enabled = true, "a draft that reads completely offers the other languages").flatMap { _ =>
      f.state.set(unfinished)
      offered(enabled = false, "an unfinished draft blocks them")
    }.flatMap { _ =>
      assertEquals(tab("Java").getAttribute("aria-selected"), "true")
      Seq(valid, unfinished, valid).foreach(f.state.set)
      offered(enabled = true, "the latest draft decides")
    }.map { _ =>
      assertEquals(f.state.now(), valid)
    }.andThen { case _ => f.close() }
  }

  test("every re-analysis disables the other tabs; a click meanwhile switches once analysed") {
    val first = ProgrammingState.fromRaw("class Main {\n  static void main(String[] args) {\n    Turtle.forward(1);\n  }\n}\n", Java,
      KnownDependencies.libraries)
    val committed = ProgrammingState.fromRaw("class Main {\n  static void main(String[] args) {\n    Turtle.forward(2);\n  }\n}\n", Java,
      KnownDependencies.libraries)
    val f = new Fixture(first, List(Java, Python), forms = LocalWorker.programForms())
    pollUntil(tab("Python").getAttribute("aria-disabled") == "false", "the first analysis enables Python", attempts = 1000).flatMap { _ =>
      // As pressing a tab commits an editor's pending input: the answer changes just before the click.
      f.state.set(committed)
      assertEquals(tab("Python").getAttribute("aria-disabled"), "true", "the re-analysis disables the tab")
      assertEquals(tab("Java").getAttribute("aria-disabled"), "false", "the answer's own language stays selected")
      click(tab("Python"))
      assertEquals(f.state.now(), committed, "a click on a tab being analysed does not convert yet")
      pollUntil(f.state.now().associatedLanguage == Python, "the click converts once the re-analysis arrived", attempts = 1000)
    }.map { _ =>
      assert(f.state.now().asInstanceOf[it.evadid.vm.state.ProgrammingStateTextBased].moduleTexts.head
        .contains("forward(2)"), "the switch converts the answer committed before it")
    }.andThen { case _ => f.close() }
  }

  test("a converted deployed answer keeps the other tabs disabled until its analysis arrives; a click on the workbook's language meanwhile then converts") {
    val libraries = KnownDependencies.libraries
    val text = "import turtle\n\ndef main():\n    turtle.forward(10)\nmain()"
    val deployed = PseudoProgrammingState.of(GdpDeployedProgram.DeployedAnswer(
      text, Python, libraries, "sha256:deployed"))
    // The workbook's language is Java, which a pseudo answer does not follow; converting it keeps Python.
    val workbook = Var[ProgrammingLanguage](Java)
    val f = new Fixture(deployed, List(Java, Python), forms = LocalWorker.programForms(), workbookLanguage = Some(workbook))
    laterOnPage(50).flatMap { _ =>
      assertEquals(f.state.now(), deployed, "the workbook's language does not convert a pseudo answer")
      f.state.set(deployed.converted.toOption.get.state)
      assertEquals(f.state.now().associatedLanguage, Python)
      assertEquals(tab("Java").getAttribute("aria-disabled"), "true", "the converted answer's analysis is pending")
      click(tab("Java"))
      assertEquals(f.state.now().associatedLanguage, Python, "a click on a tab being analysed does not convert yet")
      pollUntil(f.state.now().associatedLanguage == Java,
        "once analysed, the click converts although the workbook's language is Java already", attempts = 1000)
    }.map { _ =>
      assertEquals(workbook.now(), Java)
      assertEquals(f.created.now().last, Java)
    }.andThen { case _ => f.close() }
  }

  test("arrow keys move focus between tabs without switching the draft") {
    val source = ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python)
    val f = new Fixture(source)
    try {
      val current = tab("Python")
      assertEquals(current.getAttribute("role"), "tab")
      assertEquals(current.getAttribute("aria-selected"), "true")
      assertEquals(dom.document.querySelector(".eva-editor .html-tabs__list").getAttribute("role"), "tablist")
      current.asInstanceOf[js.Dynamic].focus()
      val event = js.Dynamic.newInstance(dom.window.asInstanceOf[js.Dynamic].KeyboardEvent)(
        "keydown", js.Dynamic.literal(key = "ArrowRight", bubbles = true))
      current.asInstanceOf[js.Dynamic].dispatchEvent(event)
      assertEquals(dom.document.activeElement.asInstanceOf[dom.Element].getAttribute("aria-label"), "Java")
      assertEquals(f.state.now(), source)
      assertEquals(tab("Python").getAttribute("aria-selected"), "true")
    } finally f.close()
  }

  private def laterOnPage(milliseconds: Int): Future[Unit] = {
    val completed = Promise[Unit]()
    dom.window.asInstanceOf[js.Dynamic].setTimeout(() => completed.success(()), milliseconds)
    completed.future
  }
}
