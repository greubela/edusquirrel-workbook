package it.evadid.workbook.support

import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId, LanguageSelection, LanguageTexts}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.core.util.logging.derived.ConsoleLogger
import scala.concurrent.{ExecutionContext, Future}

/** Language maps for specs, without loading the site's map files. */
object TestLanguageMaps {

  /** The texts following the human `language` (with Python) whose maps `maps` finds by id. */
  def texts(language: State[HumanLanguage])(maps: LanguageMapContentId => Option[LanguageMap[HumanLanguage]]): ObservableValue[LanguageTexts] =
    language.observable.deriveValue(human => new LanguageTexts(id => maps(id).map(_.forEverySecond[ProgrammingLanguage]), LanguageSelection(human, Python)))
}
