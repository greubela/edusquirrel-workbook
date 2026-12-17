package it.evadid.homepage.webElements.editor.code.ComponentEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.{JavaClassEditor, JavaFunctionEditor}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.{PythonClassEditor, PythonFunctionEditor}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.core.datastructures.language.AppLanguage

/** Java's and Python's class and function editors share one update logic: local edits are spliced into the
  * structure editor's state as drafts.
  */
class FragmentCodeEditorSpec extends EditorDomSuite {
  /** The ranges of these tests are in Java answers. */
  private given FragmentSource = FragmentSource.java

  private val logger = Logger.withNameAndPrefixes(Some("fragment-editor-test"), PrintToStdLogger.printNothing)
  private val helperClass = "class Helper {\n  void other() {}\n}"
  private val mainClass = "class Main {\n  static void helper() {}\n  static void main(String[] args) { forward(10); }\n}"
  private val helper = BeEntityName.fromCodeString("Helper")
  private val main = BeEntityName.fromCodeString("Main")

  private def shownOf(text: String, language: AppLanguage.ProgrammingLanguage) =
    CodeComponentEditorState.of(ProgrammingStateTextBased.fromRaw(text, language))

  private def state() = Var(shownOf(helperClass + "\n\n" + mainClass, Java))

  private def classes(state: Var[CodeComponentEditorState]) = state.now().definedClasses

  private def withMounted[E <: FragmentCodeEditor[?]](editor: E)(body: E => Future[Unit]): Future[Unit] = {
    val close = mount(editor.getDomElement())
    Future.unit.flatMap(_ => body(editor)).andThen { case _ => close() }
  }

  private def mainFunction(state: Var[CodeComponentEditorState]) =
    JavaFunctionEditor.find(state.now(), main, "static void main(String[] args) { forward(10); }").get

  test("a class editor edits the whole class; renaming its declaration renames the entry in place") {
    val answer = state()
    withMounted(JavaClassEditor(logger, answer, Val("loading"))) { editor =>
      editor.select(helper)
      assertEquals(editor.local.now(), helperClass)
      editor.local.set(helperClass.replace("other", "renamed"))
      eventually(classes(answer)(helper).contains("renamed"), "class edit written").flatMap { _ =>
        assertEquals(classes(answer)(main), mainClass, "other classes are untouched")
        editor.local.set(helperClass.replace("class Helper", "class Tool"))
        eventually(!classes(answer).contains(helper), "class renamed")
      }.map { _ =>
        assertEquals(classes(answer).keys.toList.map(_.universalInterpretation()), List("tool", "main"))
        val owner = ManualOwner()
        assertEquals(editor.target.observe(using owner).now().map(_.universalInterpretation()), Some("tool"))
        owner.killSubscriptions()
      }
    }
  }

  test("a function editor writes its method into the class; unfinished code keeps its place") {
    val answer = state()
    withMounted(JavaFunctionEditor(logger, answer, Val("loading"))) { editor =>
      editor.select(mainFunction(answer))
      assertEquals(editor.local.now(), "static void main(String[] args) { forward(10); }")
      editor.local.set("static void main(String[] args) { forward(")
      eventually(classes(answer)(main).contains("forward(\n}"), "unfinished method written").flatMap { _ =>
        assert(classes(answer)(main).startsWith("class Main {\n  static void helper() {}\n"), classes(answer)(main))
        editor.local.set("static void start(String[] args) { forward(25); }")
        eventually(classes(answer)(main).contains("forward(25)"), "finished method written")
      }.map { _ =>
        assertEquals(classes(answer)(main), mainClass.replace("main(String[] args) { forward(10); }", "start(String[] args) { forward(25); }"))
        assertEquals(classes(answer)(helper), helperClass)
        val owner = ManualOwner()
        assertEquals(editor.target.observe(using owner).now().map(_.method.name), Some("start"), "the renamed method stays selected")
        owner.killSubscriptions()
      }
    }
  }

  test("child cleanup commits the final fragment, but cannot overwrite a newer restored answer") {
    def closing(restored: Boolean): Future[Unit] = {
      val answer = state()
      val editor = JavaFunctionEditor(logger, answer, Val("loading"))
      val finalDraft = "static void main(String[] args) { forward(55); }"
      val close = mount(div(editor.getDomElement(), span(onUnmountCallback(_ => editor.local.set(finalDraft)))))
      editor.select(mainFunction(answer))
      close()
      val replacement = shownOf("class NewAnswer {}", Java)
      if restored then answer.set(replacement)
      Future.unit.map { _ =>
        if restored then assertEquals(answer.now(), replacement)
        else assertEquals(classes(answer)(main), mainClass.replace("forward(10)", "forward(55)"))
      }
    }

    closing(false).flatMap(_ => closing(true))
  }

  test("outside changes refresh the local text, follow a moved method and report a removed one") {
    val answer = state()
    withMounted(JavaFunctionEditor(logger, answer, Val("loading"))) { editor =>
      val owner = ManualOwner()
      val located = editor.located.observe(using owner)
      editor.select(mainFunction(answer))
      answer.set(shownOf(helperClass + "\n\n" +
        "class Main {\n  static void main(String[] args) { forward(30); }\n  static void helper() {}\n}", Java))
      assertEquals(editor.local.now(), "static void main(String[] args) { forward(30); }")
      assert(located.now())
      answer.set(shownOf(helperClass, Java))
      assert(!located.now(), "the method is gone")
      assertEquals(editor.local.now(), "static void main(String[] args) { forward(30); }", "the last text stays visible")
      owner.killSubscriptions()
      Future.unit
    }
  }

  /** The scope `editor` reports once `draft` replaced its fragment `identity` in the answer. */
  private def widenedBy[I](editor: FragmentCodeEditor[I], identity: I, draft: String => String): Future[Option[FragmentCodeEditor.Scope]] = {
    val close = mount(editor.getDomElement())
    val owner = ManualOwner()
    val widened = editor.widened.observe(using owner)
    editor.select(identity)
    val (before, written) = (editor.state.now(), draft(editor.local.now()))
    assertEquals(widened.now(), None)
    editor.local.set(written)
    eventually(editor.state.now() != before, "draft written").map { _ =>
      assertEquals(editor.local.now(), written, "the whole draft stays in the editor")
      widened.now()
    }.andThen { case _ => owner.killSubscriptions(); close() }
  }

  test("any code typed around a Java method widens the draft to its class; code outside a class to the whole program") {
    import FragmentCodeEditor.Scope
    def widened(draft: String => String) = {
      val answer = state();
      widenedBy(JavaFunctionEditor(logger, answer, Val("loading")), mainFunction(answer), draft)
    }

    val methods = state()
    // The editor shows the method without its class indentation and stores what is typed with it.
    widenedBy(JavaFunctionEditor(logger, methods, Val("loading")), mainFunction(methods), _ + "\nstatic void extra() { forward(42); }")
      .flatMap { scope =>
        assertEquals(scope, Some(Scope.Owner))
        assert(classes(methods)(main).contains("forward(10); }\n  static void extra() { forward(42); }"), classes(methods)(main))
        widened(_ + "\n  static int size = 3;")
      }.flatMap { scope =>
        assertEquals(scope, Some(Scope.Owner), "a method and an attribute are shown by their class")
        widened(_ + "\n  int")
      }.flatMap { scope =>
        assertEquals(scope, Some(Scope.Owner), "unfinished code after the method switches at once")
        widened(_ => "  \n")
      }.flatMap { scope =>
        assertEquals(scope, Some(Scope.Owner), "a removed method is shown by its class")
        widened(_ => "// later")
      }.flatMap { scope =>
        assertEquals(scope, Some(Scope.Owner), "a method replaced by a comment is removed as well")
        val twoClasses = state()
        widenedBy(JavaClassEditor(logger, twoClasses, Val("loading")), helper, _ + "\n\nclass Extra {")
      }.flatMap { scope =>
        assertEquals(scope, None, "unclosed brackets are still being typed")
        val twoClasses = state()
        widenedBy(JavaClassEditor(logger, twoClasses, Val("loading")), helper, _ + "\n\nclass Extra {}")
      }.map(scope => assertEquals(scope, Some(Scope.Program), "code outside the class needs the whole program"))
  }

  test("a statement typed inside a method widens nothing and becomes a draft of that method, not of the program") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    val answer = state()
    val committed = answer.now().fullProgram
    widenedBy(JavaFunctionEditor(logger, answer, Val("loading")), mainFunction(answer), _.replace("forward(10);", "forward(10);\n    forward(20);"))
      .map { scope =>
        assertEquals(scope, None)
        assertEquals(answer.now().fullProgram, committed, "the committed program stays until a commit")
        assertEquals(answer.now().uncommittedChanges.keySet, Set(StructurePath(Vector(StructureDefinition(StructureType.Class, "Main"),
          StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))))
        assert(answer.now().text.contains("forward(20)"), answer.now().text)
      }
  }

  test("cursor offsets map from a fragment to the printed program") {
    val answer = state()
    val range = FragmentRange(main, mainClass.indexOf("static void main"), mainClass.length - 2)
    val printed = range.printedOffset(answer.now(), 3).getOrElse(fail("the fragment is written"))
    assertEquals(answer.now().text.substring(printed, printed + 4), "tic ")
    assertEquals(range.fragmentOffset(answer.now(), printed), Some(3))
    assertEquals(range.fragmentOffset(answer.now(), 0), None, "before the fragment")
  }

  test("fragment ranges map to lines of the printed program") {
    val answer = state()
    val range = FragmentRange(main, mainClass.indexOf("static void main"), mainClass.length - 2)
    assertEquals(range.text(answer.now()).map(_.take(16)), Some("static void main"))
    assertEquals(range.firstLineNumber(answer.now()), 7)
    assertEquals(FragmentRange(helper, 0, 1).firstLineNumber(answer.now()), 1)
  }

  test("diagnostics of the printed program move into the fragment's own lines; others are left out") {
    import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor.Diagnostic
    val answer = state()
    val range = FragmentRange(main, mainClass.indexOf("static void main"), mainClass.length - 2)
    val line = "  static void main(String[] args) { forward(10); }"
    val call = Diagnostic(7, Some(7), Some(line.indexOf("forward")), Some(line.indexOf("(10)")), "unknown", "warning")
    assertEquals(range.localize(answer.now(), call),
      Some(call.copy(line = 1, endLine = Some(1), fromCh = Some(line.indexOf("forward") - 2), toCh = Some(line.indexOf("(10)") - 2))))
    assertEquals(range.localize(answer.now(), Diagnostic(7, None, None, None, "error", "error")),
      Some(Diagnostic(1, Some(1), None, None, "error", "error")), "a whole-line mark stays whole")
    assertEquals(range.localize(answer.now(), call.copy(line = 2, endLine = Some(2))), None, "outside the fragment")
    assertEquals(Seq(2, 6, 8).map(at => range.localize(answer.now(), Diagnostic(at))), Seq(None, None, None),
      "a whole-line mark before or after the fragment")
    val whole = FragmentRange(main, 0, mainClass.length)
    assertEquals(whole.localize(answer.now(), call).map(mark => (mark.line, mark.fromCh)), Some((3, Some(line.indexOf("forward")))))
  }

  test("fragments, their first line, a diagnostic, a draft's mark and a main flag lie where the program text holds their owner") {
    import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor.Diagnostic
    import it.evadid.vm.editing.commits.UncommittedChanges
    import it.evadid.vm.editing.text.PythonMethodEditing
    /** A program `text` in `language`, its owner `owner`'s fragment `fragment`, and a draft of it replacing `before` by
      * `after`, which marks `marked`.
      */
    final case class Sample(text: String, language: AppLanguage.ProgrammingLanguage,
        owner: BeEntityName, fragment: String, before: String, after: String, marked: String)
    val method = "static void main(String[] args) { forward(10); }"
    val python = "import turtle\n\nclass Box:\n    size = 1\n\ndef main():\n    forward(Box.size)\n\nmain()\n"
    val samples = Seq("\n", "\n\n\n\n").map(gap => Sample(helperClass + gap + mainClass, Java, main, method, "10", "20", "2")) :+
      Sample(python, Python, PythonMethodEditing.module, "def main():\n    forward(Box.size)", "Box.size", "Box.size + 1", " + 1")
    samples.foreach { sample =>
      given sources: FragmentSource = if sample.language == Java then FragmentSource.java else FragmentSource.python

      val state = shownOf(sample.text, sample.language)
      val stored = sources.source(state, sample.owner).getOrElse(fail(s"no owner ${sample.owner}"))
      val range = FragmentRange(sample.owner, stored.indexOf(sample.fragment), stored.indexOf(sample.fragment) + sample.fragment.length)

      def lineOf(text: String, offset: Int) = text.substring(0, offset).count(_ == '\n') + 1

      def columnOf(text: String, offset: Int) = offset - (text.lastIndexOf('\n', offset - 1) + 1)

      val line = lineOf(sample.text, sample.text.indexOf(sample.fragment))
      assertEquals(range.firstLineNumber(state), line, sample.text)
      assertEquals(FragmentRange(sample.owner, 0, stored.length).firstLineNumber(state), lineOf(sample.text, sample.text.indexOf(stored.take(12))),
        s"the whole owner: ${sample.text}")

      val at = sample.text.indexOf(sample.before, sample.text.indexOf(sample.fragment))
      val local = sample.fragment.indexOf(sample.before)
      val diagnostic = Diagnostic(lineOf(sample.text, at), Some(lineOf(sample.text, at)), Some(columnOf(sample.text, at)),
        Some(columnOf(sample.text, at) + sample.before.length), "unknown", "warning")
      assertEquals(range.localize(state, diagnostic).map(found => (found.line, found.fromCh)),
        Some((lineOf(sample.fragment, local), Some(columnOf(sample.fragment, local)))), sample.text)
      assertEquals(range.localize(state, diagnostic.copy(line = 1, endLine = Some(1))), None, "another owner's line")

      val main = ProgrammingStateConverter.mainEntries(state.program.state).orThrow.map(_.span.startLine)
      assertEquals(main, Vector(line), "the full source flags the main's first line")
      assertEquals(main.flatMap(flagged => range.localize(state, Diagnostic(flagged)).map(_.line)), Vector(1), "so does the fragment")

      val draft = sample.fragment.replace(sample.before, sample.after)
      val (next, drafted) = range.replace(state, draft).getOrElse(fail("the draft is written"))
      val changes = UncommittedChanges.of(sample.language, next.focused.text, sources.sources(next), next.written)
      assertEquals(changes.spans.map(_.shown.start.line), Vector(lineOf(sample.text, at)), "the full source marks the draft's line")
      assertEquals(drafted.changeMarks(next, changes).map(mark => draft.substring(mark.from, mark.to)), Seq(sample.marked), sample.text)
      assertEquals(drafted.firstLineNumber(next), line)
    }
  }

  private val boxClass = "class Box:\n    def f(self):\n        return 1\n\n    def g(self):\n        return 2\n"
  private val box = BeEntityName.fromCodeString("Box")

  private def python() = Var(shownOf(boxClass + "\nb = Box()\n", Python))

  test("a Python method is edited without its class indentation and stored indented") {
    val answer = python()
    withMounted(PythonFunctionEditor(logger, answer, Val("loading"))) { editor =>
      editor.select(PythonFunctionEditor.Function(box, "f", 0))
      assertEquals(editor.local.now(), "def f(self):\n    return 1")
      editor.local.set("def f(self):\n    return 3")
      eventually(answer.now().definedClasses(box).contains("    def f(self):\n        return 3\n"), "method edit written").map { _ =>
        assert(answer.now().definedClasses(box).contains("    def g(self):\n        return 2"), "the next method is untouched")
        assert(answer.now().mainScript.contains("b = Box()"))
        assertEquals(editor.local.now(), "def f(self):\n    return 3", "the draft is not replaced by its stored form")
      }
    }
  }

  test("a fragment offers the members at its cursor as its program reads them with the typed draft in place") {
    val answer = Var(shownOf("class Box:\n    def __init__(self, size: int):\n        self.size: int = size\n\n    def grow(self):\n        return 1\n", Python))
    withMounted(PythonFunctionEditor(logger, answer, Val("loading"))) { editor =>
      editor.select(PythonFunctionEditor.Function(box, "grow", 0))
      val draft = "def grow(self):\n    self."
      editor.completions(draft, draft.length).map(found => assert(Set("size", "grow").subsetOf(found.map(_.name).toSet), found))
    }
  }

  test("an unfinished Python draft stays in place, and an unmounted editor writes nothing more") {
    val answer = python()
    val editor = PythonFunctionEditor(logger, answer, Val("loading"))
    withMounted(editor) { editor =>
      editor.select(PythonFunctionEditor.Function(box, "g", 0))
      editor.local.set("def g(self):\n    return (")
      eventually(answer.now().definedClasses(box).contains("return ("), "unfinished draft written").map(_ => ())
    }.flatMap { _ =>
      val closed = answer.now()
      editor.local.set("def g(self):\n    return 9")
      Future(()).flatMap(_ => Future(())).map(_ => assertEquals(answer.now(), closed, "a released editor does not write"))
    }
  }

  test("any code typed around a Python method widens the draft to its class; code outside a class to the whole program") {
    import FragmentCodeEditor.Scope
    val f = PythonFunctionEditor.Function(box, "f", 0)

    def widened(draft: String => String) = widenedBy(PythonFunctionEditor(logger, python(), Val("loading")), f, draft)

    val methods = python()
    widenedBy(PythonFunctionEditor(logger, methods, Val("loading")), f, _ + "\n\ndef h(self):\n    return 4").flatMap { scope =>
      assertEquals(scope, Some(Scope.Owner))
      assert(methods.now().definedClasses(box).contains("    def h(self):\n        return 4"), methods.now().definedClasses(box))
      widened(_ + "\n\nsize = 3")
    }.flatMap { scope =>
      assertEquals(scope, Some(Scope.Owner), "a method and an attribute are shown by their class")
      widened("p\n" + _)
    }.flatMap { scope =>
      assertEquals(scope, Some(Scope.Owner), "a single character before the method switches at once")
      widened(_ + "\n    pass")
    }.flatMap { scope =>
      assertEquals(scope, None, "the method's own body stays")
      widened(_ => "")
    }.flatMap { scope =>
      assertEquals(scope, Some(Scope.Owner), "a removed method is shown by its class")
      widenedBy(PythonClassEditor(logger, python(), Val("loading")), box, _ + "\nc")
    }.map(scope => assertEquals(scope, Some(Scope.Program), "code outside the class needs the whole program"))
  }

  test("the Python class editor edits the whole class or module and follows a renamed class") {
    val answer = python()
    withMounted(PythonClassEditor(logger, answer, Val("loading"))) { editor =>
      editor.select(box)
      val stored = answer.now().definedClasses(box)
      assert(stored.startsWith("class Box:") && stored.contains("return 2"), stored)
      assertEquals(editor.local.now(), stored)
      editor.local.set(stored.replace("class Box:", "class Crate:"))
      eventually(answer.now().definedClasses.contains(BeEntityName.fromCodeString("Crate")), "class renamed").map { _ =>
        assertEquals(answer.now().definedClasses.keys.toList, List(BeEntityName.fromCodeString("Crate")))
        assertEquals(editor.target.observe(using ManualOwner()).now(), Some(BeEntityName.fromCodeString("Crate")))
      }
    }
  }
}
