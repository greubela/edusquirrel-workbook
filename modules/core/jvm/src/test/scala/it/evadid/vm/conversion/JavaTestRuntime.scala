package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import java.io.{ByteArrayOutputStream, File, PrintWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import javax.tools.{Diagnostic, DiagnosticCollector, JavaFileObject, ToolProvider}
import scala.util.Try
import scala.jdk.CollectionConverters.*

/** Compiles printed Java with the JDK compiler and runs it headless, for tests that check what Java programs do. */
object JavaTestRuntime {
  /** `code`, read as a program depending on every library an exercise can give, with the library classes its calls
    * need (the printed program names them as dependencies only), unless it defines them itself.
    */
  def withLibraries(code: String): String = {
    val program = ProgrammingState.fromRaw(code,
        AppLanguage.Java, KnownDependencies.libraries)
      .toBeExpression.expression
    val libraries = KnownDependencies.definitionsFor(program, AppLanguage.Java)
      .filterNot(library => code.contains(library.trim))
    (code +: libraries).mkString("\n\n")
  }

  /** A program compiled by [[compileAll]] in a package of its own: its classes by their simple names, and its
    * `Main.main`, run once before the first inspection.
    */
  final class CompiledProgram(loader: ClassLoader, packageName: String) {
    def loadClass(name: String): Class[?] = loader.loadClass(s"$packageName.$name")

    private lazy val ran: Unit = {
      val main = loadClass("Main").getDeclaredMethod("main", classOf[Array[String]])
      main.setAccessible(true) // the generated classes are package-private
      main.invoke(null, Array.empty[String].asInstanceOf[Object])
    }

    def run[A](inspect: CompiledProgram => A): A = {
      ran;
      inspect(this)
    }
  }

  /** Programs compiled together on first use ([[compileAll]]), each source computed (e.g. converted) and given its
    * libraries ([[withLibraries]]) first. A program whose source fails or that the compiler rejects fails alone.
    */
  final class Batch(programs: => Seq[(String, () => String)]) {
    private lazy val results: Map[String, Either[String, CompiledProgram]] = {
      val sources = programs.map((name, source) => name -> Try(withLibraries(source())).toEither.left.map(error => s"no source: $error"))
      compileAll(sources.collect { case (name, Right(code)) => name -> code }) ++ sources.collect { case (name, Left(error)) => name -> Left(error) }
    }

    def program(name: String): CompiledProgram = results(name).fold(log => throw AssertionError(log), identity)

    def run[A](name: String)(inspect: CompiledProgram => A): A = program(name).run(inspect)
  }

  /** Every program (by name) in a package of its own, compiled in one compiler run. A program the compiler rejects
    * maps to the compiler's messages and its code; the others are compiled again without it.
    */
  def compileAll(programs: Seq[(String, String)]): Map[String, Either[String, CompiledProgram]] = {
    System.setProperty("java.awt.headless", "true")
    val compiler = Option(ToolProvider.getSystemJavaCompiler).getOrElse(throw AssertionError("The JVM tests require a JDK compiler."))
    val directory = Files.createTempDirectory("edusquirrel-java-")
    try {
      val sources = programs.zipWithIndex.map { case ((name, code), index) =>
        val file = Files.createDirectories(directory.resolve(s"p$index")).resolve("Main.java")
        Files.writeString(file, s"package p$index;\n$code", UTF_8)
        name -> (s"p$index", file, code)
      }.toMap

      @annotation.tailrec
      def compile(names: Set[String], rejected: Map[String, String]): (Set[String], Map[String, String]) = if names.isEmpty then (names, rejected) else {
        val classes = Files.createDirectories(directory.resolve("classes"))
        val fileManager = compiler.getStandardFileManager(null, null, UTF_8)
        val diagnostics = DiagnosticCollector[JavaFileObject]()
        val output = new ByteArrayOutputStream()
        val compiled = try compiler.getTask(PrintWriter(output), fileManager, diagnostics,
          List("-encoding", "UTF-8", "-nowarn", "-d", classes.toString).asJava, null,
          fileManager.getJavaFileObjectsFromPaths(names.toSeq.map(sources(_)._2).asJava)).call()
        finally fileManager.close()
        if compiled then (names, rejected)
        else {
          val errors = diagnostics.getDiagnostics.asScala.filter(_.getKind == Diagnostic.Kind.ERROR)

          def errorsOf(name: String) = errors.filter(error => Option(error.getSource).exists(_.toUri == sources(name)._2.toUri))

          val failing = names.filter(errorsOf(_).nonEmpty)

          def report(name: String, messages: Iterable[Diagnostic[? <: JavaFileObject]]) =
            name -> s"${messages.map(error => s"line ${error.getLineNumber}: ${error.getMessage(null)}").mkString("\n")}$output\n${sources(name)._3}"

          if failing.isEmpty then (Set.empty, rejected ++ names.map(report(_, errors)))
          else compile(names -- failing, rejected ++ failing.map(name => report(name, errorsOf(name))))
        }
      }

      val (compiled, rejected) = compile(sources.keySet, Map.empty)
      val classes = directory.resolve("classes")
      val bytes = if !Files.exists(classes) then Map.empty[String, Array[Byte]] else {
        val files = Files.walk(classes)
        try files.iterator().asScala.filter(_.toString.endsWith(".class")).map { file =>
          classes.relativize(file).toString.stripSuffix(".class").replace(File.separatorChar, '.') -> Files.readAllBytes(file)
        }.toMap finally files.close()
      }
      val loader = new ClassLoader(getClass.getClassLoader) {
        override def findClass(name: String): Class[?] =
          bytes.get(name).fold(throw ClassNotFoundException(name))(code => defineClass(name, code, 0, code.length))
      }
      compiled.map(name => name -> Right(CompiledProgram(loader, sources(name)._1))).toMap ++ rejected.map((name, log) => name -> Left(log))
    } finally delete(directory)
  }

  /** Compiles `source` with its libraries, runs `Main.main` and returns `inspect` of its classes. */
  def compileAndRun[A](source: String)(inspect: CompiledProgram => A): A = Batch(Seq("Main" -> (() => source))).run("Main")(inspect)

  /** The segments `{x1, y1, x2, y2}` drawn by the generated `Turtle` class. */
  def turtleSegments(program: CompiledProgram): Vector[Vector[Double]] = {
    val accessor = program.loadClass("Turtle").getDeclaredMethod("segments")
    accessor.setAccessible(true)
    accessor.invoke(null).asInstanceOf[java.util.List[Array[Double]]].asScala.toVector.map(_.toVector)
  }

  private def delete(directory: Path): Unit = {
    val files = Files.walk(directory)
    try files.iterator().asScala.toVector.reverse.foreach(Files.delete) finally files.close()
  }
}
