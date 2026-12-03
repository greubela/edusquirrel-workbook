package it.evadid.vm.projectexport

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.util.InfoUtil

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage, Rust}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateInternalRepresentation}
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

class ProjectExportSpec extends FunSuite {
  /** Reads an archive back through its central directory, checking every local header against it. */
  private def unzip(bytes: Array[Byte]): Seq[(String, String)] = {
    def u16(at: Int) = (bytes(at) & 0xFF) | ((bytes(at + 1) & 0xFF) << 8)
    def u32(at: Int) = u16(at) | (u16(at + 2) << 16)
    val end = bytes.length - 22
    assertEquals(u32(end), 0x06054b50, "end of central directory")
    val count = u16(end + 10)
    assertEquals(u16(end + 8), count)
    val directoryOffset = u32(end + 16)
    assertEquals(directoryOffset + u32(end + 12), end, "directory ends where the end record starts")
    (0 until count).foldLeft((directoryOffset, Vector.empty[(String, String)])) { case ((at, files), _) =>
      assertEquals(u32(at), 0x02014b50, "central header")
      assertEquals(u16(at + 8) & 0x0800, 0x0800, "UTF-8 names")
      val (crc, size, nameLength, local) = (u32(at + 16), u32(at + 24), u16(at + 28), u32(at + 42))
      val name = new String(bytes.slice(at + 46, at + 46 + nameLength), UTF_8)
      assertEquals(u32(local), 0x04034b50, s"local header of $name")
      assertEquals((u32(local + 14), u32(local + 22), u16(local + 26)), (crc, size, nameLength), name)
      val dataStart = local + 30 + nameLength
      val data = bytes.slice(dataStart, dataStart + size)
      assertEquals(ZipArchive.crc32(data), crc, s"checksum of $name")
      (at + 46 + nameLength, files :+ (name -> new String(data, UTF_8)))
    }._2
  }

  test("CRC-32 matches the standard check value and archives read back entry by entry") {
    assertEquals(ZipArchive.crc32("123456789".getBytes(UTF_8)), 0xCBF43926)
    assertEquals(ZipArchive.crc32(Array.emptyByteArray), 0)
    val archive = ZipArchive.write(Seq(ZipArchive.Entry("p/", Array.emptyByteArray), ZipArchive.Entry("p/Grüße.txt", "äöü\n".getBytes(UTF_8))))
    assertEquals(unzip(archive), Seq("p/" -> "", "p/Grüße.txt" -> "äöü\n"))
    intercept[IllegalArgumentException](ZipArchive.write(Seq(ZipArchive.Entry("a", Array(1)), ZipArchive.Entry("a", Array(2)))))
    intercept[IllegalArgumentException](ZipArchive.Entry("../escape", Array.emptyByteArray))
    intercept[IllegalArgumentException](ZipArchive.Entry("/absolute", Array.emptyByteArray))
  }

  test("archives store the modification time and are reproducible") {
    val entries = Seq(ZipArchive.Entry("a.txt", "a".getBytes(UTF_8)))
    val time = it.evadid.core.util.LocalZone.instantOf(java.time.LocalDateTime.of(2026, 11, 20, 13, 45, 30))
    val bytes = ZipArchive.write(entries, time)
    def u16(at: Int) = (bytes(at) & 0xFF) | ((bytes(at + 1) & 0xFF) << 8)
    assertEquals(u16(10), (13 << 11) | (45 << 5) | 15)
    assertEquals(u16(12), ((2026 - 1980) << 9) | (11 << 5) | 20)
    assertEquals(ZipArchive.write(entries, time).toSeq, bytes.toSeq)
    val early = ZipArchive.write(entries, java.time.LocalDateTime.of(1970, 1, 1, 0, 0).toInstant(java.time.ZoneOffset.UTC))
    assertEquals((early(12) & 0xFF) | ((early(13) & 0xFF) << 8), (1 << 5) | 1, "dates before 1980 become 1980-01-01")
  }

  test("project folders are portable and the archive unpacks into one folder") {
    assertEquals(InfoUtil.fileNameSafe("Sudoku Löser (GdP1)"), "Sudoku_Loeser_GdP1")
    assertEquals(InfoUtil.fileNameSafe("  ?? "), "project")
    assertEquals(InfoUtil.fileNameSafe("Æble/../x"), "Aeble_x")
    val project = ExportedProject("demo", Seq(ProjectFile("src/A.java", "class A {}"), ProjectFile("README.TXT", "hi")))
    assertEquals(project.fileName, "demo.zip")
    assertEquals(unzip(project.zip()).map(_._1), Seq("demo/", "demo/src/", "demo/src/A.java", "demo/README.TXT"))
    intercept[IllegalArgumentException](ProjectFile("../A.java", ""))
    intercept[IllegalArgumentException](ExportedProject("a/b", Nil))
  }

  private val multiClass = ProgrammingState.fromRaw(
    """package workbook;
      |import java.util.List;
      |import java.util.ArrayList;
      |
      |public class Main {
      |    public static void main(String[] args) {
      |        List<Hund> hunde = new ArrayList<>();
      |        hunde.add(new Hund("Bello"));
      |    }
      |}
      |
      |// Ein Hund mit Namen.
      |class Hund {
      |    private final String name;
      |    Hund(String name) { this.name = name; }
      |}
      |""".stripMargin, Java, KnownDependencies.libraries)

  private def files(project: ExportedProject): Map[String, String] = project.files.map(file => file.path -> file.content).toMap

  test("every class gets its own file with all imports, without a package declaration") {
    val project = JavaProjectExport.blueJ(multiClass, "Hunde").toOption.get
    val byPath = files(project)
    assertEquals(project.folder, "Hunde")
    assertEquals(project.files.map(_.path).toSet, Set("Main.java", "Hund.java", "package.bluej", "README.TXT"))
    Seq("Main.java", "Hund.java").foreach { path =>
      assert(byPath(path).startsWith("import java.util.List;\nimport java.util.ArrayList;"), byPath(path))
      assert(!byPath(path).contains("package workbook"), path)
    }
    assert(byPath("Main.java").contains("public class Main {"))
    assert(byPath("Hund.java").contains("class Hund {"), byPath("Hund.java"))
    // A comment before a class is that class's: it is not lost.
    assert(byPath("Hund.java").contains("// Ein Hund mit Namen.\n\nclass Hund {"), byPath("Hund.java"))
    assert(!byPath("Main.java").contains("class Hund"), "classes are split, not repeated")
  }

  test("package.bluej lists every class as a target and README names the project") {
    val project = JavaProjectExport.blueJ(multiClass, "Hunde").toOption.get
    val bluej = files(project)("package.bluej")
    assert(bluej.startsWith("#BlueJ package file\n"))
    assert(bluej.contains("package.numTargets=2\n") && bluej.contains("project.charset=UTF-8"))
    assert(bluej.contains("target1.name=Main\ntarget1.type=ClassTarget") && bluej.contains("target2.name=Hund"), bluej)
    assertEquals(bluej.linesIterator.count(_.matches("""target\d+\.x=\d+""")), 2)
    assert(files(project)("README.TXT").contains("PROJECT TITLE: Hunde"))
    assert(!files(project)("README.TXT").contains("LIBRARIES"))
  }

  test("library classes are added for the libraries a program calls") {
    val program = ProgrammingStateInternalRepresentation.fromRaw("public class Main {\n    public static void main(String[] args) {\n" +
      "        System.out.println(Web.fetchText(\"https://example.org\"));\n    }\n}", Java, KnownDependencies.libraries)
    val exported = files(JavaProjectExport.blueJ(program, "s").toOption.get)
    assert(exported("Web.java").contains("class Web"), exported.keySet)
    assert(exported("README.TXT").contains("LIBRARIES:"), exported("README.TXT"))
    assert(!exported.contains("Turtle.java"))
  }

  test("the turtle class answers to the spellings the program uses, and user classes win over libraries") {
    val turtle = ProgrammingState.fromRaw("public class Main {\n    public static void main(String[] args) {\n        Turtle.forward(100);\n        Turtle.right(90);\n        Turtle.fd(5);\n    }\n}", Java, KnownDependencies.libraries)
    val library = files(JavaProjectExport.blueJ(turtle, "t").toOption.get)("Turtle.java")
    assert(library.contains("public static void right(double angle) {\n        turnRight(angle);"), library)
    assert(library.contains("public static void fd(double distance) {\n        forward(distance);"), library)
    assert(!library.contains("public static void left("), "only the spellings the program calls")
    val own = ProgrammingState.fromRaw("public class Main {\n    public static void main(String[] args) {\n        Web.fetchText(\"x\");\n    }\n}\n\nclass Web {\n    static String fetchText(String url) { return url; }\n}", Java, KnownDependencies.libraries)
    val exported = files(JavaProjectExport.blueJ(own, "own").toOption.get)
    assert(exported("Web.java").contains("return url;"), "the student's own class is kept")
    assertEquals(exported.keySet.count(_.endsWith(".java")), 2)
  }

  private val pythonSort = ProgrammingStateInternalRepresentation.fromRaw(
    "def sortiere(liste: list[int]):\n    n = len(liste)\n    for i in range(n):\n        for j in range(n - 1 - i):\n            if liste[j] > liste[j + 1]:\n" +
      "                gemerkt = liste[j]\n                liste[j] = liste[j + 1]\n                liste[j + 1] = gemerkt\n\nsortiere([3, 1])\n", Python, KnownDependencies.libraries)

  test("Python programs export as main.py, and convert to BlueJ projects") {
    val python = ProjectExport.forLanguage(pythonSort, Python, "Sortieren").toOption.get
    assertEquals(python.files.map(_.path), Seq("main.py"))
    val main = python.files.head.content
    assert(main.contains("def sortiere(liste: list[int]):") && main.contains("sortiere([3, 1])"), main)
    val java = files(ProjectExport.forLanguage(pythonSort, Java, "Sortieren").toOption.get)
    assert(java.contains("Main.java") && java("Main.java").contains("sortiere(List<"), java.keySet)
  }

  test("Snap exports the project XML, Eva the expression state; unfinished Java still exports; unsupported languages explain the problem") {
    val snap = ProjectExport.forLanguage(ProgrammingState.fromRaw("forward(10)\n", Python, KnownDependencies.libraries), SnapLanguage, "Zeichnung").toOption.get
    assertEquals(snap.files.map(_.path), Seq("Zeichnung.xml"))
    assert(snap.files.head.content.contains("<project"))
    val eva = ProjectExport.forLanguage(ProgrammingState.fromRaw("forward(10)\n", Python, KnownDependencies.libraries), EvaLanguage, "Zeichnung").toOption.get
    assertEquals(eva.files.map(_.path), Seq("Zeichnung.evacode"))
    assertEquals(ProgrammingState.serializer.deserialize(eva.files.head.content), ProgrammingState.fromRaw("forward(10)\n", Python, KnownDependencies.libraries).toBeExpression)
    assert(ProjectExport.forLanguage(pythonSort, Rust, "x").left.exists(_.contains("not supported")))
    // Unfinished code still exports, so the student can finish it in the IDE.
    val broken = JavaProjectExport.blueJ(ProgrammingState.fromRaw("public class Main { void broken( }", Java, KnownDependencies.libraries), "x")
    assert(broken.exists(project => files(project)("Main.java").contains("void broken(")), broken)
    assert(JavaProjectExport.blueJ(ProgrammingState.fromRaw("", Java, KnownDependencies.libraries), "x").exists(project => files(project).contains("Main.java")),
      "an empty program becomes an empty Main class")
  }
}
