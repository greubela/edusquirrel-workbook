package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic, BeReference}
import it.evadid.core.datastructures.language.AppLanguage.{English, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.naming.CodeRepresentationConfig
import it.evadid.vm.state.snap.{PaletteLayout, ProgrammingEditorPalette, SnapPalette, SnapPaletteCatalog, SnapBlockCatalog}
import it.evadid.vm.state.snap.SnapVocabulary.BlockCategory
import it.evadid.workbook.interactions.programming.ProgrammingEditorConfig

/** A primitive in the Snap palette.
  *
  * `id` is Snap's stable selector (for example `gotoXY`). It is also the value
  * persisted in the `s` attribute of the resulting `<block>` element. The
  * description may replace the visible native label. Underscores are expanded
  * to the corresponding native input type, so `go to x: _ y: _` keeps the two
  * numeric input morphs belonging to `gotoXY`. `isNew` labels the block in the palette as new to the exercise
  * ([[it.evadid.workbook.interactions.programming.ProgrammingEditorConfig]]'s `newCommands` and `newStructures`).
  */
case class LibraryBlock(id: String, snap_description_line: String, associatedExpression: BeExpression, isNew: Boolean = false)

/** One named, ordered and allow-listed palette tab. An empty tab is valid.
  *
  * `color` is the Snap category whose colour the tab takes (resolved at runtime from blockColor).
  * When `useNativeCategory` is true, the tab shows Snap's native blocks for that
  * color role instead of `selectableElements`.
  */
case class LibraryTab(
    id: String,
    name: String,
    selectableElements: Seq[LibraryBlock],
    color: BlockCategory = BlockCategory.Other,
    includeVariableControls: Boolean = false,
    includeMakeBlockButton: Boolean = false,
    useNativeCategory: Boolean = false
)

/** Visibility of the independently configurable parts of the embedded IDE.
  *
  * Snap calls the palette the library. `spriteControls` includes its scripts /
  * costumes / sounds headline, the sprite corral and the stage resize handle.
  * Thus the small, programming-only editor requested by most exercises is
  * `SnapEditorParts(headline = false, stage = false, spriteControls = false)`:
  * it contains the library and scripts workspace, but no costumes tab, project
  * menu, green flag, stage, or sprite controls.
  */
case class SnapEditorParts(
    headline: Boolean = true, // file saving etc
    palette: Boolean = true, // library
    libraryCategories: Boolean = true, //
    stage: Boolean = true, // executable area right
    spriteControls: Boolean = true // scripts / costumes / sound headline
)

/** Canvas bitmap dimensions are runtime geometry; presentation lives in CSS. */
case class SnapEditorVisuals(
    CanvasWidth: Int = 900,
    CanvasHeight: Int = 520
)

/** `groupByCategory` asks the editor to show the blocks of `libraryTabs` in Snap's own categories ([[groupedBy]]).
  * `interactions` limits right-click menus, running and other features to building the program by default.
  */
case class SnapCodeEditorConfig(
    parts: SnapEditorParts = SnapEditorParts(),
    interactions: SnapInteractions = SnapInteractions.Building,
    libraryTabs: Seq[LibraryTab] = Nil,
    codeRepresentation: CodeRepresentationConfig = CodeRepresentationConfig(Python, English, skipUnparsable = false),
    visuals: SnapEditorVisuals = SnapEditorVisuals(),
    groupByCategory: Boolean = false
):
  /** With `groupByCategory`, one tab per Snap category holding the tabs' blocks ([[SnapPalette.grouped]]), given the
    * category Snap stores for each selector (which also colors the block); Variables holds the buttons that create
    * variables and blocks.
    */
  def groupedBy(categoryOf: String => Option[String]): SnapCodeEditorConfig =
    if !groupByCategory then this
    else
      val blocks = libraryTabs.flatMap(_.selectableElements).distinctBy(_.id)
      val variableControls = libraryTabs.exists(_.includeVariableControls)
      val makeBlock = libraryTabs.exists(_.includeMakeBlockButton)
      val groups = SnapPalette.grouped(blocks, block => categoryOf(block.id).map(BlockCategory.fromXml), variableControls || makeBlock)
      copy(groupByCategory = false, libraryTabs = groups.map { (category, shown) =>
        LibraryTab(category.xml, category.xml.capitalize, shown, category,
          includeVariableControls = category == BlockCategory.Variables && variableControls,
          includeMakeBlockButton = category == BlockCategory.Variables && makeBlock)
      })

object SnapCodeEditorConfig:
  /** Snap's default palette buttons (lists/other live inside Variables). */
  val StandardSnapCategories: Seq[LibraryTab] = List(
    nativeTab("motion", "Motion", BlockCategory.Motion),
    nativeTab("looks", "Looks", BlockCategory.Looks),
    nativeTab("sound", "Sound", BlockCategory.Sound),
    nativeTab("pen", "Pen", BlockCategory.Pen),
    nativeTab("control", "Control", BlockCategory.Control),
    nativeTab("sensing", "Sensing", BlockCategory.Sensing),
    nativeTab("operators", "Operators", BlockCategory.Operators),
    nativeTab("variables", "Variables", BlockCategory.Variables)
  )

  /** Minimal configuration used by integration tests and manual smoke tests. */
  val Testing: SnapCodeEditorConfig = SnapCodeEditorConfig(
    parts = SnapEditorParts(
      headline = false,
      palette = true,
      libraryCategories = true,
      stage = false,
      spriteControls = false
    ),
    libraryTabs = SnapCodeEditorConfig.StandardSnapCategories
  )

  /** Native palette choices derived from shared permissions, never from an exercise-authored Snap selector list.
    * `groupedPalette` shows them in Snap's categories rather than one list ([[SnapCodeEditorConfig.groupedBy]]).
    */
  def forProgramming(config: ProgrammingEditorConfig): SnapCodeEditorConfig = {
    import it.evadid.workbook.interactions.programming.ProgramStructure
    import it.evadid.vm.code.defining.BeIntrinsic
    import it.evadid.vm.execution.turtle.TurtleOperations
    import it.evadid.vm.modules.RobotFunctionality
    import it.evadid.vm.conversion.dependencies.KnownDependencies
    import it.evadid.vm.code.defining.{BeFunctionSignature, BeReference}
    val functions = config.availableFunctions.map(_.signature)

    def commandSelectors(offered: Seq[BeFunctionSignature]): Seq[String] = {
      val turtleNames = offered.filter(_.intrinsic.contains(BeIntrinsic.Turtle)).map(_.name).toSet
      val turtle = SnapBlockCatalog.Primitives.filter(primitive =>
          primitive.operation.exists(operation => turtleNames(TurtleOperations.name(operation))))
        .map(_.snapSelector)
      val robot = offered.flatMap(RobotFunctionality.operation).map(_.snapSelector)
      val system = offered.flatMap(_.intrinsic).toSet
      turtle ++ robot ++ Seq(
        Option.when(system(BeIntrinsic.Print))("bubble"),
        Option.when(system(BeIntrinsic.PrintErr))("doThink")
      ).flatten
    }

    val library = Option.when(config.allowedDependencies.contains(KnownDependencies.fetchText) && config.allowedCommands.isEmpty)("reportURL").toSeq

    def structure(kind: ProgramStructure, selectors: Seq[String]): Seq[String] =
      if config.allowedStructures(kind) then selectors else Nil

    val structures = Seq(
      ProgramStructure.Repeat -> Seq("doRepeat"),
      ProgramStructure.Conditional -> Seq("doIf", "doIfElse"),
      ProgramStructure.WhileLoop -> Seq("doUntil"),
      ProgramStructure.ForLoop -> Seq("doFor"),
      ProgramStructure.ForEachLoop -> Seq("doForEach"),
      ProgramStructure.Return -> Seq("doStopThis", "doReport"),
      ProgramStructure.Operators -> SnapPaletteCatalog.OperatorSelectors,
      ProgramStructure.Variables -> SnapPaletteCatalog.VariableSelectors,
      ProgramStructure.Collections -> SnapPaletteCatalog.ListSelectors.filterNot(_ == "doForEach"))
    val (control, data) = structures.splitAt(6)

    def offered(part: Seq[(ProgramStructure, Seq[String])]) = part.flatMap(structure(_, _))

    val selectors = ((Seq("receiveGo") ++ offered(control)) ++ commandSelectors(functions) ++ library ++ offered(data)).distinct
    val newSelectors = (commandSelectors(functions.filter(signature => config.newCommands(signature.reference))) ++
      structures.filter((kind, _) => config.newStructures(kind)).flatMap(structure(_, _))).toSet
    // The tab's colour is that of its custom blocks, which move onto it (SnapExerciseCategories.retag): the Variables
    // colour they have in scripts and previews (SnapReporters.DefaultNewBlockCategory), not a grey of their own.
    Testing.copy(parts = Testing.parts.copy(libraryCategories = config.groupedPalette),
      libraryTabs = Seq(mixedTab("blocks", "Blocks", selectors.map(selector => block(selector).copy(isNew = newSelectors(selector))),
        color = BlockCategory.Variables, includeVariableControls = config.allowedStructures(ProgramStructure.Variables),
        includeMakeBlockButton = config.allowedStructures(ProgramStructure.Functions))),
      groupByCategory = config.groupedPalette)
  }

  /** Translate the shared exercise layout into the native editor's tab configuration. */
  def forPalette(palette: ProgrammingEditorPalette): SnapCodeEditorConfig = {
    val layout = palette.layout
    val showCategories = layout match
      case PaletteLayout.Mixed(_, _, _) => false
      case _ => true
    Testing.copy(
      parts = Testing.parts.copy(libraryCategories = showCategories),
      libraryTabs = tabsForLayout(layout)
    )
  }

  private def tabsForLayout(layout: PaletteLayout): Seq[LibraryTab] = layout match
    case PaletteLayout.NativeSnap => StandardSnapCategories
    case PaletteLayout.CatalogTabs(tabs) => tabs.map { tab =>
      LibraryTab(
        id = tab.toString.toLowerCase,
        name = tab.toString,
        selectableElements = SnapPaletteCatalog.selectorsForTab(tab).map(block(_)),
        color = tab.category,
        includeVariableControls = tab == SnapBlockCatalog.PaletteTab.Variables,
        includeMakeBlockButton = tab == SnapBlockCatalog.PaletteTab.Variables
      )
    }
    case PaletteLayout.Mixed(selectors, customBlocks, variables) =>
      List(mixedTab("blocks", "Blocks", selectors.map(block(_)),
        includeVariableControls = variables, includeMakeBlockButton = customBlocks))

  /** Explicit palette limited to blocks with full Snap ↔ BeExpression ↔ Python support. */
  val PythonCompatibleSnapCategories: Seq[LibraryTab] =
    tabsForLayout(ProgrammingEditorPalette.PythonCompatibleSnap.layout)

  /** Test-workbook editor config with a Python-safe Snap palette only. */
  val PythonCompatibleTesting: SnapCodeEditorConfig = forPalette(ProgrammingEditorPalette.PythonCompatibleSnap)

  /** One tab with blocks from any Snap categories (native block colors unchanged). */
  def mixedTab(
      id: String,
      name: String,
      blocks: Seq[LibraryBlock],
      color: BlockCategory = BlockCategory.Other,
      includeVariableControls: Boolean = false,
      includeMakeBlockButton: Boolean = false
  ): LibraryTab =
    LibraryTab(
      id = id,
      name = name,
      selectableElements = blocks,
      color = color,
      includeVariableControls = includeVariableControls,
      includeMakeBlockButton = includeMakeBlockButton,
      useNativeCategory = false
    )

  /** Flatten several tabs into one mixed tab (block order preserved). */
  def flattenToMixedTab(
      id: String,
      name: String,
      tabs: Seq[LibraryTab],
      color: BlockCategory = BlockCategory.Other
  ): LibraryTab =
    mixedTab(
      id = id,
      name = name,
      blocks = tabs.flatMap(_.selectableElements),
      color = color,
      includeVariableControls = tabs.exists(_.includeVariableControls),
      includeMakeBlockButton = tabs.exists(_.includeMakeBlockButton)
    )

  /** Single mixed tab with the beginner turtle allow-list from the shared layout. */
  val BeginnerTurtleCategories: Seq[LibraryTab] =
    tabsForLayout(ProgrammingEditorPalette.BeginnerTurtle.layout)

  /** Editor config for beginner turtle exercises (circle, etc.). */
  val BeginnerTurtleTesting: SnapCodeEditorConfig = forPalette(ProgrammingEditorPalette.BeginnerTurtle)

  /** All Snap selectors exposed by [[PythonCompatibleSnapCategories]]. */
  def pythonCompatibleBlockSelectors: Set[String] =
    PythonCompatibleSnapCategories.flatMap(_.selectableElements.map(_.id)).toSet

  /** All Snap selectors exposed by [[BeginnerTurtleCategories]]. */
  def beginnerTurtleBlockSelectors: Set[String] =
    BeginnerTurtleCategories.flatMap(_.selectableElements.map(_.id)).toSet

  private def block(id: String, snapDescriptionLine: String = ""): LibraryBlock =
    LibraryBlock(id, snapDescriptionLine, BeExpression.pass)

  private def nativeTab(id: String, name: String, color: BlockCategory): LibraryTab =
    LibraryTab(
      id = id,
      name = name,
      selectableElements = Nil,
      color = color,
      useNativeCategory = true
    )
