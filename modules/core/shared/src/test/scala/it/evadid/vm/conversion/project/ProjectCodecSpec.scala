package it.evadid.vm.conversion.project

import it.evadid.core.util.io.zip.ZipResults.orFail

import it.evadid.vm.conversion.ProgrammingStateConverter.*
import it.evadid.core.util.io.zip.ZipArchive
import munit.FunSuite
import scala.concurrent.ExecutionContext.Implicits.global
import it.evadid.core.util.time.LocalZone
import scala.concurrent.Future
import java.util.{Arrays, Base64}
import java.time.LocalDateTime
import it.evadid.vm.conversion.dependencies.KnownDependencies

class ProjectCodecSpec extends FunSuite {
  private val source = ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source)
  private val archive = ProgrammingProjectFormat.Archive(ArchiveLayout.default)
  private val raw = RawProgram.of(TextBasedProgramModule(ModuleIdPathBased("script.py"), source, "def (\r\n"))

  // Produced by Python zipfile, including a UTF-8 path, compressed empty directory and unreadable source.
  private val deflated = "UEsDBBQAAAAIAE9igl0AAAAAAgAAAAAAAAAHAAAAZm9sZGVyLwMAUEsDBBQAAAgIAE9igl2pOGcJFAAAABIAAAAMAAAAZm9sZGVyL8O4LnB5e797v7JCRmpOTj4vV0pqmoIGFwBQSwECFAMUAAAACABPYoJdAAAAAAIAAAAAAAAABwAAAAAAAAAAABAA/UEAAAAAZm9sZGVyL1BLAQIUAxQAAAgIAE9igl2pOGcJFAAAABIAAAAMAAAAAAAAAAAAAACAAScAAABmb2xkZXIvw7gucHlQSwUGAAAAAAIAAgBvAAAAZQAAAAAA"
  // The same files written through a non-seekable stream: sizes and checksums follow the data, not its header.
  private val descriptor = "UEsDBBQACAAIAE9igl0AAAAAAAAAAAAAAAAHAAAAZm9sZGVyLwMAUEsHCAAAAAACAAAAAAAAAFBLAwQUAAgICABPYoJdAAAAAAAAAAAAAAAADAAAAGZvbGRlci/DuC5weXu/e7+yQkZqTk4+L1dKapqCBhcAUEsHCKk4ZwkUAAAAEgAAAFBLAQIUAxQACAAIAE9igl0AAAAAAgAAAAAAAAAHAAAAAAAAAAAAEAD9QQAAAABmb2xkZXIvUEsBAhQDFAAICAgAT2KCXak4ZwkUAAAAEgAAAAwAAAAAAAAAAAAAAIABNwAAAGZvbGRlci/DuC5weVBLBQYAAAAAAgACAG8AAACFAAAAAAA="

  private def decode(text: String) = Base64.getDecoder.decode(text)

  private def central(bytes: Array[Byte]) = bytes.indices.find(index =>
    bytes.slice(index, index + 4).sameElements(Array[Byte](0x50, 0x4b, 1, 2))).get

  test("the public archive boundary reads its own manifest and preserves module identities") {
    readProject(writeProject(raw, archive), archive).map(result => assertEquals(result, Right(raw)))
  }

  for (name, fixture) <- Seq("ordinary DEFLATE" -> deflated, "data descriptors" -> descriptor) do
    test(s"standard ZIP files support $name without parsing their source") {
      readProject(decode(fixture), archive).map { result =>
        val program = result.fold(error => fail(error.message), identity)
        assertEquals(program.modules.map(_.id.name), Vector("folder/ø.py"))
        assertEquals(program.modules.head.text, "\uFEFF# hello\r\ndef (\n")
        assertEquals(program.modules.head.format, source)
      }
    }

  test("corrupt compressed data yields a located error rather than a failed Future") {
    val bytes = decode(deflated)
    val compressed = ZipArchive.entries(bytes, ZipArchive.Limits.Projects).orFail.head
    val data = bytes.indices.find(index => bytes.slice(index, index + compressed.compressed.length).sameElements(compressed.compressed)).get
    bytes(data) = 0xff.toByte
    readProject(bytes, archive).map { result =>
      assert(result.isLeft)
      assertEquals(result.swap.toOption.get.module, Some(ModuleIdPathBased("folder/ø.py")))
    }
  }

  test("size claims cannot expand compressed content past its declared bound") {
    val bytes = decode(deflated)
    val second = central(bytes) + 46 + "folder/".length
    bytes(second + 24) = 1
    readProject(bytes, archive).map { result =>
      assert(result.isLeft)
      assertEquals(result.swap.toOption.get.module, Some(ModuleIdPathBased("folder/ø.py")))
    }
  }

  test("stored content is checksum checked too") {
    val bytes = ZipArchive.write(Seq("script.py" -> ProjectText.encode("print(1)")), ProjectCodec.fixedTime).orFail
    bytes(30 + "script.py".length) = 'x'.toByte
    readProject(bytes, archive).map(result => assert(result.swap.toOption.exists(_.message.contains("checksum"))))
  }

  test("malformed UTF-8 and annotated envelopes return storage errors") {
    val bad = Vector(Array[Byte](0xc3.toByte, 0x28), ProjectText.encode("{not JSON"))
    Future.traverse(bad) { bytes =>
      readProject(bytes, ProgrammingProjectFormat.SingleFile(source.copy(encoding = ModuleEncoding.Annotated)))
        .map(result => assert(result.isLeft))
    }
  }

  test("foreign schema versions, kinds and manifest files are rejected") {
    val valid = writeProject(readText("unfinished (", SourceKind.PythonModule),
      ProgrammingProjectFormat.SingleFile(source.copy(encoding = ModuleEncoding.Annotated)))
    val future = ProjectText.encode(ProjectText.decode(valid).replace("\"version\":1", "\"version\":2"))
    for {
      wrongVersion <- readProject(future, ProgrammingProjectFormat.SingleFile(source.copy(encoding = ModuleEncoding.Annotated)))
      wrongKind <- readProject(valid, ProgrammingProjectFormat.SingleFile(ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Annotated)))
      missing <- readProject(ZipArchive.write(Seq("project.json" -> ProjectText.encode("{}")), ProjectCodec.fixedTime).orFail, archive)
    } yield assert(Seq(wrongVersion, wrongKind, missing).forall(_.isLeft))
  }

  test("the reader owns its input before asynchronous work starts") {
    val bytes = writeProject(raw, archive)
    val reading = readProject(bytes, archive)
    Arrays.fill(bytes, 0.toByte)
    reading.map(result => assertEquals(result, Right(raw)))
  }

  test("an archive or BlueJ project without modules holds no program") {
    val bluejOnly = ZipArchive.write(Seq("Empty/package.bluej" -> ProjectText.encode("#BlueJ package file\n")), ProjectCodec.fixedTime).orFail
    for {
      empty <- readProject(ZipArchive.write(Nil, ProjectCodec.fixedTime).orFail, archive)
      withoutClasses <- readProject(bluejOnly, ProgrammingProjectFormat.BlueJ("Empty"))
    } yield assertEquals((empty, withoutClasses), (Left(ProjectError.NoProgram), Left(ProjectError.NoProgram)))
  }

  test("a file cannot double as an archive directory") {
    intercept[ProjectError](writeProject(RawProgram.of(raw.modules.head, Vector(raw.modules.head.copy(id = ModuleIdPathBased("script.py/child.py")))), archive))
    intercept[ProjectError](writeProject(RawProgram.of(raw.modules.head.copy(id = ModuleIdPathBased("project.json/script.py"))), archive))
  }

  private val javaSource = ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source)
  private val blueJ = ProgrammingProjectFormat.BlueJ("Hunde und Katzen")
  private val mainClass = TextBasedProgramModule(ModuleIdPathBased("Main.java"), javaSource, "public class Main {\n}\n")
  private val webClass = TextBasedProgramModule(ModuleIdPathBased("Web.java"), javaSource, "class Web {\n}\n")
  private val classes = RawProgram.of(mainClass, Vector(webClass), Set(KnownDependencies.fetchText))
  private val classesAlone = RawProgram.of(mainClass, Vector(webClass))

  test("a BlueJ project is one folder of classes with package.bluej and a README naming its library classes") {
    val modified = LocalZone.instantOf(LocalDateTime.of(2026, 11, 20, 13, 45, 30))
    val bytes = writeProject(classes, blueJ, modified)
    assertEquals(ZipArchive.entries(bytes, ZipArchive.Limits.Projects).orFail.map(_.path), Vector("Hunde_und_Katzen/Main.java", "Hunde_und_Katzen/Web.java",
      "Hunde_und_Katzen/package.bluej", "Hunde_und_Katzen/README.TXT"))
    val text = files(bytes)
    assertEquals(text("Main.java"), "public class Main {\n}\n")
    val bluej = text("package.bluej")
    assert(bluej.startsWith("#BlueJ package file\n") && bluej.contains("package.numTargets=2\n") && bluej.contains("project.charset=UTF-8"), bluej)
    assert(bluej.contains("target1.name=Main\ntarget1.type=ClassTarget") && bluej.contains("target2.name=Web"), bluej)
    assertEquals(bluej.linesIterator.count(_.matches("""target\d+\.x=\d+""")), 2)
    assert(text("README.TXT").contains("PROJECT TITLE: Hunde und Katzen\n"), text("README.TXT"))
    assert(text("README.TXT").contains("LIBRARIES: Web provide the workbook's library outside the workbook."), text("README.TXT"))
    assertEquals((bytes(10) & 0xFF) | ((bytes(11) & 0xFF) << 8), (13 << 11) | (45 << 5) | 15, "entries are modified when the caller says")
    assert(!files(writeProject(classesAlone, blueJ))("README.TXT").contains("LIBRARIES"))
  }

  /** A BlueJ archive's files by their path in its folder. */
  private def files(bytes: Array[Byte]): Map[String, String] =
    ZipArchive.entries(bytes, ZipArchive.Limits.Projects).orFail.map(entry => entry.path.substring(entry.path.indexOf('/') + 1) -> ProjectText.decode(entry.compressed)).toMap

  test("a BlueJ project reads back as its classes; it keeps libraries only as classes") {
    readProject(writeProject(classes, blueJ), blueJ).map(result => assertEquals(result, Right(classesAlone)))
      .map { _ =>
        intercept[ProjectError](writeProject(RawProgram.of(mainClass, dependencies = classes.dependencies), blueJ))
        intercept[ProjectError](writeProject(RawProgram.of(TextBasedProgramModule(ModuleIdPathBased("main.py"), source, "print(1)")), blueJ))
      }
  }
}
