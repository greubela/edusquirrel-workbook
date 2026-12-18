package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{AppliedPattern, PatternInfo, PipelineDiagnostic, Messages, SameTypePattern}
import it.evadid.vm.conversion.layer.Phase.Normalized
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel.*

/** Snap's reading patterns on its native blocks ([[SnapProgram]]). Blocks have no place in a text, so each application
  * is reported unlocated, naming the block it changes.
  */
private[snapcode] object SnapPatterns {
  /** `project` with every block of its scripts and block definitions replaced by `change`, nested blocks first. */
  def everyBlock(project: Project)(change: BlockLike => BlockLike): Project = {
    def block(value: BlockLike): BlockLike = change(value match {
      case primitive: PrimitiveBlock => primitive.copy(inputs = primitive.inputs.map(input))
      case custom: CustomBlockCall => custom.copy(inputs = custom.inputs.map(input))
    })

    def input(value: InputValue): InputValue = value match {
      case NestedBlock(nested) => NestedBlock(block(nested))
      case NestedScript(nested) => NestedScript(script(nested))
      case ListLiteral(items) => ListLiteral(items.map(input))
      case other => other
    }

    def script(value: Script): Script = value.copy(blocks = value.blocks.map(block))

    def definition(value: CustomBlockDefinition): CustomBlockDefinition = value.copy(body = value.body.map(script))

    project.copy(scenes = project.scenes.map(scene => scene.copy(customBlocks = scene.customBlocks.map(definition),
      primitiveBlocks = scene.primitiveBlocks.map(definition), stage = scene.stage.copy(blocks = scene.stage.blocks.map(definition),
        scripts = scene.stage.scripts.map(script), sprites = scene.stage.sprites.map(sprite =>
          sprite.copy(blocks = sprite.blocks.map(definition), scripts = sprite.scripts.map(script)))))))
  }

  /** A pattern replacing single blocks: `replaced` gives a block's replacement with the message reporting it. */
  sealed trait BlockPattern extends SameTypePattern[SnapProgram[Normalized]] {
    protected def replaced(block: BlockLike): Option[(BlockLike, MessageText)]

    override def matchesPattern(ast: SnapProgram[Normalized]): Boolean = ast.project.allBlocks.exists(replaced(_).nonEmpty)

    override protected def astWithReplacement(in: SnapProgram[Normalized]): SnapProgram[Normalized] =
      in.withProject(everyBlock(in.project)(block => replaced(block).fold(block)(_._1)))

    override def applications(ast: SnapProgram[Normalized]): Seq[PipelineDiagnostic] =
      ast.project.allBlocks.flatMap(replaced).map((_, message) => AppliedPattern.unlocated(info, message))
  }

  /** Normalized: `reportGetVar` naming its variable is the variable block (`<block var="name"/>`), as Snap saves it. Not
    * relevant: only the saved spelling changes; Snap shows the same variable block.
    */
  object VariableGetter extends BlockPattern {
    override val id: String = "snap-variable-getter"

    override val relevant: Boolean = false


    override protected def replaced(block: BlockLike): Option[(BlockLike, MessageText)] = block match {
      case PrimitiveBlock(Some("reportGetVar"), variable, inputs, comment) =>
        val name = variable.filter(_.trim.nonEmpty).orElse(inputs.collectFirst { case Literal(text) if text.trim.nonEmpty => text.trim }).getOrElse("x")
        Some(PrimitiveBlock(None, Some(name), Vector.empty, comment) -> Messages("SnapVariableGetter", "name" -> Messages.code(name)))
      case _ => None
    }
  }

  /** Adjusted: `say … for … secs` and `think … for … secs` say and think without waiting; the shared form has no time.
    * Relevant: written back, the block has no duration.
    */
  object TimedSpeech extends BlockPattern {
    override val id: String = "snap-timed-speech"

    override val relevant: Boolean = true


    /** Each timed block's untimed replacement, both named by their entries `Message-SnapBlock-<selector>`. */
    private val untimed = Map("doSayFor" -> "bubble", "doThinkFor" -> "doThink")

    override protected def replaced(block: BlockLike): Option[(BlockLike, MessageText)] = block match {
      case primitive@PrimitiveBlock(Some(selector), _, inputs, _) if untimed.contains(selector) =>
        val replacement = untimed(selector)
        Some(primitive.copy(selector = Some(replacement), inputs = inputs.take(1)) -> Messages("SnapTimedSpeech",
          "timed" -> Messages.text(Messages(s"SnapBlock-$selector")), "plain" -> Messages.text(Messages(s"SnapBlock-$replacement"))))
      case _ => None
    }
  }

  /** Adjusted: a comparison of more than two values compares each neighbouring pair, as Snap does
    * (`reportSequentialComparison`): `a < b < c` becomes `(a < b) and (b < c)`. Relevant: written back, the middle values
    * are compared twice, in two blocks.
    */
  object ComparisonChain extends BlockPattern {
    override val id: String = "snap-comparison-chain"

    override val relevant: Boolean = true


    private val comparisons = Set("reportVariadicLessThan", "reportVariadicGreaterThan", "reportVariadicEquals",
      "reportVariadicLessThanOrEquals", "reportVariadicGreaterThanOrEquals", "reportVariadicNotEquals")

    override protected def replaced(block: BlockLike): Option[(BlockLike, MessageText)] = block match {
      case primitive@PrimitiveBlock(Some(selector), _, Vector(ListLiteral(items)), _) if comparisons(selector) && items.size > 2 =>
        val pairs = items.sliding(2).toVector.map(pair => NestedBlock(PrimitiveBlock(Some(selector), inputs = Vector(ListLiteral(pair)))))
        Some(primitive.copy(selector = Some("reportVariadicAnd"), inputs = Vector(ListLiteral(pairs))) -> Messages("SnapComparisonChain", "selector" -> Messages.code(selector), "count" -> Messages.number(items.size),
          "pairs" -> Messages.number(items.size - 1)))
      case _ => None
    }
  }

  /** Adjusted: the definitions of the helper blocks Snap's writer adds for shared operations ([[SnapIntrinsicBlocks]]) are
    * dropped; reading takes their calls as the operations themselves. Not relevant: the writer adds them again for the
    * calls.
    */
  object IntrinsicHelperDefinitions extends SameTypePattern[SnapProgram[Normalized]] {
    override val id: String = "snap-intrinsic-helper-definitions"

    override val relevant: Boolean = false


    private def helpers(project: Project): Vector[CustomBlockDefinition] =
      project.scenes.flatMap(_.customBlocks.filter(block => SnapIntrinsicBlocks.owns(block.spec)))

    override def matchesPattern(ast: SnapProgram[Normalized]): Boolean = helpers(ast.project).nonEmpty

    override protected def astWithReplacement(in: SnapProgram[Normalized]): SnapProgram[Normalized] =
      in.withProject(SnapUnsupported.withoutIntrinsicHelpers(in.project))

    override def applications(ast: SnapProgram[Normalized]): Seq[PipelineDiagnostic] = helpers(ast.project).map(helper =>
      AppliedPattern.unlocated(info, Messages("SnapHelperDropped", "block" -> Messages.code(helper.spec))))
  }

  /** Adjusted: a block without a shared form, which makes the whole project unsupported ([[AdjustSnapUnsupported]]).
    * Relevant: the project cannot be converted at all.
    */
  val unsupportedBlock: PatternInfo = PatternInfo("snap-unsupported-block", relevant = true)

  /** Lowered: the green-flag scripts are one program, their commands in the project's order ([[SnapProgramLayout]]);
    * the canvas layout keeps them apart for Snap. Relevant: Snap runs them at the same time, the program one after
    * another.
    */
  val greenFlagScriptsInOrder: PatternInfo = PatternInfo("snap-green-flag-scripts-in-order", relevant = true)

  /** [[greenFlagScriptsInOrder]] applied to a project with `scripts` green-flag scripts, if several. */
  def greenFlagScriptsRunInOrder(scripts: Int): Option[PipelineDiagnostic] = Option.when(scripts > 1)(AppliedPattern.unlocated(greenFlagScriptsInOrder,
    Messages("SnapGreenFlagScriptsInOrder", "count" -> Messages.number(scripts))))
}
