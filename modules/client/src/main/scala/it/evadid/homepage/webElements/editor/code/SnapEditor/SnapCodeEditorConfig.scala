package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.naming.CodeRepresentationConfig
import it.evadid.workbook.interactions.programming.state.snap.{PaletteLayout, ProgrammingEditorPalette, SnapPaletteCatalog, SnapTurtleCatalog}

/** A primitive in the Snap palette.
 *
 * `id` is Snap's stable selector (for example `gotoXY`). It is also the value
 * persisted in the `s` attribute of the resulting `<block>` element. The
 * description may replace the visible native label. Underscores are expanded
 * to the corresponding native input type, so `go to x: _ y: _` keeps the two
 * numeric input morphs belonging to `gotoXY`.
 */
case class LibraryBlock(id: String, snap_description_line: String, associatedExpression: BeExpression)

/** Named Snap palette color role; resolves via `SpriteMorph.prototype.blockColor`. */
enum SnapCategoryColor(val snapKey: String):
  case Motion extends SnapCategoryColor("motion")
  case Looks extends SnapCategoryColor("looks")
  case Sound extends SnapCategoryColor("sound")
  case Pen extends SnapCategoryColor("pen")
  case Control extends SnapCategoryColor("control")
  case Sensing extends SnapCategoryColor("sensing")
  case Operators extends SnapCategoryColor("operators")
  case Variables extends SnapCategoryColor("variables")
  case Other extends SnapCategoryColor("other")

/** One named, ordered and allow-listed palette tab. An empty tab is valid.
 *
 * `color` is a Snap built-in category role (resolved at runtime from blockColor).
 * When `useNativeCategory` is true, the tab shows Snap's native blocks for that
 * color role instead of `selectableElements`.
 */
case class LibraryTab(
                       id: String,
                       name: String,
                       selectableElements: Seq[LibraryBlock],
                       color: SnapCategoryColor = SnapCategoryColor.Other,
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

/** `groupByCategory` asks the editor to show the blocks of `libraryTabs` in Snap's own categories ([[groupedBy]]). */
case class SnapCodeEditorConfig(
                                 parts: SnapEditorParts = SnapEditorParts(),
                                 libraryTabs: Seq[LibraryTab] = Nil,
                                 codeRepresentation: CodeRepresentationConfig = CodeRepresentationConfig(Python, English, skipUnparsable = false),
                                 visuals: SnapEditorVisuals = SnapEditorVisuals(),
                                 groupByCategory: Boolean = false
                               ):
  /** With `groupByCategory`, one tab per Snap category holding the tabs' blocks, given the category Snap stores for
    * each selector (which also colors the block). As in Snap's palette, list and other blocks and the buttons that
    * create variables and blocks belong to Variables. Known categories come in Snap's order, unknown ones after them.
    */
  def groupedBy(categoryOf: String => Option[String]): SnapCodeEditorConfig =
    if !groupByCategory then this
    else
      val variables = SnapCategoryColor.Variables.snapKey
      // Snap's palette shows lists (adjustedObjects.js: `if (cat === 'lists') {cat = 'variables'; }`) and other under Variables.
      def paletteCategory(block: LibraryBlock): String =
        categoryOf(block.id).filterNot(Set("lists", "other")).getOrElse(variables)
      val blocks = libraryTabs.flatMap(_.selectableElements).distinctBy(_.id)
      val variableControls = libraryTabs.exists(_.includeVariableControls)
      val makeBlock = libraryTabs.exists(_.includeMakeBlockButton)
      val known = SnapCategoryColor.values.map(_.snapKey).toSeq
      val present = blocks.map(paletteCategory).distinct ++ Option.when(variableControls || makeBlock)(variables)
      val categories = known.filter(present.contains) ++ present.filterNot(known.contains).distinct
      copy(groupByCategory = false, libraryTabs = categories.map { category =>
        LibraryTab(category, category.capitalize, blocks.filter(paletteCategory(_) == category),
          SnapCategoryColor.values.find(_.snapKey == category).getOrElse(SnapCategoryColor.Other),
          includeVariableControls = category == variables && variableControls,
          includeMakeBlockButton = category == variables && makeBlock)
      })

object SnapCodeEditorConfig:
  /** Snap's default palette buttons (lists/other live inside Variables). */
  val StandardSnapCategories: Seq[LibraryTab] = List(
    nativeTab("motion", "Motion", SnapCategoryColor.Motion),
    nativeTab("looks", "Looks", SnapCategoryColor.Looks),
    nativeTab("sound", "Sound", SnapCategoryColor.Sound),
    nativeTab("pen", "Pen", SnapCategoryColor.Pen),
    nativeTab("control", "Control", SnapCategoryColor.Control),
    nativeTab("sensing", "Sensing", SnapCategoryColor.Sensing),
    nativeTab("operators", "Operators", SnapCategoryColor.Operators),
    nativeTab("variables", "Variables", SnapCategoryColor.Variables)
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
  def forProgramming(config: it.evadid.workbook.interactions.programming.ProgrammingEditorConfig): SnapCodeEditorConfig = {
    import it.evadid.workbook.interactions.programming.ProgramStructure
    import it.evadid.vm.code.defining.BeIntrinsic
    import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
    import it.evadid.vm.conversion.dependencies.KnownDependencies
    val functions = config.availableFunctions
    val turtleNames = functions.filter(_.intrinsic.contains(BeIntrinsic.Turtle))
      .map(_.functionTypeInfo.displayName).toSet
    val turtle = SnapTurtleCatalog.Primitives.filter(primitive =>
      TurtleIntrinsics.named(primitive.turtleCommand).exists(named => turtleNames(named.name)))
      .map(_.snapSelector)
    val system = functions.flatMap(_.intrinsic).toSet
    val library = Seq(
      Option.when(system(BeIntrinsic.Print))("bubble"),
      Option.when(system(BeIntrinsic.PrintErr))("doThink"),
      Option.when(config.allowedDependencies.contains(KnownDependencies.fetchText) && config.allowedCommands.isEmpty)("reportURL")
    ).flatten
    def enabled(kind: ProgramStructure, selectors: String*): Seq[String] =
      if config.allowedStructures(kind) then selectors else Nil
    val control = Seq("receiveGo") ++
      enabled(ProgramStructure.Repeat, "doRepeat") ++
      enabled(ProgramStructure.Conditional, "doIf", "doIfElse") ++
      enabled(ProgramStructure.WhileLoop, "doUntil") ++
      enabled(ProgramStructure.ForLoop, "doFor") ++
      enabled(ProgramStructure.ForEachLoop, "doForEach") ++
      enabled(ProgramStructure.Return, "doStopThis", "doReport")
    val operators = if config.allowedStructures(ProgramStructure.Operators) then SnapPaletteCatalog.OperatorSelectors else Nil
    val variables = if config.allowedStructures(ProgramStructure.Variables) then SnapPaletteCatalog.VariableSelectors else Nil
    val collections = if config.allowedStructures(ProgramStructure.Collections) then SnapPaletteCatalog.ListSelectors.filterNot(_ == "doForEach") else Nil
    val selectors = (control ++ turtle ++ library ++ operators ++ variables ++ collections).distinct
    Testing.copy(parts = Testing.parts.copy(libraryCategories = config.groupedPalette),
      libraryTabs = Seq(mixedTab("blocks", "Blocks", selectors.map(block(_)),
        includeVariableControls = config.allowedStructures(ProgramStructure.Variables),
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
        color = paletteColor(tab),
        includeVariableControls = tab == SnapTurtleCatalog.PaletteTab.Variables,
        includeMakeBlockButton = tab == SnapTurtleCatalog.PaletteTab.Variables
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
                color: SnapCategoryColor = SnapCategoryColor.Other,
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
                         color: SnapCategoryColor = SnapCategoryColor.Other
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

  private def paletteColor(tab: SnapTurtleCatalog.PaletteTab): SnapCategoryColor =
    tab match
      case SnapTurtleCatalog.PaletteTab.Motion => SnapCategoryColor.Motion
      case SnapTurtleCatalog.PaletteTab.Pen => SnapCategoryColor.Pen
      case SnapTurtleCatalog.PaletteTab.Control => SnapCategoryColor.Control
      case SnapTurtleCatalog.PaletteTab.Operators => SnapCategoryColor.Operators
      case SnapTurtleCatalog.PaletteTab.Variables => SnapCategoryColor.Variables
      case SnapTurtleCatalog.PaletteTab.Other => SnapCategoryColor.Other

  private def nativeTab(id: String, name: String, color: SnapCategoryColor): LibraryTab =
    LibraryTab(
      id = id,
      name = name,
      selectableElements = Nil,
      color = color,
      useNativeCategory = true
    )
