package it.evadid.vm.conversion.project

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.projectexport.ZipArchive
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.interactions.programming.state.{FunctionConfig, VariableConfig, VariablePosition}
import munit.FunSuite
import upickle.default.*

class ProjectModelSpec extends FunSuite {
  private val python = ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source)
  private val archive = ProgrammingProjectFormat.Archive(ArchiveLayout.default)
  private val module = RawModule(ModuleId("main.py"), python, "# deliberately incomplete\r\ndef (\n")

  test("every grammar and encoding has one unambiguous extension") {
    val formats = for kind <- SourceKind.values.toVector; encoding <- ModuleEncoding.values.toVector yield ModuleFormat(kind, encoding)
    assertEquals(formats.map(_.fileExtension).distinct.size, 8)
    formats.foreach(format => assertEquals(ModuleFormat.forFileName("folder/test." + format.fileExtension.toUpperCase), Some(format)))
    assertEquals(ModuleFormat.forFileName("folder.py/py"), None)
    assertEquals(ModuleFormat.forFileName("unknown.txt"), None)
    assertEquals(ProgrammingProjectFormat.forFileName("x.zip"), Some(archive))
    assertEquals(ModuleFormat.forFileName("x.jsh").map(_.kind), Some(SourceKind.JavaStatements))
    assertEquals(ModuleFormat.forFileName("x.evasnap"), Some(ModuleFormat(SourceKind.SnapProject, ModuleEncoding.Annotated)))
  }

  test("persisted names are explicit literals, not Scala enum names") {
    assertEquals(write(SourceKind.JavaCompilationUnit), "\"java-compilation-unit\"")
    assertEquals(write(ModuleEncoding.Annotated), "\"annotated\"")
    assertEquals(write(ModuleSplitting.OneModulePerClass), "\"one-module-per-class\"")
    assertEquals(write(ModuleId("src/ø.py")), "\"src/ø.py\"")
    intercept[Exception](read[SourceKind]("\"JavaCompilationUnit\""))
    intercept[Exception](read[ModuleEncoding]("\"future\""))
  }

  test("class overrides keep canonical entity identities through serialization") {
    val name = BeEntityName.fromCodeString("Turtle")
    val layout = ArchiveLayout.default.copy(classOverrides = Map(name -> python))
    assertEquals(read[ArchiveLayout](write(layout)), layout)
    assertEquals(read[ArchiveLayout](write(layout)).classOverrides(name), python)
  }

  test("raw edits and merges preserve order, identity, all metadata and libraries") {
    val second = RawModule(ModuleId("Drawing.java"), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), "class Drawing {}")
    val raw = RawProgram(Vector(module), Set(KnownDependencies.turtle))
    val changed = module.copy(text = "print(2)\n")
    assertEquals(raw.withModule(changed).modules, Vector(changed))
    assertEquals(raw.withModule(second).modules, Vector(module, second))
    assertEquals(raw.merge(RawProgram(Vector(module, second))).map(_.modules), Right(Vector(module, second)))
    assert(raw.merge(RawProgram(Vector(changed))).isLeft)
    assert(raw.merge(RawProgram(Vector(module.copy(format = python.copy(encoding = ModuleEncoding.Annotated))))).isLeft)
    assertEquals(raw.withModule(second).languages, Set[ProgrammingLanguage](Java, Python))
    intercept[IllegalArgumentException](RawProgram(Vector(module, module)))
  }

  test("module identities reject unsafe or ambiguous paths") {
    Seq("", "/x.py", "../x.py", "a/../x.py", "a//x.py", "a/./x.py", "a/", "C:/x.py", "a\\x.py", "x\u0000.py")
      .foreach(path => intercept[IllegalArgumentException](ModuleId(path)))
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

  test("annotated source preserves metadata and dependencies without storing an AST") {
    val meta = ModuleMeta(
      variables = Map("items" -> VariableConfig(BeEntityName.fromCodeString("items"), BeDataType.ListType(BeDataType.Int), VariablePosition.Program)),
      functions = Map("size" -> FunctionConfig(Map("items" -> BeDataType.ListType(BeDataType.Int)), Some(BeDataType.Int))),
      visibilities = Map("Item.value" -> BeVisibility.Private))
    val raw = RawProgram(Vector(module.copy(meta = meta)), Set(KnownDependencies.turtle))
    val format = python.copy(encoding = ModuleEncoding.Annotated)
    val bytes = ProgrammingStateConverter.writeProject(raw, ProgrammingProjectFormat.SingleFile(format))
    val loaded = ProjectCodec.readSingle(bytes, format)
    assertEquals(loaded, raw.copy(modules = Vector(raw.modules.head.copy(format = format))))
    assert(!ProjectText.decode(bytes).contains("BeExpression"))
    intercept[ProjectError](ProgrammingStateConverter.writeProject(raw, ProgrammingProjectFormat.SingleFile(python)))
  }

  test("the project manifest pins the persisted layout and archive entry order") {
    val raw = RawProgram(Vector(module), Set(KnownDependencies.turtle))
    val bytes = ProgrammingStateConverter.writeProject(raw, archive)
    val entries = ZipDirectory.read(bytes)
    assertEquals(entries.map(_.id.path), Vector("project.json", "main.py"))
    assertEquals(ProjectText.decode(entries.head.compressed),
      """{"schema":"edusquirrel-project","version":1,"modules":[{"path":"main.py","format":{"kind":"python-module","encoding":"source"},"meta":{}}],"dependencies":["Turtle"]}""")
    assertEquals(ProjectCodec.readArchive(entries.map(entry => entry.id -> entry.compressed)), raw)
  }

  test("archive layout never causes storage to parse, omit or translate modules") {
    val snap = RawModule(ModuleId("stage.xml"), ModuleFormat(SourceKind.SnapProject, ModuleEncoding.Annotated), "<broken",
      ModuleMeta.empty)
    val raw = RawProgram(Vector(module, snap))
    val layout = ArchiveLayout.default.copy(unusedCode = None)
    val entries = ZipDirectory.read(ProgrammingStateConverter.writeProject(raw, ProgrammingProjectFormat.Archive(layout)))
    assertEquals(ProjectCodec.readArchive(entries.map(entry => entry.id -> entry.compressed)), raw)
    assertEquals(raw.languages, Set[ProgrammingLanguage](Python, SnapLanguage))
  }

  test("manifest-free archives classify modules by extension and reject unrepresented files") {
    val raw = ProjectCodec.readArchive(Vector(ModuleId("nested/x.jsh") -> ProjectText.encode("foo();"), ModuleId("x.py") -> ProjectText.encode("print(1)")))
    assertEquals(raw.modules.map(_.format.kind), Vector(SourceKind.JavaStatements, SourceKind.PythonModule))
    intercept[ProjectError](ProjectCodec.readArchive(Vector(ModuleId("README.md") -> ProjectText.encode("text"))))
    intercept[ProjectError](ProjectCodec.readArchive(Vector(ModuleId("project.json") -> ProjectText.encode("{}"))))
  }

  test("truncated archives, unsafe names and encrypted entries fail at the ZIP boundary") {
    val bytes = ZipArchive.write(Seq(ZipArchive.Entry("x.py", ProjectText.encode("x"))))
    for size <- Seq(0, 3, 21, bytes.length - 1) do intercept[ProjectError](ZipDirectory.read(bytes.take(size)))
    val bad = bytes.clone()
    bad(30) = '/'.toByte
    val central = (0 until bytes.length - 4).find(i => bytes.slice(i, i + 4).sameElements(Array[Byte](0x50, 0x4b, 1, 2))).get
    bad(central + 46) = '/'.toByte
    intercept[IllegalArgumentException](ZipDirectory.read(bad))
    val encrypted = bytes.clone()
    encrypted(central + 8) = (encrypted(central + 8) | 1).toByte
    intercept[ProjectError](ZipDirectory.read(encrypted))
  }
}
