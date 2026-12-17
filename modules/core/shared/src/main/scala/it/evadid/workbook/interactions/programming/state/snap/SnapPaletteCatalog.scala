package it.evadid.workbook.interactions.programming.state.snap

import it.evadid.vm.conversion.snapexpression.SnapControlFlow

import it.evadid.workbook.interactions.programming.state.snap.SnapTurtleCatalog.PaletteTab

/**
  * Composes turtle primitives with Snap control/operator/variable language blocks
  * for the Python-compatible editor palette. Turtle catalog provides motion and pen blocks;
  * control-flow selectors live in [[SnapControlFlow]].
  */
object SnapPaletteCatalog {

  val TabOrder: Seq[PaletteTab] = List(
    PaletteTab.Motion,
    PaletteTab.Pen,
    PaletteTab.Control,
    PaletteTab.Operators,
    PaletteTab.Variables
  )

  val ControlLanguageSelectors: Seq[String] = SnapControlFlow.ControlSelectorOrder

  val OperatorSelectors: Seq[String] = SnapControlFlow.OperatorPaletteOrder

  val VariableSelectors: Seq[String] = SnapControlFlow.VariableCommandOrder

  /** Snap's list blocks that the shared lists translate ([[it.evadid.vm.modules.ListFunctionality]]), and `for each`. */
  val ListSelectors: Seq[String] = Seq("reportNewList", "reportListItem", "doReplaceInList", "doAddToList", "reportListAttribute",
    "reportListContainsItem", "reportListIndex", "doDeleteFromList", "doInsertInList", "doForEach")

  def selectorsForTab(tab: PaletteTab): Seq[String] =
    tab match
      case PaletteTab.Motion | PaletteTab.Pen =>
        SnapTurtleCatalog.primitivesForTab(tab).map(_.snapSelector)
      case PaletteTab.Control =>
        SnapTurtleCatalog.primitivesForTab(tab).map(_.snapSelector) ++ ControlLanguageSelectors
      case PaletteTab.Operators =>
        OperatorSelectors
      case PaletteTab.Variables =>
        VariableSelectors
      case PaletteTab.Other =>
        Nil

  def pythonCompatibleSelectors: Seq[String] =
    TabOrder.flatMap(selectorsForTab)

  def pythonCompatibleSelectorSet: Set[String] =
    pythonCompatibleSelectors.toSet
}
