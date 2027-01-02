package it.evadid.vm.conversion

import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.diagnostics.{CodeLocation, DiagnosticKind, UnsupportedReason}
import it.evadid.vm.conversion.project.ModuleIdPathBased
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.javacode.JavaFrontend
import it.evadid.vm.conversion.snapcode.SourceParsing
import it.evadid.vm.conversion.pythoncode.PythonFrontend
import it.evadid.vm.conversion.layer.*

import munit.FunSuite

class PipelinesSpec extends FunSuite {
  private val java = "class Main {\n    public static void main(String[] args) {\n        int i = 0;\n        while (i < 2) {\n            Turtle.forward(Math.pow(2, i));\n" +
    "            i++;\n        }\n    }\n}"

  test("raw Java reaches the shared tree through the composed steps, each named for its warnings") {
    val steps = Pipelines.java.toNeutral.andThen(Pipelines.neutralReading).steps.map(_.id.value)
    assertEquals(steps.distinct, steps)
    assert(steps.startsWith(Vector("java-syntax", "java-normalize")) && steps.last == "neutral-while-to-counting-for", steps)
    val read = Pipelines.rawToBe(it.evadid.vm.conversion.project.RawProgram.fromModules(
      JavaFrontend.single(java), KnownDependencies.libraries).get).orThrow
    assertEquals(read.program.startupTurtleRun.completedCommands.flatMap(_.args), List(1.0, 2.0))
  }

  test("Python's frontend supplies its layers in the assembled order, built-in spellings read before the neutral layer") {
    val steps = Pipelines.python.toNeutral.andThen(Pipelines.neutralReading).steps.map(_.id.value)

    def at(id: String) = steps.indexOf(id).ensuring(_ >= 0, s"$id in $steps")

    assert(at("python-syntax") < at("python-normalize") && at("python-normalize") < at("python-lowering"), steps)
    assert(at("python-lowering") < at("intrinsics-read-python") && at("intrinsics-read-python") < at("neutral-while-to-counting-for"), steps)
  }

  test("a text's Normalized layer and its module's module-local layers are kept per text") {
    val text = "x = 1\nx += 2\nprint(x)\n"

    def normalized = Pipelines.python.normalized(PythonFrontend.single(text)).toOption.get

    def local = Pipelines.python.local(PythonFrontend.single(text).head).toOption.get

    assert(normalized eq normalized)
    assert(local eq local)
  }

  test("module-local steps run per module; the whole-program stage reruns a module only where the program's facts changed") {
    import it.evadid.vm.conversion.project.*
    def module(path: String, text: String) =
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), text)

    val main = module("Main.java", "class Main {\n    public static void main(String[] args) {\n        System.out.println(Helper.twice(2) / 2);\n    }\n}\n")

    def read(helper: String) = {
      val locals = Vector(main, module("Helper.java", helper)).map(Pipelines.java.local(_).orThrow)
      (locals, JavaFrontend.inProgram(locals).orThrow)
    }

    val (localsBefore, before) = read("class Helper {\n    static int twice(int x) { return 2 * x; }\n}\n")
    val (localsBody, body) = read("class Helper {\n    static int twice(int x) { return x + x; }\n}\n")
    assert(localsBefore.head eq localsBody.head, "the unchanged module's module-local layers are the kept ones")
    assert(!(localsBefore(1) eq localsBody(1)), "the changed module is read again")
    assert(before.head eq body.head, "a changed body declares the same: the unchanged module is not lowered again")
    assert(!(before(1) eq body(1)), "the changed module is lowered again")
    val (localsDeclared, declared) = read("class Helper {\n    static double twice(int x) { return 2.0 * x; }\n}\n")
    assert(localsBefore.head eq localsDeclared.head, "module-local layers do not depend on other modules")
    assert(!(before.head eq declared.head), "a changed declaration reruns the whole-program stage for every module")
    assertEquals(Pipelines.rawToBe(RawProgram.of(main, Vector(module("Helper.java", "class Helper {\n    static int twice(int x) { return 2 * x; }\n}\n"))))
      .orThrow.program.startupRun.stdout, "2\n", "Main's division knows Helper.twice's whole-number result")
  }

  test("a step's conversion failure keeps its kind, position and step") {
    // Readable code never fails a reading (its parts without a shared form are unsupported); a failing step still reports so.
    val at = CodeLocation(ModuleIdPathBased("main.py"), SourceSpan(4, 6, 3, 3))
    val failingStep = Pipeline.syncFromFunction[Vector[it.evadid.vm.conversion.project.TextBasedProgramModule], String](PipelineStepInfo("failing-step", PipelineLayer.Raw))(_ =>
      throw ProgrammingConversionException.unsupported(UnsupportedReason.NoSharedStatement, Some(at)))
    val failing = PythonFrontend.libraryCode.andThen(failingStep)(PythonFrontend.single("print(1)"))
    val error = failing.toEither.swap.toOption.get
    assertEquals(error.diagnostic.location, Some(at))
    assertEquals(error.diagnostic.kind, DiagnosticKind.Unsupported(UnsupportedReason.NoSharedStatement))
    assertEquals(failing.asInstanceOf[PipelineResult.Failed].step.id.value, "failing-step")
  }

  test("every reading of a text is a pipeline step: the editors' view, the syntax and Snap's document") {
    assertEquals(Pipelines.java.sourceView.steps.map(_.id.value), Vector("java-syntax", "java-source-view", "java-declarations"))
    assertEquals(Pipelines.python.sourceView.steps.map(_.id.value).takeRight(2), Vector("python-source-view", "python-declarations"))
    val view = ProgrammingStateConverter.source(java, AppLanguage.Java)
    assertEquals(view.declarations.classes.map(_.name), Vector("Main"))
    assert(view eq ProgrammingStateConverter.source(java, AppLanguage.Java), "views are kept per text")
    val snap = SourceParsing.snap("<project name=\"p\"></project>")
    assert(snap.syntax.isRight, snap.syntax.toString)
  }

  test("each module is parsed and cached alone: changing one class's module parses only that module again") {
    import it.evadid.vm.conversion.project.*
    def module(path: String, text: String) =
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), text)

    val main = module("Main.java", "class Main {\n    public static void main(String[] args) {\n        System.out.println(Helper.twice(2));\n    }\n}\n")

    def units(helper: String) = Pipelines.parse(RawProgram.of(main, Vector(module("Helper.java", helper)))).orThrow.of(JavaFrontend)
      .fold(fail("Java expected"))(_.program.classDefinitions)

    val before = units("class Helper {\n    static int twice(int x) { return 2 * x; }\n}\n")
    val after = units("class Helper {\n    static int twice(int x) { return x + x; }\n}\n")
    assert(before.head eq after.head, "the unchanged module's tree is the cached one")
    assert(!(before(1) eq after(1)), "the changed module is read again")
  }

  test("each language's part of a program is bound as it is alone: Java's methods before the fields calling them, Python's empty entry function left out") {
    import it.evadid.vm.conversion.project.*
    import it.evadid.vm.code.defining.BeDefineFunction
    import it.evadid.vm.code.others.BeStartProgram
    val java = "class Main {\n    static double seed = 10.0;\n    static double first = nextLength();\n" +
      "    static double nextLength() { seed += 15.0; return seed; }\n" +
      "    public static void main(String[] args) {\n        Turtle.forward(first);\n    }\n}\n"
    val python = "def main():\n    pass\n\nmain()\n"

    def module(kind: SourceKind, text: String) = TextBasedProgramModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text)

    def read(modules: TextBasedProgramModule*) = Pipelines.rawToBe(RawProgram.fromModules(modules.toVector,
      KnownDependencies.libraries).get).orThrow

    def functions(found: ReadProgram) = found.program.expression match {
      case BeStartProgram(sequence) => sequence.toList.flatMap(_.body).collect { case definition: BeDefineFunction => definition.signature.name }
      case _ => Nil
    }

    val alone = read(module(SourceKind.JavaCompilationUnit, java))
    val mixed = read(module(SourceKind.JavaCompilationUnit, java), module(SourceKind.PythonModule, python))
    assertEquals(functions(read(module(SourceKind.PythonModule, python))), Nil, "Python alone leaves its empty entry function out")
    assertEquals(functions(mixed), functions(alone), "the Python part leaves it out as well, and the Java part keeps its order")
    assertEquals(mixed.sourceFunctions.size, alone.sourceFunctions.size)
    assertEquals(mixed.program.startupTurtleRun.completedCommands.map(_.args.head), List(25.0))
  }

  test("a program of one text language reaches its reading by one dispatch, whose routes list both languages' steps") {
    def ids(pipeline: SyncPipeline[?, ?]) = pipeline.steps.map(_.id.value)

    assertEquals(ids(Pipelines.rawComparable), "text-modules" +: (ids(Pipelines.java.comparable) ++ ids(Pipelines.python.comparable) ++ ids(Pipelines.scala.comparable) ++ ids(Pipelines.arduino.comparable)))
    assertEquals(ids(Pipelines.definitionPaths), Vector("text-modules", "java-syntax", "java-source-view", "java-declarations",
      "python-library-code", "python-syntax", "python-source-view", "python-declarations",
      "scala-syntax", "scala-source-view", "scala-declarations", "arduino-syntax", "arduino-source-view", "arduino-declarations"))
    assert(Set("python-normalize", "java-declarations", "python-declarations").subsetOf(ids(MainEntry.step).toSet), ids(MainEntry.step))
    import it.evadid.vm.conversion.project.*
    val texts = Vector("First.java" -> "class First {\n  void run() {}\n}", "Second.java" -> "class Second {\n  int size;\n}")
    val raw = RawProgram.fromModules(texts.map((path, text) => TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.JavaCompilationUnit, ModuleEncoding.Source), text))).get
    assertEquals(Pipelines.definitionPaths(raw).orThrow, texts.map((path, text) => (ModuleIdPathBased(path): ModuleId) ->
      ((SourceKind.JavaCompilationUnit: SourceKind) -> ProgrammingStateConverter.source(text, AppLanguage.Java).definitions)).toMap)
  }
}
