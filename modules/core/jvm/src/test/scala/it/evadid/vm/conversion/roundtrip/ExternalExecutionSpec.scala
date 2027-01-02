package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.roundtrip.RoundTripCase.Expected
import it.evadid.vm.state.*
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.concurrent.duration.DurationInt
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.util.Try
import it.evadid.vm.conversion.dependencies.LibraryFilesUsed
import java.util.concurrent.TimeUnit

/** The corpora run by the real languages: a supported program, its printed form in its own language and its Java and
  * Python forms print the same output. Runs where `python3` and `javac` exist (developer machines, CI); skipped
  * elsewhere. Truth values and `None` print in each language's spelling, so outputs compare in Java's.
  */
class ExternalExecutionSpec extends FunSuite {
  override val munitTimeout = 10.minutes

  private def available(command: String*): Boolean =
    Try(new ProcessBuilder(command *).redirectErrorStream(true).start().waitFor() == 0).getOrElse(false)

  private lazy val canRun = available("python3", "--version") && available("javac", "-version")

  private final case class Output(stdout: String, stderr: String) {
    def normalized: Output = Output(ExternalExecutionSpec.normalize(stdout), ExternalExecutionSpec.normalize(stderr))

    override def toString: String = s"stdout:\n$stdout${if stderr.nonEmpty then s"\nstderr:\n$stderr" else ""}"
  }

  private lazy val directory: Path = Files.createTempDirectory("roundtrip-execution")

  private def waitFor(process: Process, description: String, seconds: Int = 30): Unit =
    if !process.waitFor(seconds, TimeUnit.SECONDS) then {
      process.destroyForcibly()
      throw IllegalStateException(s"$description exceeded $seconds seconds.")
    }

  /** The programs' outputs by name, every program run as `__main__` of its own fresh module in one interpreter by a
    * runner that captures each program's output, as `runJava` does. The library files they import stand beside them.
    */
  private def runPython(programs: Seq[(String, String)]): Map[String, Output] = if programs.isEmpty then Map.empty else {
    val root = Files.createTempDirectory(directory, "python")
    val files = programs.map { (name, source) =>
      val file = root.resolve(s"$name.py")
      Files.writeString(file, source, UTF_8)
      file.toString
    }
    LibraryFilesUsed.delivered(programs.map(_._2), Python).foreach(file => Files.writeString(root.resolve(s"${file.name}.py"), file.text, UTF_8))
    val runner = root.resolve("runner.py")
    Files.writeString(runner,
      """import contextlib, io, os, sys, traceback, types
        |for path in sys.argv[1:]:
        |    out, err = io.StringIO(), io.StringIO()
        |    module = types.ModuleType("__main__")
        |    module.__file__ = path
        |    runner, sys.modules["__main__"] = sys.modules["__main__"], module
        |    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        |        try:
        |            with open(path, encoding="utf-8") as file:
        |                exec(compile(file.read(), path, "exec"), module.__dict__)
        |        except SystemExit:
        |            pass
        |        except BaseException:
        |            traceback.print_exc()
        |    sys.modules["__main__"] = runner
        |    name = os.path.basename(path)[:-3]
        |    sys.stdout.write(f"====={name}\n{out.getvalue()}-----\n{err.getvalue()}#####\n")
        |""".stripMargin, UTF_8)
    val builder = new ProcessBuilder((Seq("python3", runner.toString) ++ files) *).redirectErrorStream(true)
    builder.environment().put("PYTHONIOENCODING", "utf-8")
    val process = builder.start()
    val textFuture = Future(new String(process.getInputStream.readAllBytes(), UTF_8))(using ExecutionContext.global)
    waitFor(process, "the Python programs", seconds = 120)
    outputs(Await.result(textFuture, 1.minute))
  }

  private def outputs(text: String): Map[String, Output] =
    "(?s)=====([^\n]*)\n(.*?)-----\n(.*?)#####\n".r.findAllMatchIn(text).map(found => found.group(1) -> Output(found.group(2), found.group(3))).toMap

  /** Every Java program in a package of its own, compiled at once and run in one JVM by a runner that captures each
    * program's output. Programs `javac` rejects are reported with its messages and left out of the run.
    */
  private def runJava(programs: Seq[(String, String)]): Map[String, Output] = if programs.isEmpty then Map.empty else {
    val root = Files.createTempDirectory(directory, "java")
    val files = programs.map { (name, source) =>
      val file = Files.createDirectories(root.resolve(name)).resolve("Main.java")
      // Each program is one file: its other classes cannot be public there.
      Files.writeString(file, s"package $name;\n" + source.replaceAll("(?m)^public (final )?(class|interface) ", "$1$2 "), UTF_8)
      name -> file.toString
    }.toMap
    val runner = root.resolve("Runner.java")
    Files.writeString(runner,
      s"""import java.io.*;
         |public class Runner {
         |  public static void main(String[] args) throws Exception {
         |    PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8");
         |    for (String name : args) {
         |      ByteArrayOutputStream o = new ByteArrayOutputStream(), e = new ByteArrayOutputStream();
         |      System.setOut(new PrintStream(o, true, "UTF-8")); System.setErr(new PrintStream(e, true, "UTF-8"));
         |      try { java.lang.reflect.Method m = Class.forName(name + ".Main").getDeclaredMethod("main", String[].class); m.setAccessible(true); m.invoke(null, (Object) new String[0]); }
         |      catch (Throwable t) { Throwable c = t.getCause() == null ? t : t.getCause(); System.err.println("EXCEPTION " + c); }
         |      System.out.flush(); System.err.flush();
         |      out.println("=====" + name); out.print(o.toString("UTF-8")); out.println("-----"); out.print(e.toString("UTF-8")); out.println("#####");
         |    }
         |  }
         |}""".stripMargin, UTF_8)

    @annotation.tailrec
    def compile(names: Set[String], rejected: Map[String, String]): (Set[String], Map[String, String]) = {
      val process = new ProcessBuilder((Seq("javac", "-encoding", "UTF-8", "-nowarn", "-Xmaxerrs", "10000", "-d", root.resolve("classes").toString) ++
        names.toSeq.map(files) :+ runner.toString) *).redirectErrorStream(true).start()
      val logFuture = Future(new String(process.getInputStream.readAllBytes(), UTF_8))(using ExecutionContext.global)
      waitFor(process, "javac")
      val log = Await.result(logFuture, 1.minute)
      if process.exitValue() == 0 then (names, rejected)
      else {
        val failing = names.filter(name => log.contains(files(name) + ":"))
        if failing.isEmpty then (Set.empty, rejected ++ names.map(_ -> log))
        else compile(names -- failing, rejected ++ failing.map(name => name -> log.linesIterator.filter(_.contains(files(name) + ":")).mkString("\n")))
      }
    }

    val (compiled, rejected) = compile(programs.map(_._1).toSet, Map.empty)
    val ran = if compiled.isEmpty then Map.empty[String, Output] else {
      val run = new ProcessBuilder((Seq("java", "-cp", root.resolve("classes").toString, "Runner") ++ compiled.toSeq) *).start()
      val textFuture = Future(new String(run.getInputStream.readAllBytes(), UTF_8))(using ExecutionContext.global)
      waitFor(run, "the Java corpus")
      outputs(Await.result(textFuture, 1.minute))
    }
    ran ++ rejected.map((name, log) => name -> Output("", s"COMPILE ERROR\n$log"))
  }

  private def printed(program: ProgrammingStateBeExpression, language: ProgrammingLanguage): Either[String, String] =
    Try(withLibraries(RoundTripChecks.text(program, language), language))
      .toEither.left.map(error => s"conversion fails: ${error.getMessage}")

  /** The program with the Java classes of the libraries it uses, as a project export adds them; Python's printer
    * writes its helpers and imports itself.
    */
  private def withLibraries(source: String, language: ProgrammingLanguage): String =
    if language != Java then source
    else (source +: LibraryFilesUsed.delivered(Seq(source), Java).map(_.text).filterNot(source.contains)).mkString("\n\n")

  private final case class Run(example: RoundTripCase, origin: ProgrammingLanguage, problems: Seq[String])

  private def externalCases(corpus: Seq[RoundTripCase]) = corpus.filter(example => example.expected == Expected.Supported && example.external)

  /** Each supported program of both corpora by its test name: the original runs in its own language, its printed forms
    * in both languages print the same.
    */
  private lazy val runs: Map[String, Run] = if !canRun then Map.empty else {
    given ExecutionContext = ExecutionContext.global

    val examples = externalCases(PythonCorpus.cases).zipWithIndex.map((example, index) => (s"py$index", example, Python)) ++
      externalCases(JavaCorpus.cases).zipWithIndex.map((example, index) => (s"jv$index", example, Java))
    val prepared = examples.map { (id, example, origin) =>
      val expression = ProgrammingState.fromRaw(example.source, origin).toBeExpression
      (id, example, origin, printed(expression, Python), printed(expression, Java))
    }
    val pythonRun = Future(runPython(prepared.collect { case (id, example, Python, _, _) => s"${id}o" -> example.source } ++
      prepared.collect { case (id, _, _, Right(source), _) => id -> source }))
    val java = runJava(prepared.collect { case (id, _, _, _, Right(source)) => id -> source } ++
      prepared.collect { case (id, example, Java, _, _) => s"${id}o" -> example.source })
    val python = Await.result(pythonRun, 10.minutes)
    prepared.map { (id, example, origin, ownPython, javaSource) =>
      val notRun = Output("", "did not run")
      val original = (if origin == Python then python else java).getOrElse(s"${id}o", notRun)
      val printedPython = ownPython.map(_ => python.getOrElse(id, notRun))
      val expected = original.normalized
      val problems = Vector.newBuilder[String]
      if original.stderr.contains("Traceback") || original.stderr.contains("EXCEPTION") || original.stderr.contains("COMPILE ERROR") then
        problems += s"the original fails in $origin:\n$original"
      printedPython match {
        case Left(problem) => problems += s"Python $problem"
        case Right(output) if output.normalized != expected => problems += s"printed Python prints\n$output\ninstead of\n$original"
        case _ => ()
      }
      javaSource match {
        case Left(problem) => problems += s"Java $problem"
        case Right(source) => java.get(id) match {
          case Some(output) if output.normalized != expected => problems += s"Java prints\n$output\ninstead of\n$original\n--- Java:\n$source"
          case None => problems += "Java did not run"
          case _ => ()
        }
      }
      s"${origin.toString.toLowerCase}: ${example.name}" -> Run(example, origin, problems.result())
    }.toMap
  }

  for (corpus, language) <- Seq(PythonCorpus.cases -> Python, JavaCorpus.cases -> Java); example <- externalCases(corpus) do {
    val name = s"${language.toString.toLowerCase}: ${example.name}"
    test(s"runs alike: $name") {
      assume(canRun, "python3 and javac are needed")
      val run = runs(name)
      if run.problems.nonEmpty then fail(s"${run.problems.mkString("\n")}\n--- source:\n${example.source}")
    }
  }
}

object ExternalExecutionSpec {
  /** Output in Java's spelling of truth values and `None`, without trailing line spaces. */
  def normalize(text: String): String =
    text.linesIterator.map(_.replaceAll("\\bTrue\\b", "true").replaceAll("\\bFalse\\b", "false").replaceAll("\\bNone\\b", "null").stripTrailing)
      .mkString("\n").trim
}
