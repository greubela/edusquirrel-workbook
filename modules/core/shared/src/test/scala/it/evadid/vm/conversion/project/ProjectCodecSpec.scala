package it.evadid.vm.conversion.project

import it.evadid.vm.conversion.ProgrammingStateConverter.*
import it.evadid.vm.projectexport.ZipArchive
import munit.FunSuite
import scala.concurrent.ExecutionContext.Implicits.global

class ProjectCodecSpec extends FunSuite {
  private val source = ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source)
  private val archive = ProgrammingProjectFormat.Archive(ArchiveLayout.default)
  private val raw = RawProgram(Vector(RawModule(ModuleId("script.py"), source, "def (\r\n")))

  // Produced by Python zipfile, including a UTF-8 path, compressed empty directory and unreadable source.
  private val deflated = "UEsDBBQAAAAIAE9igl0AAAAAAgAAAAAAAAAHAAAAZm9sZGVyLwMAUEsDBBQAAAgIAE9igl2pOGcJFAAAABIAAAAMAAAAZm9sZGVyL8O4LnB5e797v7JCRmpOTj4vV0pqmoIGFwBQSwECFAMUAAAACABPYoJdAAAAAAIAAAAAAAAABwAAAAAAAAAAABAA/UEAAAAAZm9sZGVyL1BLAQIUAxQAAAgIAE9igl2pOGcJFAAAABIAAAAMAAAAAAAAAAAAAACAAScAAABmb2xkZXIvw7gucHlQSwUGAAAAAAIAAgBvAAAAZQAAAAAA"
  // The same files written through a non-seekable stream: sizes and checksums follow the data, not its header.
  private val descriptor = "UEsDBBQACAAIAE9igl0AAAAAAAAAAAAAAAAHAAAAZm9sZGVyLwMAUEsHCAAAAAACAAAAAAAAAFBLAwQUAAgICABPYoJdAAAAAAAAAAAAAAAADAAAAGZvbGRlci/DuC5weXu/e7+yQkZqTk4+L1dKapqCBhcAUEsHCKk4ZwkUAAAAEgAAAFBLAQIUAxQACAAIAE9igl0AAAAAAgAAAAAAAAAHAAAAAAAAAAAAEAD9QQAAAABmb2xkZXIvUEsBAhQDFAAICAgAT2KCXak4ZwkUAAAAEgAAAAwAAAAAAAAAAAAAAIABNwAAAGZvbGRlci/DuC5weVBLBQYAAAAAAgACAG8AAACFAAAAAAA="
  private def decode(text: String) = java.util.Base64.getDecoder.decode(text)
  private def central(bytes: Array[Byte]) = bytes.indices.find(index =>
    bytes.slice(index, index + 4).sameElements(Array[Byte](0x50, 0x4b, 1, 2))).get

  test("the public archive boundary reads its own manifest and preserves module identities") {
    readProject(writeProject(raw, archive), archive).map(result => assertEquals(result, Right(raw)))
  }

  for (name, fixture) <- Seq("ordinary DEFLATE" -> deflated, "data descriptors" -> descriptor) do
    test(s"standard ZIP files support $name without parsing their source") {
      readProject(decode(fixture), archive).map { result =>
        val program = result.fold(error => fail(error.message), identity)
        assertEquals(program.modules.map(_.id.path), Vector("folder/ø.py"))
        assertEquals(program.modules.head.text, "\uFEFF# hello\r\ndef (\n")
        assertEquals(program.modules.head.format, source)
      }
    }

  test("corrupt compressed data yields a located error rather than a failed Future") {
    val bytes = decode(deflated)
    val compressed = ZipDirectory.read(bytes).head
    val data = bytes.indices.find(index => bytes.slice(index, index + compressed.compressed.length).sameElements(compressed.compressed)).get
    bytes(data) = 0xff.toByte
    readProject(bytes, archive).map { result =>
      assert(result.isLeft)
      assertEquals(result.swap.toOption.get.module, Some(ModuleId("folder/ø.py")))
    }
  }

  test("size claims cannot expand compressed content past its declared bound") {
    val bytes = decode(deflated)
    val second = central(bytes) + 46 + "folder/".length
    bytes(second + 24) = 1
    readProject(bytes, archive).map { result =>
      assert(result.isLeft)
      assertEquals(result.swap.toOption.get.module, Some(ModuleId("folder/ø.py")))
    }
  }

  test("stored content is checksum checked too") {
    val bytes = ZipArchive.write(Seq(ZipArchive.Entry("script.py", ProjectText.encode("print(1)"))))
    bytes(30 + "script.py".length) = 'x'.toByte
    readProject(bytes, archive).map(result => assert(result.swap.toOption.exists(_.message.contains("checksum"))))
  }

  test("malformed UTF-8 and annotated envelopes return storage errors") {
    val bad = Vector(Array[Byte](0xc3.toByte, 0x28), ProjectText.encode("{not JSON"))
    scala.concurrent.Future.traverse(bad) { bytes =>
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
      missing <- readProject(ZipArchive.write(Seq(ZipArchive.Entry("project.json", ProjectText.encode("{}")))), archive)
    } yield assert(Seq(wrongVersion, wrongKind, missing).forall(_.isLeft))
  }

  test("the reader owns its input before asynchronous work starts") {
    val bytes = writeProject(raw, archive)
    val reading = readProject(bytes, archive)
    java.util.Arrays.fill(bytes, 0.toByte)
    reading.map(result => assertEquals(result, Right(raw)))
  }

  test("a plain archive without files is a valid empty raw program") {
    readProject(ZipArchive.write(Nil), archive).map(result => assertEquals(result, Right(RawProgram(Vector.empty))))
  }

  test("a file cannot double as an archive directory") {
    intercept[ProjectError](writeProject(raw.copy(modules = raw.modules :+ raw.modules.head.copy(id = ModuleId("script.py/child.py"))), archive))
    intercept[ProjectError](writeProject(RawProgram(Vector(raw.modules.head.copy(id = ModuleId("project.json/script.py")))), archive))
  }
}
