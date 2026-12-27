package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.javacode.{JavaMethodDef, JavaToNeutral, MoveMainMethodsToGlobalCode}
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.project.{ModuleId, RawProgram}
import it.evadid.vm.conversion.pythoncode.{
  PythonAttribute, PythonCall, PythonClassDef, PythonComment, PythonExpressionStatement, PythonFunctionDef,
  PythonImport, PythonImportFrom, PythonModule, PythonName, PythonStatement
}
import upickle.default.ReadWriter

/** A main method of a program: where a run of it can start ([[ProgrammingStateConverter.mainEntries]]). `path` names it
  * as definitions are named ([[StructurePath]], e.g. `[class Main, function main(String[])]`); `span` is its
  * definition's span in the text of `module`, as [[ProgrammingStateConverter.definitionPaths]] gives it, without Java's
  * annotations or Python's decorators: it starts at its signature (`public static void main(…)`, the line of
  * `def main():`), where editors place its flag. `called`: whether the program's own code starts it; a run of one it
  * does not start (Python's `def main()` that no module code calls) calls it after the program's code
  * ([[ProgrammingStateConverter.withEntry]], [[calledAfter]]), as Java runs a static `main()` no code calls.
  */
final case class MainEntry(path: StructurePath, module: ModuleId, span: SourceSpan, called: Boolean = true) derives ReadWriter {
  /** What holds it: its class (`[class Main]`), or Python's module code. */
  def owner: StructurePath = StructurePath(path.definitions.dropRight(1))

  /** How a test names it ([[it.evadid.vm.execution.unittest.ProgrammingTestRunner]]'s `run_program(main=…)`), as code
    * calls it: `Game.main`, Python's `main`.
    */
  def name: String = path.definitions.filterNot(_.typeToDefine == StructureType.Module).map(_.identifierGiven).mkString(".")

  /** Python `text`, the module holding this main, as a run starting here executes it: as written, followed by the call
    * of this main when the program does not call it (`main()`, `Main.main()`), so the lines keep their numbers.
    */
  def calledAfter(text: String): String =
    if called then text
    else {
      val call = name + "()"
      text + (if text.isEmpty || text.endsWith("\n") then "" else "\n") + call + "\n"
    }
}

object MainEntry {
  private val info = PipelineStepInfo("main-entries", PipelineLayer.Normalized)

  /** The main methods of a program of Java or of Python modules, in the order the program has them; a run starts at the
    * first one.
    *  - Java: the start method of each class with a program start, as [[MoveMainMethodsToGlobalCode]] moves them to
    *    global scripts (`static void main(String[])`, else a static parameterless `main`; an instance `main` never
    *    counts), in source order.
    *  - Python: at most one, the function its module code starts: its last statement besides comments and imports (on
    *    the Normalized layer, where a main guard is module code) calls a module function `main()` or the `main` of a
    *    module class (`Main.main()`) without arguments. Else a parameterless module function `main` that no module code
    *    names is one, not `called` by the program: students often leave out the call, and a run then calls it.
    *
    * Kept per program; the trees come from the cached Parsed and Normalized layers, the definitions from the modules'
    * views ([[Pipelines.definitionPaths]]).
    */
  private[conversion] val step: SyncPipeline[RawProgram, Vector[MainEntry]] = new SyncPipeline[RawProgram, Vector[MainEntry]] {
    override val steps: Vector[PipelineStepInfo] =
      (Pipelines.parse.steps ++ Pipelines.python.normalize.steps ++ Pipelines.definitionPaths.steps).distinct :+ info

    override def apply(raw: RawProgram): PipelineResult[Vector[MainEntry]] =
      Pipeline.continue(Pipelines.parse(raw)) { parsed =>
        // Each start with whether the program's code calls it.
        val starts: PipelineResult[Vector[(ParsedAstElement, Boolean)]] = parsed match {
          case ParsedProgram.Java(read) =>
            PipelineResult.Succeeded(MoveMainMethodsToGlobalCode[Parsed]().starts(read.program).map(_._2 -> true))
          case ParsedProgram.Python(read) => Pipelines.python.normalize(read).map(normalized => pythonStart(normalized.program).toVector)
          // A sketch starts at `setup()`, which joining its sketches calls ([[arduinocode.ArduinoToNeutral.joined]]), not its code.
          case ParsedProgram.Arduino(read) => PipelineResult.Succeeded(read.program.globalCode.flatMap(_.statements).collect {
            case function: arduinocode.ArduinoFunctionDef[?] if function.name == arduinocode.ArduinoToNeutral.setupName && function.parameters.isEmpty =>
              function -> false
          }.lastOption.toVector)
        }
        Pipeline.continue(starts)(found => Pipelines.definitionPaths(raw).map(definitions =>
          found.flatMap((function, called) => definitions.get(function.origin.module).map { (kind, defined) =>
            val offset = function.span.start
            val path = StructurePath.at(defined, kind, offset)
            val span = defined.find(entry => entry.path == path && entry.span.contains(offset)).fold(function.span)(_.span)
            val text = parsed.source.texts(function.origin.module)
            val signature = function match {
              case java: JavaMethodDef[?] => java.signature.start
              case python: PythonFunctionDef[?] => SourceText.indentationStart(text, python.signature.start)
              case _ => span.start
            }
            MainEntry(path, function.origin.module, SourceLines(text).span(signature, span.end), called)
          })))
      }
  }.cached(Some(32))

  private val startInfo = PipelineStepInfo("start-at-main", PipelineLayer.BeExpression)

  /** A state of Java or Python modules read to the shared tree ([[StateConversion.reading]]) started at its main method
    * `main` ([[step]]) instead of its first one ([[EntryFunction.startingAt]]), calling it last when the program does not
    * ([[MainEntry.called]], [[EntryFunction.calling]]); fails for a main the program does not have. It starts the tree
    * read, not a second reading, whose nodes the places of the parts would not name ([[ReadState]]).
    */
  private[conversion] val starting: SyncPipeline[(ReadState, StructurePath), ProgrammingStateBeExpression] =
    new SyncPipeline[(ReadState, StructurePath), ProgrammingStateBeExpression] {
      override val steps: Vector[PipelineStepInfo] = step.steps :+ startInfo

      override def apply(input: (ReadState, StructurePath)): PipelineResult[ProgrammingStateBeExpression] = {
        val (read, main) = input
        val noMain = PipelineResult.Failed(startInfo, Diagnostic.failure(DiagnosticKind.Notice, Messages("NoMainMethod", Messages.code(main.label))))
        read.source.fold[PipelineResult[ProgrammingStateBeExpression]](noMain) { state =>
          Pipeline.continue(step(state.raw))(mains => mains.indexWhere(_.path == main) match {
            case index if index < 0 => noMain
            case index => PipelineResult.Succeeded(read.program.expression match {
              case start: BeStartProgram =>
                val started = EntryFunction.startingAt(start, BeEntityName.fromCodeString(JavaToNeutral.startName(index)),
                  JavaToNeutral.firstStartNames.map(BeEntityName.fromCodeString))
                read.program.copy(expression = if mains(index).called then started else EntryFunction.calling(started, BeEntityName.fromCodeString("main")))
              case _ => read.program
            })
          })
        }
      }
    }

  /** The function Python's module code starts, if it starts one, else an uncalled parameterless module function `main`
    * (see [[step]]); with whether the module code calls it.
    */
  private def pythonStart(program: Program[PythonModule[Normalized]]): Option[(PythonFunctionDef[Normalized], Boolean)] = {
    val statements = program.globalCode.flatMap(_.statements)

    def main(in: Seq[PythonStatement[Normalized]]) = in.collect { case function: PythonFunctionDef[Normalized] if function.name == "main" => function }.lastOption

    val started = statements.filterNot {
      case _: PythonComment[?] | _: PythonImport[?] | _: PythonImportFrom[?] => true
      case _ => false
    }.lastOption.flatMap {
      case PythonExpressionStatement(_, PythonCall(_, PythonName(_, "main"), arguments)) if arguments.isEmpty => main(statements)
      case PythonExpressionStatement(_, PythonCall(_, PythonAttribute(_, PythonName(_, owner), "main"), arguments)) if arguments.isEmpty =>
        statements.collect { case definition: PythonClassDef[Normalized] if definition.name == owner => definition }.lastOption
          .flatMap(definition => main(definition.members))
      case _ => None
    }

    // Module code naming `main` (calling it elsewhere, passing it on) decides itself when it runs.
    def named = statements.exists {
      case _: PythonFunctionDef[?] | _: PythonClassDef[?] => false
      case statement => statement.subtree.exists {
        case PythonName(_, "main") => true
        case _ => false
      }
    }

    started.map(_ -> true).orElse(main(statements).filter(function => function.parameters.isEmpty && !named).map(_ -> false))
  }
}
