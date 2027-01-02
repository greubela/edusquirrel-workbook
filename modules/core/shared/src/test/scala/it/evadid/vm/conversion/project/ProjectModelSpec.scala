package it.evadid.vm.conversion.project

import it.evadid.core.util.TestResults.orFail

import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import munit.FunSuite
import upickle.default.*
import java.util.UUID

class ProjectModelSpec extends FunSuite {
  private val python = ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source)
  private val archive = ProgrammingProjectFormat.Archive(ArchiveLayout.default)
  private val module = TextBasedProgramModule(ModuleIdPathBased("main.py"), python, "# deliberately incomplete\r\ndef (\n")

  test("every grammar and encoding has one unambiguous extension") {
    val formats = for kind <- SourceKind.values.toVector; encoding <- ModuleEncoding.values.toVector yield ModuleFormat(kind, encoding)
    assertEquals(formats.map(_.fileExtension).distinct.size, 14)
    formats.foreach(format => assertEquals(ModuleFormat.forFileName("folder/test." + format.fileExtension.toUpperCase), Some(format)))
    assertEquals(ModuleFormat.forFileName("folder.py/py"), None)
    assertEquals(ModuleFormat.forFileName("unknown.txt"), None)
    assertEquals(ProgrammingProjectFormat.forFileName("x.zip"), Some(archive))
    assertEquals(ModuleFormat.forFileName("x.jsh").map(_.kind), Some(SourceKind.JavaStatements))
    assertEquals(ModuleFormat.forFileName("blink.ino"), Some(ModuleFormat(SourceKind.ArduinoSketch, ModuleEncoding.Source)))
    assertEquals(ModuleFormat.forFileName("Main.scala"), Some(ModuleFormat(SourceKind.ScalaFile, ModuleEncoding.Source)))
    assertEquals(ModuleFormat.forFileName("x.evasnap"), Some(ModuleFormat(SourceKind.SnapProject, ModuleEncoding.Annotated)))
    assertEquals(ModuleFormat.forFileName("x.evacode"), Some(ModuleFormat(SourceKind.EvaExpression, ModuleEncoding.Source)))
    assertEquals(Seq(ProgrammingProjectFormat.SingleFile(python), archive, ProgrammingProjectFormat.BlueJ("x")).map(_.fileExtension), Seq("py", "zip", "zip"))
  }

  test("persisted names are explicit literals, not Scala enum names") {
    assertEquals(write(SourceKind.JavaCompilationUnit), "\"java-compilation-unit\"")
    assertEquals(write(SourceKind.EvaExpression), "\"eva-expression\"")
    assertEquals(write(ModuleEncoding.Annotated), "\"annotated\"")
    assertEquals(write(ModuleSplitting.OneModulePerClass), "\"one-module-per-class\"")
    intercept[Exception](read[SourceKind]("\"JavaCompilationUnit\""))
    intercept[Exception](read[ModuleEncoding]("\"future\""))
  }

  test("module ids are path or UUID based, written with explicit $type literals") {
    val path: ModuleId = ModuleIdPathBased("src/ø.py")
    val uuid: ModuleId = ModuleIdUuidBased(UUID.fromString("00000000-0000-4000-8000-000000000001"))
    assertEquals(write(path), """{"$type":"PathBased","path":"src/ø.py"}""")
    assertEquals(write(uuid), """{"$type":"UuidBased","uuid":"00000000-0000-4000-8000-000000000001"}""")
    assertEquals(read[ModuleId](write(path)), path)
    assertEquals(read[ModuleId](write(uuid)), uuid)
    intercept[Exception](read[ModuleId]("\"src/ø.py\""))
    intercept[Exception](read[ModuleId]("""{"$type":"PathBased","path":"../x.py"}"""))
    assertEquals(uuid.fileName(SourceKind.JavaCompilationUnit), "00000000-0000-4000-8000-000000000001.java")
    assertEquals(path.withKind(SourceKind.JavaCompilationUnit), ModuleIdPathBased("src/ø.java"))
    assertEquals(uuid.withKind(SourceKind.PythonModule), uuid)
    assert(!uuid.holdsUnusedCode)
  }

  test("a new module is named after what it defines, unique ignoring case, else by a UUID") {
    val taken = Vector(ModuleIdPathBased("Main.java"), ModuleIdPathBased("secondmain.java"))
    assertEquals(ModuleId.named(Some("Robot"), SourceKind.JavaCompilationUnit, taken), ModuleIdPathBased("Robot.java"))
    assertEquals(ModuleId.named(Some("SecondMain"), SourceKind.JavaCompilationUnit, taken), ModuleIdPathBased("SecondMain_2.java"))
    assertEquals(ModuleId.named(Some("Robot"), SourceKind.PythonModule, taken), ModuleIdPathBased("Robot.py"))
    assert(ModuleId.named(None, SourceKind.PythonModule, taken).isInstanceOf[ModuleIdUuidBased])
  }

  test("a module named after its class follows the class's rename; other paths stay unless Java's public class needs it") {
    import ModuleId.Renaming
    val javaKind = SourceKind.JavaCompilationUnit
    val others = Vector(ModuleIdPathBased("Main.java"), ModuleIdPathBased("src/Robot.java"))

    def renamed(id: ModuleId, from: String, to: String, kind: SourceKind = javaKind, public: Boolean = false) =
      ModuleId.renamed(id, from, to, kind, public, others :+ id)

    assertEquals(renamed(ModuleIdPathBased("src/Foo.java"), "Foo", "Bar"), Renaming.Renamed(ModuleIdPathBased("src/Bar.java")))
    assertEquals(renamed(ModuleIdPathBased("Foo.py"), "Foo", "Bar", SourceKind.PythonModule), Renaming.Renamed(ModuleIdPathBased("Bar.py")))
    assertEquals(renamed(ModuleIdUuidBased(UUID.randomUUID()), "Foo", "Bar"), Renaming.Renamed(ModuleIdPathBased("Bar.java")))
    assertEquals(renamed(ModuleIdPathBased("drawing.java"), "Foo", "Bar"), Renaming.Kept)
    assertEquals(renamed(ModuleIdPathBased("helpers.py"), "Foo", "Bar", SourceKind.PythonModule, public = true), Renaming.Kept)
    assertEquals(renamed(ModuleIdPathBased("drawing.java"), "Foo", "Bar", public = true), Renaming.Renamed(ModuleIdPathBased("Bar.java")))
    assertEquals(renamed(ModuleIdPathBased("Foo.java"), "Foo", "main"), Renaming.Clashing("main.java"))
    assertEquals(renamed(ModuleIdPathBased("src/Foo.java"), "Foo", "robot"), Renaming.Clashing("src/robot.java"))
  }

  test("an archive writes a module without a path under its UUID with its extension") {
    val id = ModuleIdUuidBased(UUID.fromString("00000000-0000-4000-8000-000000000002"))
    val raw = RawProgram.of(module, Vector(TextBasedProgramModule(id, python, "print(2)\n")))
    val bytes = ProjectCodec.writeProject(raw, archive, ProjectCodec.fixedTime)
    val read = ZipArchive.entries(bytes, ZipArchive.Limits.Projects).orFail.map(_.path)
    assert(read.contains("00000000-0000-4000-8000-000000000002.py"), read)
  }

  test("class overrides keep canonical entity identities through serialization") {
    val name = BeEntityName.fromCodeString("Turtle")
    val layout = ArchiveLayout.default.copy(classOverrides = Map(name -> python))
    assertEquals(read[ArchiveLayout](write(layout)), layout)
    assertEquals(read[ArchiveLayout](write(layout)).classOverrides(name), python)
  }

  test("raw edits and merges preserve order, identity, all metadata and libraries") {
    val second = TextBasedProgramModule(ModuleIdPathBased("Drawing.java"), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), "class Drawing {}")
    val raw = RawProgram.of(module, dependencies = Set(KnownDependencies.turtle))
    val changed = module.copy(text = "print(2)\n")
    assertEquals(raw.withModule(changed).modules, Vector(changed))
    assertEquals(raw.withModule(second).modules, Vector(module, second))
    assertEquals(raw.merge(RawProgram.of(module, Vector(second))).map(_.modules), Right(Vector(module, second)))
    assert(raw.merge(RawProgram.of(changed)).isLeft)
    assert(raw.merge(RawProgram.of(module.copy(format = python.copy(encoding = ModuleEncoding.Annotated)))).isLeft)
    assertEquals(raw.withModule(second).languages, Set[ProgrammingLanguage](Java, Python))
    intercept[IllegalArgumentException](RawProgram.of(module, Vector(module)))
    assertEquals(RawProgram.fromModules(Vector(module, second)).map(_.modules), Some(Vector(module, second)))
    assertEquals(RawProgram.fromModules(Vector.empty), None, "a program holds a module")
    assertEquals(RawProgram.of(module).associatedLanguage, Python)
  }

  test("module identities reject unsafe or ambiguous paths") {
    Seq("", "/x.py", "../x.py", "a/../x.py", "a//x.py", "a/./x.py", "a/", "C:/x.py", "a\\x.py", "x\u0000.py")
      .foreach(path => intercept[IllegalArgumentException](ModuleIdPathBased(path)))
  }

  test("source I/O preserves every character without requiring valid syntax") {
    for kind <- SourceKind.values do {
      val text = "\uFEFF# ø\r\n\tbroken (\u0000\n"
      val raw = ProgrammingStateConverter.readText(text, kind)
      assertEquals(raw.languages, Set(kind.language))
      val format = ModuleFormat(kind, ModuleEncoding.Source)
      assertEquals(ProjectCodec.readSingle(ProgrammingStateConverter.writeProject(raw, ProgrammingProjectFormat.SingleFile(format)), format), raw)
    }
    intercept[ProjectError](ProjectText.decode(Array(0xc3.toByte, 0x28.toByte)))
    intercept[ProjectError](ProjectText.encode("\uD800"))
  }

  test("annotated source preserves dependencies without storing an AST") {
    val raw = RawProgram.of(module, dependencies = Set(KnownDependencies.turtle))
    val format = python.copy(encoding = ModuleEncoding.Annotated)
    val bytes = ProgrammingStateConverter.writeProject(raw, ProgrammingProjectFormat.SingleFile(format))
    val loaded = ProjectCodec.readSingle(bytes, format)
    assertEquals(loaded, RawProgram.of(module.copy(format = format), dependencies = raw.dependencies))
    assert(!ProjectText.decode(bytes).contains("BeExpression"))
    intercept[ProjectError](ProgrammingStateConverter.writeProject(raw, ProgrammingProjectFormat.SingleFile(python)))
  }

  test("the project manifest pins the persisted layout and archive entry order") {
    val raw = RawProgram.of(module, dependencies = Set(KnownDependencies.turtle))
    val bytes = ProgrammingStateConverter.writeProject(raw, archive)
    val entries = ZipArchive.entries(bytes, ZipArchive.Limits.Projects).orFail
    assertEquals(entries.map(_.path), Vector("project.json", "main.py"))
    assertEquals(ProjectText.decode(entries.head.compressed),
      """{"schema":"edusquirrel-project","version":1,"modules":[{"path":"main.py","format":{"kind":"python-module","encoding":"source"}}],"dependencies":["Turtle"]}""")
    assertEquals(ProjectCodec.readArchive(entries.map(entry => ModuleIdPathBased(entry.path) -> entry.compressed)), raw)
  }

  test("archive layout never causes storage to parse, omit or translate modules") {
    val snap = TextBasedProgramModule(ModuleIdPathBased("stage.xml"), ModuleFormat(SourceKind.SnapProject, ModuleEncoding.Annotated), "<broken")
    val raw = RawProgram.of(module, Vector(snap))
    val layout = ArchiveLayout.default.copy(unusedCode = None)
    val entries = ZipArchive.entries(ProgrammingStateConverter.writeProject(raw, ProgrammingProjectFormat.Archive(layout)), ZipArchive.Limits.Projects).orFail
    assertEquals(ProjectCodec.readArchive(entries.map(entry => ModuleIdPathBased(entry.path) -> entry.compressed)), raw)
    assertEquals(raw.languages, Set[ProgrammingLanguage](Python, SnapLanguage))
  }

  test("manifest-free archives classify modules by extension and reject unrepresented files") {
    val raw = ProjectCodec.readArchive(Vector(ModuleIdPathBased("nested/x.jsh") -> ProjectText.encode("foo();"), ModuleIdPathBased("x.py") -> ProjectText.encode("print(1)")))
    assertEquals(raw.modules.map(_.format.kind), Vector(SourceKind.JavaStatements, SourceKind.PythonModule))
    intercept[ProjectError](ProjectCodec.readArchive(Vector(ModuleIdPathBased("README.md") -> ProjectText.encode("text"))))
    intercept[Exception](ProjectCodec.readArchive(Vector(ModuleIdPathBased("project.json") -> ProjectText.encode("{}"))))
  }
}
