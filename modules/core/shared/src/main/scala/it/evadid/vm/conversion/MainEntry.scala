package it.evadid.vm.conversion

import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.javacode.{JavaMethodDef, JavaToNeutral, MoveMainMethodsToGlobalCode}
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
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
  * `def main():`), where editors place its flag.
  */
final case class MainEntry(path: StructurePath, module: ModuleId, span: SourceSpan) derives ReadWriter {
  /** What holds it: its class (`[class Main]`), or Python's module code. */
  def owner: StructurePath = StructurePath(path.definitions.dropRight(1))
}

object MainEntry {
  private val info = PipelineStepInfo("main-entries", PipelineLayer.Normalized, "Find the main methods", "Die main-Methoden finden", "Trouver les méthodes main")

  /** The main methods of a program of Java or of Python modules, in the order the program has them; a run starts at the
    * first one.
    *  - Java: the start method of each class with a program start, as [[MoveMainMethodsToGlobalCode]] moves them to
    *    global scripts (`static void main(String[])`, else a static parameterless `main`; an instance `main` never
    *    counts), in source order.
    *  - Python: at most one, the function its module code starts: its last statement besides comments and imports (on
    *    the Normalized layer, where a main guard is module code) calls a module function `main()` or the `main` of a
    *    module class (`Main.main()`) without arguments.
    *
    * Kept per program; the trees come from the cached Parsed and Normalized layers, the definitions from the modules'
    * views ([[Pipelines.definitionPaths]]).
    */
  private[conversion] val step: SyncPipeline[RawProgram, Vector[MainEntry]] = new SyncPipeline[RawProgram, Vector[MainEntry]] {
    override val steps: Vector[PipelineStepInfo] =
      (Pipelines.parse.steps ++ Pipelines.python.normalize.steps ++ Pipelines.definitionPaths.steps).distinct :+ info

    override def apply(raw: RawProgram): PipelineResult[Vector[MainEntry]] =
      Pipeline.continue(Pipelines.parse(raw)) { parsed =>
        val starts: PipelineResult[Vector[ParsedAstElement]] = parsed match {
          case ParsedProgram.Java(read) =>
            PipelineResult.Succeeded(MoveMainMethodsToGlobalCode[Parsed]().starts(read.program).map(_._2))
          case ParsedProgram.Python(read) => Pipelines.python.normalize(read).map(normalized => pythonStart(normalized.program).toVector)
        }
        Pipeline.continue(starts)(found => Pipelines.definitionPaths(raw).map(definitions =>
          found.flatMap(function => definitions.get(function.origin.module).map { (kind, defined) =>
            val offset = function.span.start
            val path = StructurePath.at(defined, kind, offset)
            val span = defined.find(entry => entry.path == path && entry.span.contains(offset)).fold(function.span)(_.span)
            val text = parsed.source.texts(function.origin.module)
            val signature = function match {
              case java: JavaMethodDef[?] => java.signature.start
              case python: PythonFunctionDef[?] => SourceText.indentationStart(text, python.signature.start)
              case _ => span.start
            }
            MainEntry(path, function.origin.module, SourceLines(text).span(signature, span.end))
          })))
      }
  }.cached(Some(32))

  private val startInfo = PipelineStepInfo("start-at-main", PipelineLayer.BeExpression, "Start at the chosen main method",
    "Bei der gewählten main-Methode starten", "Démarrer à la méthode main choisie")

  /** A state of Java or Python modules as the shared tree ([[StateConversion.reading]]) started at its main method
    * `main` ([[step]]) instead of its first one ([[EntryFunction.startingAt]]); fails for a main the program does not
    * have.
    */
  private[conversion] val starting: SyncPipeline[(ProgrammingStateTextBased, StructurePath), ProgrammingStateBeExpression] =
    new SyncPipeline[(ProgrammingStateTextBased, StructurePath), ProgrammingStateBeExpression] {
      override val steps: Vector[PipelineStepInfo] = ((step.steps :+ startInfo) ++ StateConversion.reading.steps).distinct

      override def apply(input: (ProgrammingStateTextBased, StructurePath)): PipelineResult[ProgrammingStateBeExpression] = {
        val (state, main) = input
        Pipeline.continue(step(state.raw))(mains => Pipeline.continue(PipelineResult.of(startInfo,
          Option(mains.indexWhere(_.path == main)).filter(_ >= 0).fold[StepResult[Int]](StepResult.Failed(PipelineDiagnostic(PipelineMessage(
            s"The program has no main method ${main.label}.", s"Das Programm hat keine main-Methode ${main.label}.", s"Le programme n’a pas de méthode main ${main.label}."))))(StepResult.Succeeded(_))))(index =>
          StateConversion.reading(state).map(_.program).map(program => program.expression match {
            case start: BeStartProgram => program.copy(expression = EntryFunction.startingAt(start, BeEntityName.fromCodeString(JavaToNeutral.startName(index)),
              JavaToNeutral.firstStartNames.map(BeEntityName.fromCodeString)))
            case _ => program
          })))
      }
    }

  /** The function Python's module code starts, if it starts one (see [[step]]). */
  private def pythonStart(program: Program[PythonModule[Normalized]]): Option[PythonFunctionDef[Normalized]] = {
    val statements = program.globalCode.flatMap(_.statements)

    def main(in: Seq[PythonStatement[Normalized]]) = in.collect { case function: PythonFunctionDef[Normalized] if function.name == "main" => function }.lastOption

    statements.filterNot {
      case _: PythonComment[?] | _: PythonImport[?] | _: PythonImportFrom[?] => true
      case _ => false
    }.lastOption.flatMap {
      case PythonExpressionStatement(_, PythonCall(_, PythonName(_, "main"), arguments)) if arguments.isEmpty => main(statements)
      case PythonExpressionStatement(_, PythonCall(_, PythonAttribute(_, PythonName(_, owner), "main"), arguments)) if arguments.isEmpty =>
        statements.collect { case definition: PythonClassDef[Normalized] if definition.name == owner => definition }.lastOption
          .flatMap(definition => main(definition.members))
      case _ => None
    }
  }
}
