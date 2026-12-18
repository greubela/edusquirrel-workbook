package it.evadid.workbook.support

import it.evadid.core.datastructures.language.{HumanAndProgrammingLanguage, LanguageMap, LanguageMapContentId, LanguageSelection}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import it.evadid.core.datastructures.state.State
import it.evadid.core.util.logging.derived.ConsoleLogger
import scala.concurrent.{ExecutionContext, Future}

/** Language maps for specs, without loading the site's map files. */
object TestLanguageMaps {

  /** A resolver following the human `language` (with Python) that looks up each id's texts with `texts`. */
  def resolver(language: State[HumanLanguage])(texts: LanguageMapContentId => Future[LanguageMap[HumanLanguage]]): LanguageMapIdResolver =
    new LanguageMapIdResolver(language.observable.deriveValue(LanguageSelection(_, Python)), ConsoleLogger("resolver")) {
      override def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] =
        texts(id).map(_.forEverySecond[ProgrammingLanguage])(using ExecutionContext.global)
    }
}
