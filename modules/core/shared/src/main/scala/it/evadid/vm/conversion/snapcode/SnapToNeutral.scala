package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{CustomBlockDefinition, PrimitiveBlock, Project}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.workbook.interactions.programming.state.{VariableConfig, VariablePosition}
import it.evadid.workbook.interactions.programming.state.snap.{SnapCanvasLayout, SnapCanvasScript}

/** Snap's lowering to the neutral layer: a project (with its meta information) becomes a [[NeutralProgram]] and the
  * canvas layout of its scripts. Custom blocks become functions ([[SnapDefinitionLowering]]), blocks statements and
  * values ([[SnapBlockLowering]]), the scripts a program with an entry function ([[SnapProgramLayout]]), and members
  * named `Owner.member` static classes ([[SnapStaticClasses]]). Snap's variables are untyped: types the meta information
  * lacks come from the values the program assigns ([[SnapVariableTypes]]), in a few passes, as a value that reads a
  * variable typed in one pass is typed in the next.
  */
private[vm] object SnapToNeutral {
  final case class Lowered(program: NeutralProgram, canvasLayout: SnapCanvasLayout, typeConstraints: Vector[SnapTypeConstraints.Definition])

  /** Passes that type the variables whose values became typed. */
  private val TypingPasses = 4

  def apply(input: SnapProgram[it.evadid.vm.conversion.layer.Phase.Adjusted]): Lowered = {
    val project = input.project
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
    // Snap shows no visibility; the project's meta information keeps it.
    lowered.copy(program = it.evadid.vm.conversion.neutral.NeutralTree.withVisibility(
      SnapStaticClasses(lowered.program, name => types.getOrElse(name.trim, it.evadid.vm.types.BeDataType.AnyType)))(
      it.evadid.vm.code.defining.BeVisibility.lookup(project.meta.visibilities)))
  }

  private def once(project: Project): (Lowered, SnapValueTypes) = {
    val definitions = project.customDefinitions.toList
    val signatures = definitions.map(definition => SnapDefinitionLowering.signature(definition, project.functionTypes(definition))).toMap
    val results = definitions.flatMap(definition => SnapDefinitionLowering.callResult(definition, project.functionTypes(definition))
      .map((SnapDefinitionLowering.name(definition), SnapDefinitionLowering.arity(definition)) -> _)).toMap
    val types = SnapValueTypes(Map.empty, results).withVariables(project.variableTypes)
    val blocks = SnapBlockLowering(signatures, types)
    val prepared = definitions.map(definition =>
      SnapDefinitionLowering.lowered(definition, project.functionTypes(definition), blocks, types))
    val functions = definitions.zip(prepared).map((definition, read) => SnapProgramLayout.Definition(
      read.function, SnapDefinitionLowering.ownNames(definition).map(SnapValueTypes.key)))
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
    (Lowered(SnapProgramLayout(project, functions, scripts.map(_._2)), layout, prepared.toVector), types)
  }
}
