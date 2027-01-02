package it.evadid.homepage.webElements.download

import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic.CheckedDrawing
import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, English, EvaLanguage, German, HumanLanguage, Java, ProgrammingLanguage, Python, Rust, SnapLanguage}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import com.raquo.laminar.api.L.{Signal, Val, Var}
import it.evadid.vm.conversion.{Consequence, LanguageProfile, ProgramDownload, ProgrammingStateConverter}
import it.evadid.vm.conversion.project.ProgrammingProjectFormat
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured}
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.core.util.io.DownloadTo
import org.scalajs.dom

import scala.scalajs.js
import it.evadid.core.datastructures.language.AppLanguage
import java.time.{LocalDateTime, ZoneOffset}
import java.nio.charset.StandardCharsets
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.core.util.time.{InfoUtil, LocalZone}
import it.evadid.homepage.webElements.InteractionEditorTexts

class ProjectDownloadSpec extends EditorDomSuite {
  private final class Recorder extends DownloadTo {
    val calls = com.raquo.airstream.state.Var(Vector.empty[(String, String, Array[Byte])])

    def saved: Vector[(String, String, Int)] = calls.now().map((name, mime, bytes) => (name, mime, bytes.length))

    override def downloadFile(fileName: String, bytes: Array[Byte], mimeType: String): Unit = calls.update(_ :+ ((fileName, mimeType, bytes)))
  }

  /** Each entry of a stored ZIP, read through its central directory: its header fields (checked against its local
    * header), then its text.
    */
  private def zipEntries(bytes: Array[Byte]): String = {
    def u16(at: Int) = (bytes(at) & 0xFF) | ((bytes(at + 1) & 0xFF) << 8)

    def u32(at: Int) = u16(at).toLong | (u16(at + 2).toLong << 16)

    val end = bytes.length - 22
    assertEquals(u32(end), 0x06054b50L, "end of central directory")
    val count = u16(end + 10)
    (0 until count).foldLeft((u32(end + 16).toInt, Vector.empty[String])) { case ((at, listed), _) =>
      assertEquals(u32(at), 0x02014b50L, "central header")
      val nameLength = u16(at + 28)
      val name = new String(bytes.slice(at + 46, at + 46 + nameLength), StandardCharsets.UTF_8)
      val local = u32(at + 42).toInt
      assertEquals((u32(local), (4 until 26).map(offset => bytes(local + offset)).toSeq),
        (0x04034b50L, (6 until 28).map(offset => bytes(at + offset)).toSeq), s"local header of $name")
      val size = u32(at + 24).toInt
      val start = local + 30 + u16(local + 26) + u16(local + 28)
      val header = f"-- $name made-by=${u16(at + 4)} needed=${u16(at + 6)} flags=${u16(at + 8)}%04x method=${u16(at + 10)} " +
        f"time=${u16(at + 12)}%04x date=${u16(at + 14)}%04x crc=${u32(at + 16)}%08x sizes=${u32(at + 20)}/$size " +
        f"extra=${u16(at + 30)} comment=${u16(at + 32)} external=${u32(at + 38)}%x"
      (at + 46 + nameLength + u16(at + 30) + u16(at + 32),
        listed :+ s"$header\n${new String(bytes.slice(start, start + size), StandardCharsets.UTF_8)}")
    }._2.mkString(s"entries=$count bytes=${bytes.length}\n", "\n", "")
  }

  private val referenceFile = "modules/client/src/test/resources/project-downloads/downloads.txt"
  private val fs = js.Dynamic.global.require("fs")

  /** Every language's download of a fixed program at a fixed local time: what is saved, compared with the reference
    * file. Rewrite it with `UPDATE_PROJECT_DOWNLOADS=1 sbt "client/testOnly *ProjectDownloadSpec"` only for an intended
    * change of the downloaded projects.
    */
  test("downloads keep their names, MIME types, entries and contents") {
    val time = LocalZone.instantOf(LocalDateTime.of(2026, 11, 27, 13, 5, 9))
    val title = InfoUtil.downloadName("Turtle Quadrat", time)
    val libraries = KnownDependencies.libraries
    val turtle = ProgrammingState.fromRaw(
      """package workbook;
        |import java.util.List;
        |import java.util.ArrayList;
        |
        |// Draws a square.
        |public class Main {
        |    public static void main(String[] args) {
        |        List<Integer> sides = new ArrayList<>();
        |        for (int i = 0; i < 4; i++) {
        |            Turtle.forward(100);
        |            Turtle.right(90);
        |            sides.add(i);
        |        }
        |        Turtle.fd(Helper.twice(5));
        |    }
        |}
        |
        |/* Doubles numbers. */
        |class Helper {
        |    static int twice(int x) { return 2 * x; }
        |}""".stripMargin, Java, libraries)
    val python = ProgrammingState.fromRaw("import turtle\n\nfor i in range(4):\n    turtle.forward(100)\n    turtle.left(90)\n", Python, libraries)
    val recorder = Recorder()
    Seq(turtle -> Java, python -> Python, ProgrammingStateSnapStructured.mini -> SnapLanguage, python.toBeExpression -> AppLanguage.EvaLanguage)
      .foreach((state, language) => assert(ProjectDownload.download(state, language, title, recorder, () => time).isRight, language))
    val listing = recorder.calls.now().map { (name, mime, bytes) =>
      s"== $name $mime\n" + (if mime == "application/zip" then zipEntries(bytes) else new String(bytes, StandardCharsets.UTF_8))
    }.mkString("", "\n", "\n")
    if js.Dynamic.global.process.env.UPDATE_PROJECT_DOWNLOADS.asInstanceOf[js.UndefOr[String]].contains("1") then
      fs.writeFileSync(referenceFile, listing)
    assertEquals(listing, fs.readFileSync(referenceFile, "utf8").asInstanceOf[String])
  }
  private val program = ProgrammingState.fromRaw("public class Main {\n    public static void main(String[] args) {\n        System.out.println(Web.fetchText(\"https://example.org\"));\n    }\n}", Java,
    Set(KnownDependencies.fetchText))

  test("a Java program is saved as a BlueJ project folder named after the project") {
    val recorder = Recorder()
    val result = ProjectDownload.download(program, Java, "Tauschen üben", recorder,
      () => LocalDateTime.of(2026, 11, 20, 8, 0).toInstant(ZoneOffset.UTC))
    assertEquals(result, Right("Tauschen_ueben.zip"))
    assertEquals(recorder.saved.map(entry => (entry._1, entry._2)), Vector(("Tauschen_ueben.zip", "application/zip")))
    ProgrammingStateConverter.readProject(recorder.calls.now().head._3, ProgrammingProjectFormat.BlueJ("Tauschen üben"))
      .map(read => assertEquals(read.map(_.modules.map(_.id.name)), Right(Vector("Main.java", "Web.java")), "the saved project reads back as its classes"))
  }

  test("a Snap project is saved as its XML file") {
    val recorder = Recorder()
    assertEquals(ProjectDownload.download(ProgrammingStateSnapStructured.mini, SnapLanguage, "Hallo Welt", downloader = recorder), Right("Hallo_Welt.xml"))
    assertEquals(recorder.saved.map(entry => (entry._1, entry._2)), Vector(("Hallo_Welt.xml", "application/xml")))
  }

  /** The buttons of `languages` for `state`, as a programming exercise's line offers them. */
  private def buttons(state: Signal[ProgrammingState], languages: Seq[ProgrammingLanguage], recorder: Recorder, messages: Signal[MessageText => String]) =
    ProjectDownloadButton.perLanguage(state, languages, _ => Val(Availability.Available), Val("Download"), Val("as _"), messages, "brick-task",
      downloader = recorder, now = () => LocalZone.instantOf(LocalDateTime.of(2026, 11, 27, 13, 5, 9)))

  private def button(language: ProgrammingLanguage) =
    dom.document.querySelector(s"button[aria-label='as ${LanguageProfile.displayName(language)}']").asInstanceOf[dom.html.Button]

  test("each language's button saves the program converted to it, named after the time and the exercise id") {
    val recorder = Recorder()
    val close = mount(buttons(Val(ProgrammingState.fromRaw("print(1)\n", Python)), Seq(Python, SnapLanguage, EvaLanguage), recorder, InteractionEditorTexts.messages))
    try {
      Seq(Python, SnapLanguage, EvaLanguage).foreach(button(_).click())
      assertEquals(recorder.saved.map(file => (file._1, file._2)).tail, Vector("2026-11-27_13-05-09_brick-task.xml" -> "application/xml",
        "2026-11-27_13-05-09_brick-task.evacode" -> "application/json"))
      assertEquals(recorder.saved.head._1, "2026-11-27_13-05-09_brick-task.py")
    } finally close()
  }

  test("a program that cannot be converted to a language is not saved in it, for the reason its conversion is blocked") {
    val recorder = Recorder()
    val languages = Seq(Python, Java, SnapLanguage, EvaLanguage, ArduinoC)
    Seq("class B(Elsewhere):\n    pass\n" -> Python, "xs = [x * x for x in range(5)]\nprint(xs)\n" -> Python,
      "for i in range(3)\n    print(i)\n" -> Python, "class B extends Elsewhere { }" -> Java,
      "int *p;\nvoid setup() {\n  p = 0;\n}\n\nvoid loop() {\n}\n" -> ArduinoC).foreach { (text, own) =>
      val state = ProgrammingState.fromRaw(text, own)
      val analysis = ProgrammingStateConverter.conversionAnalysis(state, languages)
      languages.filter(_ != own).foreach(language => (analysis.targets(language), ProjectDownload.download(state, language, "x", recorder)) match {
        case (Consequence.Blocked(errors), Left(reason)) => assert(errors.exists(_.message == reason), s"$text in $language: $reason, not one of $errors")
        case other => fail(s"$text in $language: $other")
      })
    }
    assertEquals(recorder.saved, Vector.empty)
  }

  test("in its own language a program with a syntax error is not saved, one that only has no shared form is saved as written") {
    val recorder = Recorder()

    def saved(text: String, language: ProgrammingLanguage) = {
      val state = ProgrammingState.fromRaw(text, language)
      val errors = ProgramDownload.consequence(state, language, ProgrammingStateConverter.conversionAnalysis(state, Seq(language), normalize = true)) match {
        case Some(Consequence.Blocked(found)) => found
        case _ => Vector.empty
      }
      val result = ProjectDownload.download(state, language, "x", recorder)
      assertEquals(result.left.toOption, errors.headOption.map(_.message), s"$text: the analysis tells beforehand what the download does")
      result.isRight
    }

    Seq("for i in range(3)\n    print(i)\n" -> Python, "x = (1\nprint(x)\n" -> Python, "x = \"\"\"offen\nprint(x)\n" -> Python, "print('a\n" -> Python,
      "class Main {\n  static void main(String[] args) {\n    int y = = 3;\n  }\n}" -> Java,
      "class Main {\n  static void main(String[] args) {\n    int y = 3;\n  }\n" -> Java,
      "class Main {\n  static void main(String[] args) {\n    /* offen\n  }\n}" -> Java, "}}}" -> Java,
      "void setup() {\n  int x = = 1;\n}\n\nvoid loop() {\n}\n" -> ArduinoC)
      .foreach((text, language) => assert(!saved(text, language), text))
    assertEquals(recorder.saved, Vector.empty)
    Seq("class A:\n    pass\n\n\nclass B(A):\n    pass\n" -> Python, "xs = [x * x for x in range(5)]\nprint(xs)\n" -> Python,
      "try:\n    print(1)\nexcept ValueError:\n    pass\n" -> Python, "with open('a') as f:\n    print(f.read())\n" -> Python,
      "@staticmethod\ndef f(*args, **kw):\n    yield from args\n" -> Python, "a, *b = 1, 2, 3\nprint(f'{a}', b[::2], not a, a if b else 0)\n" -> Python,
      "def f(x):\n    global y\n    y = lambda: x\n    assert x, 'n'\n    del x\n" -> Python, "match 1:\n    case 1:\n        print(1)\n" -> Python,
      "async def f():\n    await g()\n" -> Python, "if (n := 3) > 2: print(n)\n" -> Python, "for i, x in enumerate([1]):\n    print(i, x)\nelse:\n    pass\n" -> Python,
      "class A { }\nclass B extends A { }" -> Java, "interface I { int f(); }\nenum E { A, B }\nclass M<T> { Runnable r = () -> { }; }" -> Java,
      "int *p;\nvoid setup() {\n  p = 0;\n}\n\nvoid loop() {\n}\n" -> ArduinoC)
      .foreach((text, language) => assert(saved(text, language), text))
  }

  test("the buttons show why nothing was saved, in the page's language, until the program changes") {
    val recorder = Recorder()
    val human = Var[HumanLanguage](German)
    val state = Var[ProgrammingState](ProgrammingState.fromRaw("x = = 3\n", Python))
    val close = mount(buttons(state.signal, Seq(Java), recorder, human.signal.map(InteractionEditorTexts.messagesIn)))
    try {
      val alert = dom.document.querySelector(".project-downloads [role=alert]").asInstanceOf[dom.html.Element]
      assert(alert.hasAttribute("hidden"))
      button(Java).click()
      assertEquals(recorder.saved, Vector.empty)
      assertEquals((alert.hasAttribute("hidden"), alert.textContent), (false, "Dieser Code kann nicht gelesen werden.: x = = 3"))
      human.set(English)
      assertEquals(alert.textContent, "This code cannot be read.: x = = 3")
      state.set(ProgrammingState.fromRaw("print(1)\n", Python))
      assert(alert.hasAttribute("hidden"), "a changed program clears the reason")
    } finally close()
  }

  test("the drawing of a program is saved as an image or embroidery file while the program draws something") {
    val recorder = Recorder()
    val drawn = Var(Option.empty[CheckedDrawing])
    val close = mount(ProjectDownloadButton.perLanguage(Val(program), Seq(Java), _ => Val(Availability.Available), Val("Download"), Val("as _"),
      InteractionEditorTexts.messages, "square", drawn.signal, recorder, () => LocalZone.instantOf(LocalDateTime.of(2026, 11, 27, 13, 5, 9))))

    def button(format: String) = Option(dom.document.querySelector(s"button[aria-label='as $format']").asInstanceOf[dom.html.Button])

    assertEquals(button("DST"), None)
    drawn.set(TurtleGradingLogic.checked(TurtleGraphic(Seq(TurtleCommand.Forward(50.0)))).toOption)
    Seq("SVG", "DST").foreach(format => button(format).getOrElse(fail(format)).click())
    pollUntil(recorder.saved.size == 2, recorder.saved.toString).map { _ =>
      assertEquals(recorder.saved.map(file => (file._1, file._2)).toSet, Set(("2026-11-27_13-05-09_square.svg", "image/svg+xml"),
        ("2026-11-27_13-05-09_square.dst", "application/octet-stream")))
    }.andThen(_ => close())
  }

  test("nothing is saved for a language without a project format") {
    val recorder = Recorder()
    val reason = ProjectDownload.download(program, Rust, "x", downloader = recorder).swap.toOption.get
    assertEquals(InteractionEditorTexts.messagesIn(German)(reason), "Rust-Projekte können nicht heruntergeladen werden.")
    assertEquals(InteractionEditorTexts.messagesIn(English)(reason), "Downloading Rust projects is not supported.")
    assertEquals(recorder.saved, Vector.empty)
  }

  test("the browser download clicks a temporary download link for a blob and removes it") {
    val clicked = js.Array[String]()
    val listener: js.Function1[dom.Event, Unit] = event => {
      val link = event.target.asInstanceOf[dom.HTMLAnchorElement]
      clicked.push(s"${link.getAttribute("download")}|${link.href.take(5)}")
      event.preventDefault()
    }
    dom.document.addEventListener("click", listener, useCapture = true)
    try {
      ProjectDownload.download(ProgrammingState.fromRaw("print(1)\n", Python), Python, "Hallo Welt")
      assertEquals(clicked.toSeq, Seq("Hallo_Welt.py|blob:"), "a single-file project is saved as that file")
      assertEquals(dom.document.querySelectorAll("a[download]").length, 0, "the link is removed again")
    } finally dom.document.removeEventListener("click", listener, useCapture = true)
  }
}
