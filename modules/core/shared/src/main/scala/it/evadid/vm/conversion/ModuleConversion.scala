package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.{English, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSingleLineComment}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeNamedFunction}
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.conversion.writing.{LanguageWriter, PartRole, WrittenPart}
import it.evadid.vm.conversion.project.{ModuleId, SourceKind, TextBasedProgramModule}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased}
import scala.util.Try

/** The routes that change the modules of a text-based state ([[ProgrammingStateConverter.convertModule]],
  * [[ProgrammingStateConverter.mergeModules]], [[ProgrammingStateConverter.normalization]]): each converts with the routes of whole states and places the one module
  * the target language's writer wrote ([[written]]).
  */
private[conversion] object ModuleConversion {
  private val moduleInfo = PipelineStepInfo("module-language", PipelineLayer.Writing)

  private val mergeInfo = PipelineStepInfo("modules-merge", PipelineLayer.Writing)

  private val apartInfo = PipelineStepInfo("modules-apart", PipelineLayer.Writing)

  private def noTextModule(language: ProgrammingLanguage): MessageText =
    Messages("NoTextModule", Messages.code(language.toString))

  /** The one module a conversion to a text language wrote, under the id `placed` gives its kind; `None` for a state of
    * another form (a language without text modules).
    */
  private def written(converted: ProgrammingState, placed: SourceKind => ModuleId): Option[TextBasedProgramModule] = converted match {
    case ProgrammingStateTextBased(Vector(module), _) => Some(module.copy(id = placed(module.format.kind)))
    case _ => None
  }

  /** One module of a text-based state converted to a language: the module read alone with the state's dependencies
    * ([[ConvertibleReading.converting]] of the module as raw text), its text replaced by its conversion under the same
    * path with the target's extension; the other modules stay as they are. The dependencies are those of the whole result.
    */
  val converting: SyncPipeline[(ProgrammingStateTextBased, ModuleId, ProgrammingLanguage), ConvertedState] =
    new SyncPipeline[(ProgrammingStateTextBased, ModuleId, ProgrammingLanguage), ConvertedState] {
      override val steps: Vector[PipelineStepInfo] = ConvertibleReading.converting.steps :+ moduleInfo

      override def apply(input: (ProgrammingStateTextBased, ModuleId, ProgrammingLanguage)): PipelineResult[ConvertedState] = {
        val (state, id, language) = input
        state.modules.find(_.id == id).fold[PipelineResult[ConvertedState]](PipelineResult.Failed(moduleInfo, Diagnostic.failure(DiagnosticKind.Notice, Messages("NoModule", Messages.code(id.name))))) { module =>
          Pipeline.continue(ConvertibleReading.converting((module, language, state.availableDependencies))) { converted =>
            written(converted.state, id.withKind).fold(PipelineResult.Failed(moduleInfo, Diagnostic.failure(DiagnosticKind.Notice, noTextModule(language), None))) { replaced =>
              val result = state.copy(modules = state.modules.map(found => if found.id == id then replaced else found),
                availableDependencies = state.availableDependencies ++ converted.dependencies)
              PipelineResult.of(moduleInfo, Try(result.raw).fold(error => StepResult.Failed(StepFailure.of(error)),
                _ => StepResult.Succeeded(ConvertibleReading.yielded(result, state.availableDependencies))))
            }
          }
        }
      }
    }

  /** All modules of a text-based state (of one or several languages) as one module of `language` (Java or Python), as
    * a view of the whole program as one text needs it: the modules read to the shared tree as one program and written
    * once by `language`'s writer ([[StateConversion.rewritten]]); no module is converted to another language on its own.
    * Modules of definitions only (classes, functions, comments) are read first, as modules the program imports, the
    * others after them in the program's order, so the merged program runs as the modules did. The result keeps the path
    * of the first module of `language` (else the first module's, with the target's extension) and the state's
    * dependencies; a notice names the merge, the writer's patterns report what writing changes. A program of one module
    * of `language` stays as it is. A class, a variable, or a function of the same number of parameters, that several modules define
    * fails the merge with their names and modules: no definition is dropped or renamed, the student renames one first.
    */
  val merging: SyncPipeline[(ProgrammingStateTextBased, ProgrammingLanguage), ConvertedState] =
    new SyncPipeline[(ProgrammingStateTextBased, ProgrammingLanguage), ConvertedState] {
      override val steps: Vector[PipelineStepInfo] = Pipelines.textLanguages.flatMap(StateConversion.rewritten(_).steps).distinct :+ mergeInfo

      override def apply(input: (ProgrammingStateTextBased, ProgrammingLanguage)): PipelineResult[ConvertedState] = {
        val (state, language) = input

        def failed(message: MessageText) = PipelineResult.Failed(mergeInfo, Diagnostic.failure(DiagnosticKind.Notice, message))

        if !Pipelines.textLanguages.contains(language) then failed(noTextModule(language))
        else if state.modules.size == 1 && state.associatedLanguage == language then
          PipelineResult.Succeeded(ConvertibleReading.yielded(state, state.availableDependencies))
        else {
          // Each module's definitions as it reads alone; what reading reports is reported once, by reading all together.
          val alone = readAlone(state)
          val clashing = clashes(alone)
          if clashing.nonEmpty then failed(Messages("ModulesClash", Messages.code(clashing.mkString(", "))))
          else {
            val parts = ProgrammingStateTextBased(ordered(alone), state.availableDependencies)
            val target = state.modules.find(_.format.kind.language == language)
            Pipeline.continue(StateConversion.rewritten(language)(parts)) { converted =>
              written(converted, kind => target.fold(state.modules.head.id.withKind(kind))(_.id)).fold(failed(noTextModule(language))) { into =>
                val result = ProgrammingStateTextBased(Vector(into), state.availableDependencies ++ converted.availableDependencies)
                val merged = state.modules.map(_.id.name).filterNot(_ == into.id.name).mkString(", ")
                PipelineResult.of(mergeInfo, StepResult.Succeeded(ConvertibleReading.yielded(result, state.availableDependencies), Vector(Diagnostic.notice({
                  val args = Seq(Messages.code(merged), Messages.code(into.id.name), Messages.code(language.toString))
                  if target.isEmpty then Messages("ModulesWrittenAs", args *) else Messages("ModulesMergedInto", args *)
                }))))
              }
            }
          }
        }
      }
    }

  /** A state of one language written again in it, each module by itself, kept per state: the modules are read to the
    * shared tree as one program, so that names fit, then told apart as the language's modules see each other
    * ([[ModuleScope]]: [[classesApart]], [[statementsApart]]). Fails where that is not possible, also where several
    * modules define a class, function or variable of one name, which one program cannot tell apart.
    */
  val rewriting: SyncPipeline[ProgrammingStateTextBased, ProgrammingStateTextBased] = new SyncPipeline[ProgrammingStateTextBased, ProgrammingStateTextBased] {
    override val steps: Vector[PipelineStepInfo] = Pipelines.textLanguages.flatMap(StateConversion.rewritten(_).steps).distinct :+ apartInfo

    override def apply(state: ProgrammingStateTextBased): PipelineResult[ProgrammingStateTextBased] = {
      val language = state.associatedLanguage
      val scope = LanguageProfile.of(language).map(_.moduleScope)

      def connected(written: Vector[TextBasedProgramModule]): PipelineResult[Vector[TextBasedProgramModule]] = scope match {
        case Some(ModuleScope.Own(connected)) => connected(state.modules, written).fold(notApart)(PipelineResult.Succeeded(_))
        case _ => PipelineResult.Succeeded(written)
      }

      if state.modules.size == 1 then Pipeline.continue(StateConversion.rewritten(language)(state)) {
        case text: ProgrammingStateTextBased =>
          connected(state.modules.zip(text.modules).map((module, written) => written.copy(id = module.id))).map(_ => text)
        case _ => notApart
      }
      else {
        val alone = readAlone(state)
        if clashes(alone).nonEmpty then notApart
        else Pipeline.continue(StateConversion.reading(state.copy(modules = ordered(alone)))) { read =>
          val apart = scope match {
            case Some(_: ModuleScope.Own) => Pipeline.continue(statementsApart(read, state))(connected)
            case _ => classesApart(read, state, alone)
          }
          apart.map(modules => state.copy(modules = modules))
        }
      }
    }
  }.cached(Some(32))

  /** `read`, the program of `state`, written by its language's writer, each class in the module that defines it and the rest in the one module that
    * holds code outside classes.
    */
  private def classesApart(read: ReadState, state: ProgrammingStateTextBased, alone: Vector[(TextBasedProgramModule, Option[BeExpression])])
  : PipelineResult[Vector[TextBasedProgramModule]] = {
    val homes = alone.flatMap((module, program) => program.toVector.flatMap(topLevel).collect {
      case owner: BeDefineClass => owner.name -> module.id
      case BeExpressionUnsupported.OfClass(name) => name -> module.id
    }).toMap
    val others = alone.filter(_._2.exists(topLevel(_).exists(statement => !ModuleLayout.isClass(statement) && !statement.isInstanceOf[BeSingleLineComment]))).map(_._1.id)
    LanguageWriter.forKind(alone.head._1.format.kind).fold(notApart)(writer => Pipeline.continue(writer.written(English)(read.program)) { written =>
      val placed = written.parts.groupBy {
        case WrittenPart(PartRole.ClassDefinition(name), _, _, _) => homes.get(name).orElse(others.headOption)
        case _ => others.headOption
      }
      if others.size > 1 || placed.contains(None) then notApart
      else PipelineResult.Succeeded(state.modules.map(module => module.copy(text = placed.get(Some(module.id)).fold("")(writer.module(written, _)))))
    })
  }

  /** `read`, the program of `state`, written module by module, each of its statements in the module reading found it in
    * ([[ReadProgram.sourceOrigins]]).
    */
  private def statementsApart(read: ReadState, state: ProgrammingStateTextBased): PipelineResult[Vector[TextBasedProgramModule]] = {
    val placed = topLevel(read.program.expression).map(statement =>
      read.reading.flatMap(_.sourceOrigins.get(SourceIdentity(statement))).map(_.module -> statement))
    val statements = placed.flatten.groupMap(_._1)(_._2)
    if placed.exists(_.isEmpty) then notApart
    else state.modules.foldLeft[PipelineResult[Vector[TextBasedProgramModule]]](PipelineResult.Succeeded(Vector.empty)) { (done, module) =>
      Pipeline.continue(done)(sofar => (statements.get(module.id), LanguageWriter.forKind(module.format.kind)) match {
        case (None, _) => PipelineResult.Succeeded(sofar :+ module.copy(text = ""))
        case (_, None) => notApart
        case (Some(part), Some(writer)) =>
          writer.written(English, partOf = Some(read.program.expression))(ProgrammingStateBeExpression(BeStartProgram(BeSequence.optionalBody(part.toList)),
            state.availableDependencies)).map(written => sofar :+ module.copy(text = writer.whole(written)))
      })
    }
  }

  private def notApart: PipelineResult.Failed =
    PipelineResult.Failed(apartInfo, Diagnostic.failure(DiagnosticKind.Notice, Messages("ModulesNotApart")))

  /** The classes, variables, and functions of the same number of parameters, that several modules define, with their modules. */
  private def clashes(alone: Vector[(TextBasedProgramModule, Option[BeExpression])]): Vector[String] =
    alone.flatMap((module, read) => read.toVector.flatMap(definitions).map((key, name) => (key, name, module.id.name)))
      .groupBy(_._1).values.filter(_.map(_._3).distinct.size > 1).toVector
      .map(found => s"${found.head._2} (${found.map(_._3).distinct.mkString(", ")})").sorted

  /** The modules of `state` in the order the program runs them: modules of definitions only (classes, functions,
    * comments) first, as modules the program imports, the others after them in the program's order. Merging writes
    * them in this order ([[merging]]); Pyodide runs Python of several modules as written in it
    * ([[it.evadid.vm.execution.RunnableProgram.writtenPython]]).
    */
  def runOrder(state: ProgrammingStateTextBased): Vector[TextBasedProgramModule] =
    if state.modules.size < 2 then state.modules else ordered(readAlone(state))

  /** Each module of `state` with its tree as it reads alone with the state's dependencies, none where it cannot be read. */
  private def readAlone(state: ProgrammingStateTextBased): Vector[(TextBasedProgramModule, Option[BeExpression])] =
    state.modules.map(module => module -> StateConversion.reading(ProgrammingStateTextBased(Vector(module),
      state.availableDependencies)).toOption.map(_.program.expression))

  private def ordered(alone: Vector[(TextBasedProgramModule, Option[BeExpression])]): Vector[TextBasedProgramModule] = {
    val (imported, others) = alone.partition(_._2.exists(definitionsOnly))
    (imported ++ others).map(_._1)
  }

  /** The top-level statements of a read program. */
  private def topLevel(program: BeExpression): Seq[BeExpression] = program match {
    case BeStartProgram(Some(BeSequence(statements, _))) => statements
    case BeSequence(statements, _) => statements
    case _ => Nil
  }

  /** The classes, functions and variables a read program defines at its top level, by name (a function with its number of
    * parameters, as overloads differ), each spelled for the student.
    */
  private def definitions(program: BeExpression): Map[(String, Int), String] = topLevel(program).flatMap {
    case definition: BeDefineClass =>
      val name = definition.name.spelling(English)
      Seq((name, -1) -> name)
    case definition: BeNamedFunction =>
      val name = definition.signature.name.spelling(English)
      Seq((name, definition.signature.inputs.size) -> s"$name()")
    case statement => (ModuleLayout.assigned(statement) ++ Option(statement).collect { case variable: BeDefineVariable => variable }).map { variable =>
      val name = ModuleLayout.name(variable)
      (name, -1) -> name
    }
  }.toMap

  /** Whether a read program holds only definitions (classes, functions, comments) at its top level. */
  private def definitionsOnly(program: BeExpression): Boolean = topLevel(program).forall {
    case _: BeDefineClass | _: BeDefineFunction | _: BeSingleLineComment => true
    case _ => false
  }
}
