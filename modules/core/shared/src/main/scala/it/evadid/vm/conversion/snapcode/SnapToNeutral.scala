package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{CustomBlockDefinition, PrimitiveBlock, Project}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.neutral.{NeutralProgram, NeutralStatement}
import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.workbook.interactions.programming.state.{SnapStateMetaInformation, VariableConfig, VariablePosition}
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
    // The variables' types are the meta information's, with those the program's values give added pass by pass.
    def typed(meta: SnapStateMetaInformation, passes: Int): (SnapStateMetaInformation, Lowered) = {
      val (lowered, types) = once(project, meta)
      val inferred = SnapVariableTypes.assigned(lowered.program, project, SnapMetaHeader.typedVariables(meta), types)
      if inferred.isEmpty || passes == 0 then (meta, lowered)
      else typed(meta.copy(variables = meta.variables ++ inferred.map((name, dataType) =>
        name -> VariableConfig(BeEntityName.fromCodeString(name), dataType,
          meta.variables.get(name).fold(VariablePosition.Program)(_.position)))), passes - 1)
    }
    val (typedMeta, lowered) = typed(input.meta, TypingPasses)
    val types = SnapMetaHeader.typedVariables(typedMeta)
    // Snap shows no visibility; the project's meta information keeps it.
    lowered.copy(program = it.evadid.vm.conversion.neutral.NeutralTree.withVisibility(
      SnapStaticClasses(lowered.program, name => types.getOrElse(name.trim, it.evadid.vm.types.BeDataType.AnyType)))(
      it.evadid.vm.code.defining.BeVisibility.lookup(input.meta.visibilities)))
  }

  private def once(project: Project, meta: SnapStateMetaInformation): (Lowered, SnapValueTypes) = {
    val definitions = project.customDefinitions.toList
    def functionTypes(definition: CustomBlockDefinition) = SnapMetaHeader.blockTypes(meta, definition)
    val signatures = definitions.map(definition => SnapDefinitionLowering.signature(definition, functionTypes(definition))).toMap
    val results = definitions.flatMap(definition => SnapDefinitionLowering.callResult(definition, functionTypes(definition))
      .map((SnapDefinitionLowering.name(definition), SnapDefinitionLowering.arity(definition)) -> _)).toMap
    val types = SnapValueTypes(Map.empty, results).withVariables(SnapMetaHeader.typedVariables(meta))
    val blocks = SnapBlockLowering(signatures, types)
    val prepared = definitions.map(definition =>
      SnapDefinitionLowering.lowered(definition, functionTypes(definition), blocks, types))
    val functions = definitions.zip(prepared).map((definition, read) => SnapProgramLayout.Definition(
      read.function, SnapDefinitionLowering.ownNames(definition).map(SnapValueTypes.key), SnapBlockLowering.commentLines(definition.comment)))
    val scripts = project.scenes.flatMap(scene => scene.stage.scripts ++ scene.stage.sprites.flatMap(_.scripts)).map { script =>
      val hasReceiveGo = script.blocks.headOption.exists {
        case PrimitiveBlock(selector, _, _, _) => selector.contains("receiveGo")
        case _ => false
      }
      val hatComment = if hasReceiveGo then SnapBlockLowering.commentLines(script.blocks.head.comment) else Nil
      (script, SnapProgramLayout.Script(blocks.statements(script.blocks), hasReceiveGo, hatComment))
    }
    // A script's layout counts its commands, as the writer does; their comments are no commands.
    val layout = SnapCanvasLayout(scripts.flatMap { (script, lowered) =>
      val commands = lowered.statements.count(!_.isInstanceOf[NeutralStatement.Comment])
      Option.when(commands > 0)(SnapCanvasScript(script.x.map(_.round.toInt).getOrElse(156), script.y.map(_.round.toInt).getOrElse(66), commands,
        lowered.hasReceiveGo))
    })
    (Lowered(SnapProgramLayout(project, meta, functions, scripts.map(_._2)), layout, prepared.toVector), types)
  }
}
