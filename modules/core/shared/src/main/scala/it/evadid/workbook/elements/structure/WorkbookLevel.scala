package it.evadid.workbook.elements.structure

import it.evadid.core.datastructures.Offering
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookLabel
import upickle.default.ReadWriter
import upickle.implicits.key

/** The levels a workbook can offer, one list for all workbooks (decision N3), so that a learner's preferred level
  * (`UserConfig.preferredLevel`) carries across workbooks. A task in [[LevelVariants]] shows the chosen level's variant.
  */
enum WorkbookLevel derives ReadWriter {
  @key("Entry") case Entry
  @key("Advanced") case Advanced

  /** The level's name as the navigation and the settings show it. */
  def label: LanguageMapContentId = this match {
    case Entry => WorkbookLabel.Levels("Entry")
    case Advanced => WorkbookLabel.Levels("Advanced")
  }
}

object WorkbookLevel {
  /** The level of workbooks that offer none. */
  val default: WorkbookLevel = Entry
}

/** The levels a workbook offers (none for most) and the one it opens with by default. */
final case class LevelConfig(available: Seq[WorkbookLevel] = Nil, default: Option[WorkbookLevel] = None) derives ReadWriter {
  require(available.distinct == available, s"Levels offered twice: $available")
  require(default.forall(available.contains), s"Default level $default is not offered")

  /** The level the workbook opens with ([[Offering.opening]]): the user's `preferred` level if offered, else the
    * default, else `current` if offered, else the first.
    */
  def opening(current: WorkbookLevel, preferred: Option[WorkbookLevel]): WorkbookLevel =
    Offering.opening(preferred, default, available, current, WorkbookLevel.default)
}

object LevelConfig {
  val none: LevelConfig = LevelConfig()
}
