package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{AppliedPattern, PatternInfo, PipelineDiagnostic, PipelineMessage, SameTypePattern}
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
    protected def replaced(block: BlockLike): Option[(BlockLike, LanguageMap[HumanLanguage])]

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

    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "A variable reporter reportGetVar becomes the variable block it reads.",
      "Ein Variablen-Reporter reportGetVar wird der Variablenblock, den er liest.", "Un rapporteur de variable reportGetVar devient le bloc de variable qu’il lit.")

    override protected def replaced(block: BlockLike): Option[(BlockLike, LanguageMap[HumanLanguage])] = block match {
      case PrimitiveBlock(Some("reportGetVar"), variable, inputs, comment) =>
        val name = variable.filter(_.trim.nonEmpty).orElse(inputs.collectFirst { case Literal(text) if text.trim.nonEmpty => text.trim }).getOrElse("x")
        Some(PrimitiveBlock(None, Some(name), Vector.empty, comment) -> PipelineMessage(s"reportGetVar $name becomes the variable block $name.",
          s"reportGetVar $name wird der Variablenblock $name.", s"reportGetVar $name devient le bloc de variable $name."))
      case _ => None
    }
  }

  /** Adjusted: `say … for … secs` and `think … for … secs` say and think without waiting; the shared form has no time.
    * Relevant: written back, the block has no duration.
    */
  object TimedSpeech extends BlockPattern {
    override val id: String = "snap-timed-speech"

    override val relevant: Boolean = true

    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "A say or think block with a duration becomes the block without one; the shared form has no time.",
      "Ein Sage- oder Denke-Block mit Dauer wird der Block ohne Dauer; die gemeinsame Form kennt keine Zeit.", "Un bloc dire ou penser avec une durée devient le bloc sans durée ; la forme commune n’a pas de temps.")

    private val untimed = Map("doSayFor" -> ("bubble", "say … for … secs", "say …", "sage … für … Sek.", "sage …"),
      "doThinkFor" -> ("doThink", "think … for … secs", "think …", "denke … für … Sek.", "denke …"))

    override protected def replaced(block: BlockLike): Option[(BlockLike, LanguageMap[HumanLanguage])] = block match {
      case primitive@PrimitiveBlock(Some(selector), _, inputs, _) if untimed.contains(selector) =>
        val (replacement, timed, plain, timedGerman, plainGerman) = untimed(selector)
        Some(primitive.copy(selector = Some(replacement), inputs = inputs.take(1)) -> PipelineMessage(
          s"'$timed' becomes '$plain'; its duration is dropped.", s"'$timedGerman' wird '$plainGerman'; seine Dauer entfällt.", s"'$timed' devient '$plain' ; sa durée est abandonnée."))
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

    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "A comparison of more than two values, a < b < c, becomes (a < b) and (b < c).",
      "Ein Vergleich von mehr als zwei Werten, a < b < c, wird (a < b) und (b < c).", "Une comparaison de plus de deux valeurs, a < b < c, devient (a < b) et (b < c).")

    private val comparisons = Set("reportVariadicLessThan", "reportVariadicGreaterThan", "reportVariadicEquals",
      "reportVariadicLessThanOrEquals", "reportVariadicGreaterThanOrEquals", "reportVariadicNotEquals")

    override protected def replaced(block: BlockLike): Option[(BlockLike, LanguageMap[HumanLanguage])] = block match {
      case primitive@PrimitiveBlock(Some(selector), _, Vector(ListLiteral(items)), _) if comparisons(selector) && items.size > 2 =>
        val pairs = items.sliding(2).toVector.map(pair => NestedBlock(PrimitiveBlock(Some(selector), inputs = Vector(ListLiteral(pair)))))
        Some(primitive.copy(selector = Some("reportVariadicAnd"), inputs = Vector(ListLiteral(pairs))) -> PipelineMessage(
          s"The comparison '$selector' of ${items.size} values becomes an 'and' of the ${items.size - 1} neighbouring pairs.",
          s"Der Vergleich '$selector' von ${items.size} Werten wird ein 'und' der ${items.size - 1} benachbarten Paare.", s"La comparaison '$selector' de ${items.size} valeurs devient un 'et' des ${items.size - 1} paires voisines."))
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

    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "The definitions of the helper blocks for shared operations (text split, …) are dropped; their calls are the operations.",
      "Die Definitionen der Hilfsblöcke für gemeinsame Operationen (text split, …) entfallen; ihre Aufrufe sind die Operationen.", "Les définitions des blocs auxiliaires pour les opérations communes (découper un texte, …) sont abandonnées ; leurs appels sont les opérations.")

    private def helpers(project: Project): Vector[CustomBlockDefinition] =
      project.scenes.flatMap(_.customBlocks.filter(block => SnapIntrinsicBlocks.owns(block.spec)))

    override def matchesPattern(ast: SnapProgram[Normalized]): Boolean = helpers(ast.project).nonEmpty

    override protected def astWithReplacement(in: SnapProgram[Normalized]): SnapProgram[Normalized] =
      in.withProject(SnapUnsupported.withoutIntrinsicHelpers(in.project))

    override def applications(ast: SnapProgram[Normalized]): Seq[PipelineDiagnostic] = helpers(ast.project).map(helper =>
      AppliedPattern.unlocated(info, PipelineMessage(s"The definition of the helper block '${helper.spec}' is dropped; its calls are the operation.",
        s"Die Definition des Hilfsblocks '${helper.spec}' entfällt; seine Aufrufe sind die Operation.", s"La définition du bloc auxiliaire '${helper.spec}' est abandonnée ; ses appels sont l’opération.")))
  }

  /** Adjusted: a block without a shared form, which makes the whole project unsupported ([[AdjustSnapUnsupported]]).
    * Relevant: the project cannot be converted at all.
    */
  val unsupportedBlock: PatternInfo = PatternInfo("snap-unsupported-block", relevant = true,
    "A block without a shared form is reported with its reason; a project with one has no shared form.",
    "Ein Block ohne gemeinsame Form wird mit seinem Grund gemeldet; ein Projekt mit einem solchen hat keine gemeinsame Form.", "Un bloc sans forme commune est signalé avec sa raison ; un projet qui en contient un n’a pas de forme commune.")

  /** Lowered: the green-flag scripts are one program, their commands in the project's order ([[SnapProgramLayout]]);
    * the canvas layout keeps them apart for Snap. Relevant: Snap runs them at the same time, the program one after
    * another.
    */
  val greenFlagScriptsInOrder: PatternInfo = PatternInfo("snap-green-flag-scripts-in-order", relevant = true,
    "Several green-flag scripts become one program that runs them one after another; Snap runs them at the same time.",
    "Mehrere Grüne-Flagge-Skripte werden ein Programm, das sie nacheinander ausführt; Snap führt sie gleichzeitig aus.", "Plusieurs scripts du drapeau vert deviennent un programme qui les exécute l’un après l’autre ; Snap les exécute en même temps.")

  /** [[greenFlagScriptsInOrder]] applied to a project with `scripts` green-flag scripts, if several. */
  def greenFlagScriptsRunInOrder(scripts: Int): Option[PipelineDiagnostic] = Option.when(scripts > 1)(AppliedPattern.unlocated(greenFlagScriptsInOrder,
    PipelineMessage(s"The $scripts green-flag scripts run one after another, in the project's order; Snap runs them at the same time.",
      s"Die $scripts Grüne-Flagge-Skripte laufen nacheinander, in der Reihenfolge des Projekts; Snap führt sie gleichzeitig aus.", s"Les $scripts scripts du drapeau vert s’exécutent l’un après l’autre, dans l’ordre du projet ; Snap les exécute en même temps.")))
}
