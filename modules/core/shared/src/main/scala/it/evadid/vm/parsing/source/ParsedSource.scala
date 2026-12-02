package it.evadid.vm.parsing.source

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage

/** One source and the pipeline's steps for it ([[SourceParsing]]); each step is a lazy value. */
trait ParsedSource {
  def source: String
  def language: ProgrammingLanguage
}
