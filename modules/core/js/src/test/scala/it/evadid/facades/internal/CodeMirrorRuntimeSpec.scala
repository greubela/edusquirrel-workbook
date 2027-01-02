package it.evadid.facades.internal

import it.evadid.core.util.browser.Polling.pollUntil
import com.raquo.airstream.state.Var
import it.evadid.facades.CodeMirror.{CodeMirrorHandle, EditorConfig, Flowchart, FlowchartRow, FlowchartSlice}
import it.evadid.facades.CodeMirrorSuite
import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, C, Cpp, Java, ProgrammingLanguage, Python, Rust, SQL}
import it.evadid.vm.conversion.views.CodeCompletion
import org.scalajs.dom
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.control.NonFatal

class CodeMirrorRuntimeSpec extends CodeMirrorSuite {
  private def editor(parent: dom.Element = host(), doc: String = "", language: ProgrammingLanguage = Python,
      changes: js.Array[String] = js.Array(), firstLine: Int = 1): CodeMirrorHandle =
    CodeMirrorRuntime.createEditor(EditorConfig(parent, doc, value => changes.push(value), language, firstLineNumber = firstLine))

  private def viewIn(libs: js.Dynamic, parent: dom.Element): js.Dynamic =
    libs.EditorView.findFromDOM(parent.querySelector(".cm-editor"))

  private def edit(view: js.Dynamic, from: Int, to: Int, insert: String): Unit =
    view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = from, to = to, insert = insert), userEvent = "input.type"))

  private def press(libs: js.Dynamic, view: js.Dynamic, key: String, shift: Boolean = false): Boolean =
    CodeMirrorSuite.press(view, key, shift)

  private def select(view: js.Dynamic, anchor: Int, head: Int): Unit =
    view.dispatch(js.Dynamic.literal(selection = js.Dynamic.literal(anchor = anchor, head = head)))

  private def lineNumbers(parent: dom.Element): List[String] =
    parent.querySelectorAll(".cm-lineNumbers .cm-gutterElement").toList.drop(1).map(_.textContent)

  private def topNode(libs: js.Dynamic, view: js.Dynamic): String = libs.syntaxTree(view.state).topNode.name.asInstanceOf[String]

  /** Captures console warnings for one test. */
  private def capturingWarnings[A](body: js.Array[String] => Future[A]): Future[A] = {
    val console = js.Dynamic.global.console
    val original = console.warn
    val warnings = js.Array[String]()
    console.warn = ((message: String, _: js.Any) => {
      warnings.push(message);
      ()
    }): js.Function2[String, js.Any, Unit]
    val result = try body(warnings) catch {
      case NonFatal(error) => console.warn = original; throw error
    }
    result.andThen(_ => console.warn = original)
  }

  test("Python editors normalize tabs, report user edits and keep programmatic documents unreported") {
    withLibraries { libs =>
      val parent = host()
      val changes = js.Array[String]()
      val handle = editor(parent, "if x:\n\tpass", Python, changes)
      val view = viewIn(libs, parent)
      assertEquals(handle.getDoc(), "if x:\n    pass")
      assertEquals(topNode(libs, view), "Script")
      edit(view, 0, 0, "#")
      assertEquals(changes.toList, List("#if x:\n    pass"))
      handle.setDoc("a\tb")
      assertEquals(handle.getDoc(), "a    b")
      val unchanged = view.state
      handle.setDoc("a\tb")
      assert(view.state eq unchanged, "an identical document is not dispatched")
      handle.setDoc(null)
      assertEquals(handle.getDoc(), "")
      assertEquals(changes.length, 1)
      handle.focus()
      assert(view.hasFocus.asInstanceOf[Boolean])
      handle.destroy()
      handle.destroy()
      handle.setFirstLineNumber(4)
      assertEquals(parent.querySelector(".cm-editor"), null)
      Future.unit
    }
  }

  test("a read-only editor accepts programmatic documents and becomes editable through setReadOnly") {
    withLibraries { libs =>
      val parent = host()
      val handle = CodeMirrorRuntime.createEditor(EditorConfig(parent, "x = 1", readOnly = true))
      val view = viewIn(libs, parent)

      def readOnly = view.state.readOnly.asInstanceOf[Boolean]

      def editable = parent.querySelector(".cm-content").getAttribute("contenteditable")

      assert(readOnly)
      assertEquals(editable, "false")
      handle.setDoc("x = 2")
      assertEquals(handle.getDoc(), "x = 2")
      handle.setReadOnly(false)
      assert(!readOnly)
      assertEquals(editable, "true")
      assertEquals(handle.getDoc(), "x = 2")
      handle.setReadOnly(true)
      assert(readOnly)
      handle.destroy()
      handle.setReadOnly(false)
      Future.unit
    }
  }

  test("Enter indents unfinished Python and Java functions without a complete syntax tree") {
    withLibraries { libs =>
      Seq((Python, "def draw():", "def draw():\n    "),
        (Java, "void draw() {", "void draw() {\n    \n}")).foreach { (language, source, expected) =>
        val parent = host()
        val handle = editor(parent, source, language)
        try {
          val view = viewIn(libs, parent)
          select(view, source.length, source.length)
          assert(press(libs, view, "Enter"))
          assertEquals(handle.getDoc(), expected)
          assertEquals(view.state.selection.main.anchor.asInstanceOf[Int], source.length + 5)
        } finally handle.destroy()
      }
      Future.unit
    }
  }

  test("a dot typed asks for the members with the editor's text and cursor; Enter writes the chosen one, Tab replaces the word after the cursor, both as IntelliJ") {
    withLibraries { libs =>

      /** An editor of `doc` offering `option`, with a dot typed after `box`, once the options are shown. */
      def completing(doc: String, option: CodeCompletion): Future[(CodeMirrorHandle, js.Dynamic, js.Array[(String, Int)])] = {
        val parent = host()
        val asked = js.Array[(String, Int)]()
        val handle = CodeMirrorRuntime.createEditor(EditorConfig(parent, doc, completions = Some { (text, offset) =>
          asked.push(text -> offset)
          Future.successful(Seq(option))
        }))
        val view = viewIn(libs, parent)
        view.dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = 3, insert = "."),
          selection = js.Dynamic.literal(anchor = 4), userEvent = "input.type"))
        val shown = Promise[Unit]()
        js.timers.setTimeout(400)(shown.success(()))
        shown.future.map(_ => (handle, view, asked))
      }

      def cursor(view: js.Dynamic) = view.state.selection.main.head.asInstanceOf[Int]

      completing("box", CodeCompletion("grow", CodeCompletion.Kind.Method, "()")).flatMap { (handle, view, asked) =>
        try {
          assertEquals(asked.toList, List("box." -> 4))
          assert(press(libs, view, "Enter"))
          assertEquals(handle.getDoc(), "box.grow()", "a method without parameters gets its parentheses")
          assertEquals(cursor(view), 10, "the cursor after them")
        } finally handle.destroy()
        completing("boxtail", CodeCompletion("resize", CodeCompletion.Kind.Method, "(int n)"))
      }.map { (handle, view, _) =>
        try {
          assert(press(libs, view, "Tab"))
          assertEquals(handle.getDoc(), "box.resize()", "Tab replaces the rest of the word")
          assertEquals(cursor(view), 11, "the cursor between the parentheses of a method with parameters")
        } finally handle.destroy()
      }
    }
  }

  test("Tab inserts four spaces at the cursor, indents selections and Shift-Tab outdents") {
    withLibraries { libs =>
      val parent = host()
      val handle = editor(parent, "a\nb")
      val view = viewIn(libs, parent)
      select(view, 1, 1)
      assert(press(libs, view, "Tab"))
      assertEquals(handle.getDoc(), "a    \nb")
      assertEquals(view.state.selection.main.head.asInstanceOf[Int], 5)
      select(view, 0, 7)
      assert(press(libs, view, "Tab"))
      assertEquals(handle.getDoc(), "    a    \n    b")
      assert(press(libs, view, "Tab", shift = true))
      assertEquals(handle.getDoc(), "a    \nb")
      handle.destroy()
      Future.unit
    }
  }

  test("Python indentation that Python rejects is repaired once the cursor leaves its line, its own line once the editor loses focus") {
    withLibraries { libs =>
      val parent = host()
      val changes = js.Array[String]()
      val handle = editor(parent, "for i in range(4):\n    forward(5)\nright(90)", changes = changes)
      val view = viewIn(libs, parent)
      handle.focus()
      select(view, 34, 34)
      edit(view, 34, 34, " ")
      assertEquals(handle.getDoc(), "for i in range(4):\n    forward(5)\n right(90)", "the line being typed stays as it is")
      select(view, 0, 0)
      assertEquals(handle.getDoc(), "for i in range(4):\n    forward(5)\nright(90)")
      edit(view, 0, 0, "  ")
      assertEquals(handle.getDoc(), "  for i in range(4):\n    forward(5)\nright(90)")
      view.contentDOM.blur()
      val repaired = Promise[Unit]()
      js.timers.setTimeout(20)(repaired.success(()))
      repaired.future.map { _ =>
        assertEquals(handle.getDoc(), "for i in range(4):\n    forward(5)\nright(90)")
        assertEquals(changes.toList.last, handle.getDoc())
        handle.destroy()
      }
    }
  }

  test("line numbers start at the configured line and later changes are not undoable") {
    withLibraries { libs =>
      val parent = host()
      val handle = editor(parent, "a\nb\nc", firstLine = 5)
      val view = viewIn(libs, parent)
      tick().flatMap { _ =>
        assertEquals(lineNumbers(parent), List("5", "6", "7"))
        handle.setFirstLineNumber(10)
        tick()
      }.flatMap { _ =>
        assertEquals(lineNumbers(parent), List("10", "11", "12"))
        assert(!CodeMirrorSuite.undo(libs, view), "line numbering is not an undoable edit")
        handle.setFirstLineNumber(0)
        tick()
      }.map { _ =>
        assertEquals(lineNumbers(parent), List("1", "2", "3"))
        handle.destroy()
      }
    }
  }

  test("line notes of severity info share a neutral information sign; other notes the warning sign; each kind its column") {
    withLibraries { libs =>
      val parent = host()
      val handle = editor(parent, "a = [1]\nb = a[0]\nc = 2")

      def signs(selector: String) = parent.querySelectorAll(selector).toList

      handle.setLineNotes(js.Array[js.Object](
        js.Dynamic.literal(line = 1, message = "new list", severity = "info", icon = "info.svg"),
        js.Dynamic.literal(line = 2, message = "rewritten", severity = "warning"),
        js.Dynamic.literal(line = 2, message = "list item (get)", severity = "info", icon = "info.svg"),
        js.Dynamic.literal(line = 2, message = "print", severity = "info", icon = "info.svg")))
      tick().flatMap { _ =>
        assertEquals(signs(".cm-edusquirrel-line-info").map(_.getAttribute("data-info")), List("new list", "list item (get)\n\nprint"))
        assertEquals(signs(".cm-edusquirrel-line-note").map(_.getAttribute("data-warning")), List("rewritten"),
          "information alone shows no warning sign")
        assertEquals(signs(".cm-edusquirrel-line-marker").map(_.children.toList.map(_.getAttribute("class"))), List(
          List("cm-edusquirrel-line-slot", "cm-edusquirrel-line-sign cm-edusquirrel-line-info"),
          List("cm-edusquirrel-line-sign cm-edusquirrel-line-note", "cm-edusquirrel-line-sign cm-edusquirrel-line-info")),
          "a lone information sign stands in the information column, after the warning column")
        handle.setLineNotes(js.Array[js.Object](
          js.Dynamic.literal(line = 1, message = "rewritten", severity = "warning"),
          js.Dynamic.literal(line = 1, message = "unknown name", severity = "error")))
        tick()
      }.map { _ =>
        assertEquals(signs(".cm-edusquirrel-line-error").map(sign => sign.getAttribute("data-error") -> sign.getAttribute("data-warning")), List("unknown name" -> "rewritten"),
          "a line with an error and a warning has one sign, the error's")
        assertEquals(signs(".cm-edusquirrel-line-note").length, 0)
        // A line written above: until the next notes they stay at the text of their line, the second now.
        viewIn(libs, parent).dispatch(js.Dynamic.literal(changes = js.Dynamic.literal(from = 0, insert = "\n")))
        handle.setRunFlags(js.Array[js.Object](js.Dynamic.literal(line = 2, title = "run", label = "run", icon = "flag.svg")))
        tick()
      }.map { _ =>
        assertEquals(signs(".cm-edusquirrel-line-marker").map(_.querySelectorAll(".cm-edusquirrel-run-flag, .cm-edusquirrel-line-error").length), List(2))
        handle.destroy()
      }
    }
  }

  test("run flags are buttons on their line: disabled while they cannot run, a warned one marked, its warning in the line's sign") {
    withLibraries { _ =>
      val parent = host()
      val handle = editor(parent, "a\nb\nc")

      def flags = parent.querySelectorAll(".cm-edusquirrel-run-flag").toList

      def flag(line: Int, title: String, warning: String = "", disabled: Boolean = false) = js.Dynamic.literal(line = line,
        title = title, label = s"run $line", icon = "flag.svg", description = warning, warning = warning, disabled = disabled)

      handle.setRunFlags(js.Array[js.Object](flag(1, "run"), flag(3, "cannot run", disabled = true)))
      tick().flatMap { _ =>
        assertEquals(flags.map(flag => (flag.getAttribute("data-line"), flag.getAttribute("title"), flag.hasAttribute("disabled"))),
          List(("1", "run", false), ("3", "cannot run", true)))
        assertEquals(parent.querySelectorAll(".cm-edusquirrel-line-note").length, 0, "no flag warns")
        handle.setRunFlags(js.Array[js.Object](flag(2, "run", warning = "commits x op= y")))
        tick()
      }.map { _ =>
        assertEquals(flags.map(flag => (flag.getAttribute("data-line"), flag.classList.contains("cm-edusquirrel-run-flag--warning"),
          flag.getAttribute("aria-description"))), List(("2", true, "commits x op= y")), "the latest flags replace the earlier ones")
        assertEquals(parent.querySelectorAll(".cm-edusquirrel-line-note").toList.map(_.getAttribute("data-warning")), List("commits x op= y"))
        handle.destroy()
      }
    }
  }

  test("diagnostics decorate the document until replaced, cleared or a new document is set") {
    withLibraries { libs =>
      val parent = host()
      val handle = editor(parent, "x = y\nprint(x)")

      def count(selector: String) = parent.querySelectorAll(selector).length

      val diagnostic = js.Array[js.Object](js.Dynamic.literal(line = 1, fromCh = 4, toCh = 5, severity = "error", message = "y?"))
      handle.setDiagnostics(diagnostic)
      assertEquals(count(".cm-edusquirrel-diagnostic-error"), 1)
      assertEquals(parent.querySelector(".cm-edusquirrel-diagnostic-mark").textContent, "y")
      assertEquals(parent.querySelector(".cm-edusquirrel-diagnostic-mark").getAttribute("title"), "y?")
      handle.setDiagnostics(null)
      assertEquals(count(".cm-edusquirrel-diagnostic"), 0)
      handle.setDiagnostics(diagnostic)
      handle.setDiagnostics(js.undefined.asInstanceOf[js.Array[js.Object]])
      assertEquals(count(".cm-edusquirrel-diagnostic"), 0)
      handle.setDiagnostics(diagnostic)
      handle.setDoc("z = 1")
      assertEquals(count(".cm-edusquirrel-diagnostic"), 0, "a replaced document drops stale diagnostics")
      handle.destroy()
      Future.unit
    }
  }

  test("style and class changes on the host request a re-measure until the editor is destroyed") {
    withLibraries { libs =>
      val parent = host()
      val handle = editor(parent)
      val view = viewIn(libs, parent)
      val measures = Var(0)
      val original = view.requestMeasure
      view.requestMeasure = (() => {
        measures.update(_ + 1);
        original.call(view)
      }): js.Function0[Unit]
      parent.setAttribute("style", "font-size: 20px")
      tick().flatMap { _ =>
        assert(measures.now() >= 1)
        val before = measures.now()
        handle.destroy()
        parent.setAttribute("class", "large")
        tick().map(_ => assertEquals(measures.now(), before))
      }
    }
  }

  test("a theme change keeps the editor, its text, selection and undo history") {
    withLibraries { libs =>
      val themed = host()
      themed.setAttribute("data-editor-theme", "light")
      val parent = themed.appendChild(dom.document.createElement("div")).asInstanceOf[dom.Element]
      val handle = editor(parent, "class A {}", Java)
      val view = viewIn(libs, parent)

      def dark: Boolean = view.state.facet(libs.EditorView.darkTheme).asInstanceOf[Boolean]

      edit(view, 0, 0, "// edited\n")
      select(view, 5, 5)
      assert(!dark)
      themed.setAttribute("data-editor-theme", "dark")
      tick().flatMap { _ =>
        assert(dark, "the editor follows the theme")
        themed.setAttribute("data-editor-theme", "light")
        tick()
      }.map { _ =>
        assert(!dark)
        assert(viewIn(libs, parent) eq view, "a theme change does not rebuild the editor")
        assertEquals(handle.getDoc(), "// edited\nclass A {}")
        assertEquals(view.state.selection.main.anchor.asInstanceOf[Int], 5)
        assert(CodeMirrorSuite.undo(libs, view), "the edit before the theme changes can be undone")
        assertEquals(handle.getDoc(), "class A {}")
        handle.destroy()
      }
    }
  }

  test("languages select their parser; a language without a CodeMirror mode is plain text") {
    withLibraries { libs =>
      def tree(language: ProgrammingLanguage, doc: String): String = {
        val parent = host()
        val handle = editor(parent, doc, language)
        val view = viewIn(libs, parent)
        val names = js.Array[String]()
        libs.syntaxTree(view.state).iterate(js.Dynamic.literal(enter = ((node: js.Dynamic) => {
          names.push(node.name.asInstanceOf[String]);
          ()
        }): js.Function1[js.Dynamic, Unit]))
        handle.destroy()
        names.mkString(",")
      }

      assertEquals(tree(SQL, "SELECT 1"), "Script,Statement,Keyword,Number")
      assert(tree(Cpp, "int x;").startsWith("Program"))
      assertEquals(tree(C, "int x;"), tree(ArduinoC, "int x;"))
      assert(tree(Python, "x = 1").contains("AssignStatement"))
      assert(!tree(Rust, "x = 1").contains("AssignStatement"), tree(Rust, "x = 1"))
      Future.unit
    }
  }

  test("Java editors preserve mixed line endings across edits, undo and programmatic documents") {
    withLibraries { libs =>
      capturingWarnings { warnings =>
        val parent = host()
        val changes = js.Array[String]()
        val source = "class A {\r\n  int x;\n}\r\n"
        val handle = editor(parent, source, Java, changes)
        val discarded = editor(host(), "class B {}", Java)
        discarded.destroy()
        val view = viewIn(libs, parent)
        assertEquals(handle.getDoc(), source)
        assertEquals(view.state.doc.toString().asInstanceOf[String], "class A {\n  int x;\n}\n")
        edit(view, 16, 17, "x")
        assertEquals(changes.length, 0, "replacing text by identical text is not a change")
        edit(view, 19, 19, "  int y;\n")
        assertEquals(changes.toList, List("class A {\r\n  int x;\n  int y;\r\n}\r\n"))
        assert(CodeMirrorSuite.undo(libs, view))
        assertEquals(changes.toList.last, source)
        handle.setDoc("a\nb\r\n\tc")
        assertEquals(handle.getDoc(), "a\nb\r\n\tc")
        handle.setDoc("a\nb\r\n\tc")
        assert(!CodeMirrorSuite.undo(libs, view), "programmatic documents start a new history")
        edit(view, 1, 1, "!")
        assertEquals(changes.toList.last, "a!\nb\r\n\tc")
        assertEquals(changes.length, 3)
        tick().map { _ =>
          assertEquals(warnings.toList, Nil, "Java syntax comes with the bundle")
          assertEquals(topNode(libs, view), "Program")
          handle.destroy()
        }
      }
    }
  }

  test("the JavaScript facade applies defaults and decodes asynchronous flowcharts") {
    withLibraries { libs =>
      val facade = CodeMirrorRuntime.facade.asInstanceOf[js.Dynamic]
      val minimal = host()
      val plain = facade.createEditor(js.Dynamic.literal(parent = minimal)).asInstanceOf[CodeMirrorHandle]
      val nulls = host()
      val defaults = facade.createEditor(js.Dynamic.literal(parent = nulls, doc = null, language = null,
        onDocChange = null, firstLineNumber = -3, flowchart = null)).asInstanceOf[CodeMirrorHandle]
      edit(viewIn(libs, minimal), 0, 0, "x")
      assertEquals(plain.getDoc(), "x")
      assertEquals(defaults.getDoc(), "")
      assertEquals(topNode(libs, viewIn(libs, nulls)), "Script")
      val chart = Flowchart(24, Map(1 -> FlowchartRow(List(FlowchartSlice("data:image/svg+xml,a", 24, 40, 0, 20)), "Start")))
      val sources = js.Array[String]()
      val changes = js.Array[String]()
      val charted = host()
      val analysis: js.Function1[String, js.Promise[js.Any]] = source => {
        sources.push(source)
        js.Promise.resolve[js.Any](js.JSON.parse(upickle.default.write(chart)))
      }
      val handle = facade.createEditor(js.Dynamic.literal(parent = charted, doc = "x = 1", language = "python",
        onDocChange = ((value: String) => {
          changes.push(value);
          ()
        }): js.Function1[String, Unit], firstLineNumber = 3,
        flowchart = analysis)).asInstanceOf[CodeMirrorHandle]
      pollUntil(charted.querySelector(".cm-flowchart-row[title='Start']") != null).map { _ =>
        assertEquals(sources.toList, List("x = 1"))
        assertEquals(lineNumbers(charted).head, "3")
        edit(viewIn(libs, charted), 5, 5, "\n")
        assertEquals(changes.toList, List("x = 1\n"))
        List(plain, defaults, handle).foreach(_.destroy())
      }
    }
  }
  test("a document set from outside changes only what differs, so the cursor keeps its place in text that stays") {
    withLibraries { libs =>
      Seq(Python, Java).foreach { language =>
        val parent = host()
        val handle = editor(parent, "a=1\nb=2", language)
        val view = viewIn(libs, parent)
        select(view, 7, 7)
        handle.setDoc("a = 1\nb=2")
        assertEquals(handle.getDoc(), "a = 1\nb=2", language.name)
        assertEquals(view.state.selection.main.head.asInstanceOf[Int], 9, s"$language: the cursor stays at the end of b=2")
        handle.destroy()
      }
      Future.unit
    }
  }
}
