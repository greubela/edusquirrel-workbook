package it.evadid.workbook.interactions.programming.state.snap

import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog.PaletteTab
import upickle.default.*

/** How a programming palette is built from the catalogs. */
enum PaletteLayout derives ReadWriter:
  /** Snap's native categories (all blocks per category). */
  @upickle.implicits.key("NativeSnap")
  case NativeSnap
  /** An ordered subset of [[SnapPaletteCatalog]] tabs. */
  @upickle.implicits.key("CatalogTabs")
  case CatalogTabs(tabs: Seq[PaletteTab])
  /** One mixed tab of Snap selectors, in the given order. */
  @upickle.implicits.key("Mixed")
  case Mixed(selectors: Seq[String], allowCustomBlocks: Boolean = false, allowVariables: Boolean = false)

  def pythonCompatible: Boolean = {
    val supported = PaletteLayout.mixedSelectorSet
    this match
      case NativeSnap => false
      case CatalogTabs(tabs) => tabs.flatMap(SnapPaletteCatalog.selectorsForTab).forall(supported.contains)
      case Mixed(selectors, _, _) => selectors.forall(supported.contains)
  }

object PaletteLayout {
  /** What a mixed palette may list: Python-compatible Snap selectors and the list blocks. */
  def mixedSelectorSet: Set[String] = SnapPaletteCatalog.pythonCompatibleSelectorSet ++ SnapPaletteCatalog.ListSelectors

  /** Validate exercise-authored layouts before they reach the native editor. */
  private[snap] def validated(layout: PaletteLayout): PaletteLayout = {
    layout match {
      case PaletteLayout.NativeSnap => ()
      case PaletteLayout.CatalogTabs(tabs) =>
        require(tabs.nonEmpty, "A catalog palette needs at least one tab; use Mixed(Nil) for an empty palette.")
        require(tabs.distinct.size == tabs.size, "Catalog palette tabs must be unique.")
      case PaletteLayout.Mixed(selectors, _, _) =>
        val supported = PaletteLayout.mixedSelectorSet
        val unknown = selectors.filterNot(supported.contains).distinct
        require(unknown.isEmpty, s"Unsupported custom palette selectors: ${unknown.mkString(", ")}. Use Snap selectors from SnapPaletteCatalog.")
    }
    layout
  }
}

/** Which Snap block palette to show in the programming exercise editor. */
enum ProgrammingEditorPalette(val layout: PaletteLayout) derives ReadWriter:
  /** Snap's native categories (all blocks per category). */
  @upickle.implicits.key("Default")
  case Default extends ProgrammingEditorPalette(PaletteLayout.NativeSnap)
  /** Explicit allow-list aligned with Snap ↔ Python roundtrip support. */
  @upickle.implicits.key("PythonCompatibleSnap")
  case PythonCompatibleSnap extends ProgrammingEditorPalette(PaletteLayout.CatalogTabs(SnapPaletteCatalog.TabOrder))
  /** Beginner turtle subset: start, repeat, motion, and pen only. */
  @upickle.implicits.key("BeginnerTurtle")
  case BeginnerTurtle extends ProgrammingEditorPalette(PaletteLayout.Mixed(List(
    "receiveGo", "doRepeat", "forward", "turn", "gotoXY", "setHeading", "clear", "up", "down"
  )))
  /** Embroidery workbook palette: motion, pen and control structures. */
  @upickle.implicits.key("Embroidery")
  case Embroidery extends ProgrammingEditorPalette(PaletteLayout.CatalogTabs(List(
    PaletteTab.Motion, PaletteTab.Pen, PaletteTab.Control
  )))
  /** List exercises: control, operators, variables, lists and own blocks. */
  @upickle.implicits.key("Lists")
  case Lists extends ProgrammingEditorPalette(PaletteLayout.Mixed(
    SnapPaletteCatalog.ControlLanguageSelectors ++ SnapPaletteCatalog.OperatorSelectors ++ SnapPaletteCatalog.VariableSelectors ++
      SnapPaletteCatalog.ListSelectors, allowCustomBlocks = true, allowVariables = true))
  /** Exercise-specific layout, serialized with the exercise rather than defined in the client. */
  @upickle.implicits.key("Custom")
  case Custom(customLayout: PaletteLayout) extends ProgrammingEditorPalette(PaletteLayout.validated(customLayout))

  /** Native palettes include blocks that Python cannot represent. */
  def pythonCompatible: Boolean = layout.pythonCompatible
