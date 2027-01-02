package it.evadid.homepage.webElements.editor.code.component

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.vm.diagnostics.Severity
import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.uml.{UmlEntityKey, UmlEntityKind, UmlMemberKey}
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.core.datastructures.language.AppLanguage

/** One editor shows the source of a class or module of a Java or Python answer: local edits are spliced into the
  * structure editor's state as drafts. Its code is focused on one function, the others folded ([[OwnerCodeEditor]]).
  */
class OwnerCodeEditorSpec extends EditorDomSuite {
  /** The owners of these tests are in Java answers. */
  private given OwnerSources = OwnerSources.java

  private val logger = Logger.withNameAndPrefixes(Some("owner-editor-test"), PrintToStdLogger.printNothing)
  private val helperClass = "class Helper {\n  void other() {}\n}"
  private val mainClass = "class Main {\n  static void helper() {}\n  static void main(String[] args) { forward(10); }\n}"
  private val helper = BeEntityName.fromCodeString("Helper")
  private val main = BeEntityName.fromCodeString("Main")

  private def shownOf(text: String, language: AppLanguage.ProgrammingLanguage) =
    CodeComponentEditorState.of(ProgrammingStateTextBased.fromRaw(text, language))

  private def state() = Var(shownOf(helperClass + "\n\n" + mainClass, Java))

  private def classes(state: Var[CodeComponentEditorState]) = state.now().definedClasses

  private def javaEditor(answer: Var[CodeComponentEditorState]) = OwnerCodeEditor(logger, answer, Val("loading"))(using OwnerSources.java)

  private def pythonEditor(answer: Var[CodeComponentEditorState]) = OwnerCodeEditor(logger, answer, Val("loading"))(using OwnerSources.ofModule(Python))

  /** The text `editor` shows. */
  private def shown(editor: OwnerCodeEditor): String = {
    val owner = ManualOwner()
    try editor.draft.text.observe(using owner).now() finally owner.killSubscriptions()
  }

  /** Types `text` into `editor` and commits it. */
  private def typed(editor: OwnerCodeEditor, text: String): Unit = {
    editor.draft.typed(text)
    editor.flushTyped()
  }

  private def withMounted(editor: OwnerCodeEditor)(body: OwnerCodeEditor => Future[Unit]): Future[Unit] = {
    val close = mount(editor.getDomElement())
    Future.unit.flatMap(_ => body(editor)).andThen { case _ => close() }
  }

  test("a class editor edits the whole class; renaming its declaration renames the entry in place") {
    val answer = state()
    withMounted(javaEditor(answer)) { editor =>
      editor.select(helper)
      assertEquals(shown(editor), helperClass)
      typed(editor, helperClass.replace("other", "renamed"))
      pollUntil(classes(answer)(helper).contains("renamed"), "class edit written").flatMap { _ =>
        assertEquals(classes(answer)(main), mainClass, "other classes are untouched")
        typed(editor, helperClass.replace("class Helper", "class Tool"))
        pollUntil(!classes(answer).contains(helper), "class renamed")
      }.map { _ =>
        assertEquals(classes(answer).keys.toList.map(_.universalInterpretation()), List("tool", "main"))
        val owner = ManualOwner()
        assertEquals(editor.target.observe(using owner).now().map(_.universalInterpretation()), Some("tool"))
        owner.killSubscriptions()
      }
    }
  }

  test("unmounting commits the draft at its owner; an answer restored afterwards stays") {
    def closing(restored: Boolean): Future[Unit] = {
      val answer = state()
      val editor = javaEditor(answer)
      val finalDraft = mainClass.replace("forward(10)", "forward(55)")
      val close = mount(editor.getDomElement())
      editor.select(main)
      editor.draft.typed(finalDraft)
      close()
      assertEquals(classes(answer)(main), finalDraft)
      val replacement = shownOf("class NewAnswer {}", Java)
      if restored then answer.set(replacement)
      Future.unit.map { _ =>
        if restored then assertEquals(answer.now(), replacement)
        else assertEquals(classes(answer)(main), finalDraft)
      }
    }

    closing(false).flatMap(_ => closing(true))
  }

  test("a draft merges with outside changes of another owner and of other lines of its own, and is committed to its owner when another is shown") {
    val spaced = "class Main {\n  static void helper() {}\n\n  static void main(String[] args) { forward(10); }\n}"
    val answer = Var(shownOf(helperClass + "\n\n" + spaced, Java))
    withMounted(javaEditor(answer)) { editor =>
      editor.select(main)
      val stored = OwnerText(main).text(answer.now()).getOrElse(fail("Main is written"))
      editor.draft.typed(stored.replace("forward(10)", "forward(55)"))
      val outside = for {
        (withHelper, _) <- OwnerText(helper).replace(answer.now(), helperClass.replace("other", "renamed"))
        (both, _) <- OwnerText(main).replace(withHelper, stored.replace("helper() {}", "helper() { turn(5); }"))
      } yield both
      answer.set(outside.getOrElse(fail("both owners are written")))
      val merged = stored.replace("forward(10)", "forward(55)").replace("helper() {}", "helper() { turn(5); }")
      assertEquals(shown(editor), merged, "the draft keeps what was typed and shows the outside change")
      editor.flushTyped()
      assertEquals(classes(answer)(main), merged)
      assert(classes(answer)(helper).contains("renamed"), "the other owner keeps its change")
      editor.draft.typed(merged.replace("forward(55)", "forward(66)"))
      editor.select(helper)
      assert(classes(answer)(main).contains("forward(66)"), "showing another owner commits the draft to its own")
      assertEquals(shown(editor), classes(answer)(helper))
      Future.unit
    }
  }

  test("outside changes refresh the local text and report a removed class") {
    val answer = state()
    withMounted(javaEditor(answer)) { editor =>
      val owner = ManualOwner()
      val located = editor.located.observe(using owner)
      editor.select(main)
      val moved = "class Main {\n  static void main(String[] args) { forward(30); }\n  static void helper() {}\n}"
      answer.set(shownOf(helperClass + "\n\n" + moved, Java))
      assertEquals(shown(editor), moved)
      assert(located.now())
      answer.set(shownOf(helperClass, Java))
      assert(!located.now(), "the class is gone")
      assertEquals(shown(editor), moved, "the last text stays visible")
      owner.killSubscriptions()
      Future.unit
    }
  }

  /** Writes `draft` of the text `editor` shows of `owner` into its answer: the text then in the editor. */
  private def drafted(editor: OwnerCodeEditor, owner: BeEntityName, draft: String => String): Future[String] = {
    val close = mount(editor.getDomElement())
    editor.select(owner)
    val (before, written) = (editor.state.now(), draft(shown(editor)))
    typed(editor, written)
    pollUntil(editor.state.now() != before, "draft written").map { _ =>
      assertEquals(shown(editor), written, "the whole draft stays in the editor")
      shown(editor)
    }.andThen { case _ => close() }
  }

  test("code typed beside a class stays in its editor, unfinished or holding another class") {
    val (unfinished, twoClasses) = (state(), state())
    drafted(javaEditor(unfinished), helper, _ + "\n\nclass Extra {").flatMap { _ =>
      assert(unfinished.now().text.contains("class Extra {"), unfinished.now().text)
      drafted(javaEditor(twoClasses), helper, _ + "\n\nclass Extra {}")
    }.flatMap { _ =>
      assert(twoClasses.now().text.contains("class Extra {}"), twoClasses.now().text)
      val module = python()
      drafted(pythonEditor(module), box, _ + "\nc").map(_ => assert(module.now().text.contains("\nc"), module.now().text))
    }
  }

  test("a statement typed inside a method becomes a draft of that method, not of the program") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    val answer = state()
    val committed = answer.now().fullProgram
    drafted(javaEditor(answer), main, _.replace("forward(10);", "forward(10);\n    forward(20);"))
      .map { _ =>
        assertEquals(answer.now().fullProgram, committed, "the committed program stays until a commit")
        assertEquals(answer.now().uncommittedChanges.keySet, Set(StructurePath(Vector(StructureDefinition(StructureType.Class, "Main"),
          StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))))
        assert(answer.now().text.contains("forward(20)"), answer.now().text)
      }
  }

  test("a function's extent runs from the start of its first line to its end; the focus is the function an offset lies in") {
    import it.evadid.vm.editing.text.{JavaMethodEditing, PythonMethodEditing}
    val code = "class Main {\n  static void main(String[] args) {\n    forward(10);\n  }\n\n  static void helper() {}\n}"
    val found = JavaMethodEditing.discover(code).flatMap(_.functions)
    val (from, to) = OwnerCodeEditor.extent(code, found.find(_.name == "main").get)
    assertEquals(code.substring(from, to), "  static void main(String[] args) {\n    forward(10);\n  }")
    val keys = found.map(function => diagramKey(function.name) -> function)
    assertEquals(OwnerCodeEditor.at(code, keys, code.indexOf("forward")), Some(diagramKey("main")))
    assertEquals(OwnerCodeEditor.at(code, keys, code.indexOf("helper")), Some(diagramKey("helper")))
    assertEquals(OwnerCodeEditor.at(code, keys, 0), None, "the class header is no function")

    val extents = PythonMethodEditing.functions(boxClass, Python, moduleScope = false).map(OwnerCodeEditor.extent(boxClass, _))
    assertEquals(extents.map((from, to) => boxClass.substring(from, to)),
      Vector("    def f(self):\n        return 1\n", "    def g(self):\n        return 2\n"))
  }

  private def diagramKey(function: String) = UmlEntityKey("Main", Some(UmlMemberKey(UmlEntityKind.Function, function, 0)))

  test("cursor offsets map from an owner's source to the printed program") {
    val answer = state()
    val owned = OwnerText(main)
    val local = mainClass.indexOf("static void main") + 3
    val printed = owned.printedOffset(answer.now(), local).getOrElse(fail("the owner is written"))
    assertEquals(answer.now().text.substring(printed, printed + 4), "tic ")
    assertEquals(owned.ownOffset(answer.now(), printed), Some(local))
    assertEquals(owned.ownOffset(answer.now(), 0), None, "in another owner")
  }

  test("an owner's source maps to lines of the printed program") {
    val answer = state()
    assertEquals(OwnerText(main).text(answer.now()), Some(mainClass))
    assertEquals(OwnerText(main).firstLineNumber(answer.now()), 5)
    assertEquals(OwnerText(helper).firstLineNumber(answer.now()), 1)
  }

  test("diagnostics of the printed program move into the owner's own lines; others are left out") {
    import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor.Diagnostic
    val answer = state()
    val owned = OwnerText(main)
    val line = "  static void main(String[] args) { forward(10); }"
    val call = Diagnostic(7, Some(7), Some(line.indexOf("forward")), Some(line.indexOf("(10)")), "unknown", Severity.Warning)
    assertEquals(owned.localize(answer.now(), call), Some(call.copy(line = 3, endLine = Some(3))))
    assertEquals(owned.localize(answer.now(), Diagnostic(7, None, None, None, "error", Severity.Error)),
      Some(Diagnostic(3, Some(3), None, None, "error", Severity.Error)), "a whole-line mark stays whole")
    assertEquals(owned.localize(answer.now(), Diagnostic(2, Some(2), Some(2), Some(6), "unknown", Severity.Warning)), None, "in another owner")
    assertEquals(Seq(2, 4).map(at => owned.localize(answer.now(), Diagnostic(at))), Seq(None, None),
      "a whole-line mark before the owner")
  }

  test("an owner's source, its first line, a diagnostic, a draft's mark and a main flag lie where the program text holds it") {
    import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor.Diagnostic
    import it.evadid.vm.editing.commits.UncommittedChanges
    import it.evadid.vm.editing.text.PythonMethodEditing
    /** A program `text` in `language`, its owner `owner` holding `fragment`, a line `elsewhere` of another owner, and a
      * draft of the owner replacing `before` (in `fragment`) by `after`, which marks `marked`.
      */
    final case class Sample(text: String, language: AppLanguage.ProgrammingLanguage,
        owner: BeEntityName, fragment: String, elsewhere: Int, before: String, after: String, marked: String)
    val method = "static void main(String[] args) { forward(10); }"
    val python = "import turtle\n\nclass Box:\n    size = 1\n\ndef main():\n    forward(Box.size)\n\nmain()\n"
    val samples = Seq("\n", "\n\n\n\n").map(gap => Sample(helperClass + gap + mainClass, Java, main, method, 1, "10", "20", "2")) :+
      Sample(python, Python, PythonMethodEditing.module, "def main():\n    forward(Box.size)", 3, "Box.size", "Box.size + 1", " + 1")
    samples.foreach { sample =>
      given sources: OwnerSources = if sample.language == Java then OwnerSources.java else OwnerSources.ofModule(Python)

      val state = shownOf(sample.text, sample.language)
      val stored = sources.source(state, sample.owner).getOrElse(fail(s"no owner ${sample.owner}"))
      val owned = OwnerText(sample.owner)

      def lineOf(text: String, offset: Int) = text.substring(0, offset).count(_ == '\n') + 1

      def columnOf(text: String, offset: Int) = offset - (text.lastIndexOf('\n', offset - 1) + 1)

      val line = lineOf(sample.text, sample.text.indexOf(sample.fragment))
      val ownLine = lineOf(stored, stored.indexOf(sample.fragment))
      val first = lineOf(sample.text, sample.text.indexOf(stored.take(12)))
      assertEquals(owned.firstLineNumber(state), first, sample.text)

      val at = sample.text.indexOf(sample.before, sample.text.indexOf(sample.fragment))
      val local = stored.indexOf(sample.before, stored.indexOf(sample.fragment))
      val diagnostic = Diagnostic(lineOf(sample.text, at), Some(lineOf(sample.text, at)), Some(columnOf(sample.text, at)),
        Some(columnOf(sample.text, at) + sample.before.length), "unknown", Severity.Warning)
      assertEquals(owned.localize(state, diagnostic).map(found => (found.line, found.fromCh)),
        Some((lineOf(stored, local), Some(columnOf(stored, local)))), sample.text)
      assertEquals(owned.localize(state, Diagnostic(sample.elsewhere)), None, "another owner's line")

      val main = ProgrammingStateConverter.mainEntries(state.program.state).orThrow.map(_.span.startLine)
      assertEquals(main, Vector(line), "the full source flags the main's first line")
      assertEquals(main.flatMap(flagged => owned.localize(state, Diagnostic(flagged)).map(_.line)), Vector(ownLine), "so does the owner")

      val draft = stored.replace(sample.before, sample.after)
      val (next, drafted) = owned.replace(state, draft).getOrElse(fail("the draft is written"))
      val changes = UncommittedChanges.of(sample.language, next.focus, next.focused.text, sources.sources(next), next.written)
      assertEquals(changes.spans.map(_.shown.start.line), Vector(lineOf(sample.text, at)), "the full source marks the draft's line")
      assertEquals(drafted.changeMarks(next, changes).map(mark => draft.substring(mark.from, mark.to)), Seq(sample.marked), sample.text)
      assertEquals(drafted.firstLineNumber(next), first)
    }
  }

  private val boxClass = "class Box:\n    def f(self):\n        return 1\n\n    def g(self):\n        return 2\n"
  private val box = BeEntityName.fromCodeString("Box")

  private def python() = Var(shownOf(boxClass + "\nb = Box()\n", Python))

  test("an owner offers the members at its cursor as its program reads them with the typed draft in place") {
    val answer = Var(shownOf("class Box:\n    def __init__(self, size: int):\n        self.size: int = size\n\n    def grow(self):\n        return 1\n", Python))
    withMounted(pythonEditor(answer)) { editor =>
      editor.select(box)
      val draft = shown(editor).replace("return 1", "self.")
      editor.completions(draft, draft.lastIndexOf("self.") + 5).map(found => assert(Set("size", "grow").subsetOf(found.map(_.name).toSet), found))
    }
  }

  test("an unfinished Python draft stays in place, and an unmounted editor writes nothing more") {
    val answer = python()
    val editor = pythonEditor(answer)
    withMounted(editor) { editor =>
      editor.select(box)
      typed(editor, shown(editor).replace("return 2", "return ("))
      pollUntil(answer.now().definedClasses(box).contains("return ("), "unfinished draft written").map(_ => ())
    }.flatMap { _ =>
      val closed = answer.now()
      editor.draft.typed(shown(editor).replace("return (", "return 9"))
      Future(()).flatMap(_ => Future(())).map(_ => assertEquals(answer.now(), closed, "a released editor does not write"))
    }
  }

  test("a Python class is edited whole and followed when renamed and follows a renamed class") {
    val answer = python()
    withMounted(pythonEditor(answer)) { editor =>
      editor.select(box)
      val stored = answer.now().definedClasses(box)
      assert(stored.startsWith("class Box:") && stored.contains("return 2"), stored)
      assertEquals(shown(editor), stored)
      typed(editor, stored.replace("class Box:", "class Crate:"))
      pollUntil(answer.now().definedClasses.contains(BeEntityName.fromCodeString("Crate")), "class renamed").map { _ =>
        assertEquals(answer.now().definedClasses.keys.toList, List(BeEntityName.fromCodeString("Crate")))
        assertEquals(editor.target.observe(using ManualOwner()).now(), Some(BeEntityName.fromCodeString("Crate")))
      }
    }
  }
}
