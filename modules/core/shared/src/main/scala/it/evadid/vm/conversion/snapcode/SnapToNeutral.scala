package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.{CustomBlockDefinition, PrimitiveBlock, Project}
import it.evadid.vm.conversion.neutral.{NeutralProgram, NeutralStatement, NeutralTree}
import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.vm.state.SnapStateMetaInformation
import it.evadid.vm.state.snap.{SnapCanvasLayout, SnapCanvasScript}
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.layer.Phase

/** Snap's lowering to the neutral layer: a project (with its meta information) becomes a [[NeutralProgram]] and the
  * canvas layout of its scripts. Custom blocks become functions ([[SnapDefinitionLowering]]), blocks statements and
  * values ([[SnapBlockLowering]]), the scripts a program with an entry function ([[SnapProgramLayout]]), and members
  * named `Owner.member` static classes ([[SnapStaticClasses]]). Snap's variables are untyped: they are lowered as
  * written, with the types the meta information declares, and the inference types the rest
  * ([type inference](../../../../../../../../../docs/type-inference.md), step 4).
  */
private[vm] object SnapToNeutral {
  final case class Lowered(program: NeutralProgram, canvasLayout: SnapCanvasLayout)

  def apply(input: SnapProgram[Phase.Adjusted]): Lowered = {
    val lowered = this.lowered(input.project, input.meta)
    val types = SnapMetaHeader.typedVariables(input.meta)
    // Snap shows no visibility; the project's meta information keeps it.
    lowered.copy(program = NeutralTree.withVisibility(SnapStaticClasses(lowered.program, name => types.get(name.trim)))(
      BeVisibility.lookup(input.meta.visibilities)))
  }

  private def lowered(project: Project, meta: SnapStateMetaInformation): Lowered = {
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
      read, SnapDefinitionLowering.ownNames(definition).map(SnapValueTypes.key), SnapBlockLowering.commentLines(definition.comment)))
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
    Lowered(SnapProgramLayout(project, meta, functions, scripts.map(_._2)), layout)
  }
}
