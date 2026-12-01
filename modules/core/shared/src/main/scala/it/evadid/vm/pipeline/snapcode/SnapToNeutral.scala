package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{CustomBlockDefinition, PrimitiveBlock, Project}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.workbook.interactions.programming.state.{VariableConfig, VariablePosition}
import it.evadid.workbook.interactions.programming.state.snap.{SnapCanvasLayout, SnapCanvasScript, SnapModuleBlocks}

/** Snap's lowering to the neutral layer: a project (with its meta information) becomes a [[NeutralProgram]] and the
  * canvas layout of its scripts. Custom blocks become functions ([[SnapDefinitionLowering]]), blocks statements and
  * values ([[SnapBlockLowering]]), the scripts a program with an entry function ([[SnapProgramLayout]]), and members
  * named `Owner.member` static classes ([[SnapStaticClasses]]). Snap's variables are untyped: types the meta information
  * lacks come from the values the program assigns ([[SnapVariableTypes]]), in a few passes, as a value that reads a
  * variable typed in one pass is typed in the next.
  */
object SnapToNeutral {
  final case class Lowered(program: NeutralProgram, canvasLayout: SnapCanvasLayout)

  /** Passes that type the variables whose values became typed. */
  private val TypingPasses = 4

  def apply(loaded: Project): Lowered = {
    val project = withoutModuleLibraries(loaded)
    def typed(project: Project, passes: Int): (Project, Lowered) = {
      val (lowered, types) = once(project)
      val inferred = SnapVariableTypes.assigned(lowered.program, project, types)
      if inferred.isEmpty || passes == 0 then (project, lowered)
      else typed(project.copy(meta = project.meta.copy(variables = project.meta.variables ++ inferred.map((name, dataType) =>
        name -> VariableConfig(BeEntityName.fromCodeString(name), dataType,
          project.meta.variables.get(name).fold(VariablePosition.Program)(_.position))))), passes - 1)
    }
    val (typedProject, lowered) = typed(project, TypingPasses)
    val types = typedProject.variableTypes
    lowered.copy(program = SnapStaticClasses(lowered.program, name => types.getOrElse(name.trim, it.evadid.vm.types.BeDataType.AnyType)))
  }

  /** The project without predefined module blocks' definitions and data variables: their calls bind to the module
    * functions instead (see [[SnapModuleBlocks]]).
    */
  def withoutModuleLibraries(project: Project): Project = {
    def definitions(blocks: Vector[CustomBlockDefinition]) = blocks.filter(block => SnapModuleBlocks.bySpec(block.spec).isEmpty)
    def variables(values: Vector[TurtleStitchProgramModel.Variable]) = values.filterNot(variable => SnapModuleBlocks.isDataVariable(variable.name))
    project.copy(scenes = project.scenes.map(scene => scene.copy(customBlocks = definitions(scene.customBlocks),
      variables = variables(scene.variables), stage = scene.stage.copy(variables = variables(scene.stage.variables)))))
  }

  private def once(project: Project): (Lowered, SnapValueTypes) = {
    val definitions = project.customDefinitions.toList
    val signatures = SnapDefinitionLowering.moduleSignatures ++
      definitions.map(definition => SnapDefinitionLowering.signature(definition, project.functionTypes(definition)))
    val results = definitions.flatMap(definition => SnapDefinitionLowering.callResult(definition, project.functionTypes(definition))
      .map(SnapDefinitionLowering.name(definition) -> _)).toMap
    val types = SnapValueTypes(Map.empty, results).withVariables(project.variableTypes)
    val blocks = SnapBlockLowering(signatures, types)
    val functions = definitions.map(definition => SnapProgramLayout.Definition(
      SnapDefinitionLowering.lowered(definition, project.functionTypes(definition), blocks, types),
      SnapDefinitionLowering.ownNames(definition).map(SnapValueTypes.key)))
    val scripts = project.scenes.flatMap(scene => scene.stage.scripts ++ scene.stage.sprites.flatMap(_.scripts)).map { script =>
      val hasReceiveGo = script.blocks.headOption.exists {
        case PrimitiveBlock(selector, _, _, _) => selector.contains("receiveGo")
        case _ => false
      }
      (script, SnapProgramLayout.Script(blocks.statements(script.blocks), hasReceiveGo))
    }
    val layout = SnapCanvasLayout(scripts.collect { case (script, lowered) if lowered.statements.nonEmpty =>
      SnapCanvasScript(script.x.map(_.round.toInt).getOrElse(156), script.y.map(_.round.toInt).getOrElse(66), lowered.statements.size, lowered.hasReceiveGo)
    })
    (Lowered(SnapProgramLayout(project, functions, scripts.map(_._2)), layout), types)
  }
}
