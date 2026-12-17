package it.evadid.core.datastructures.language

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import upickle.default.*

/** The scope of a key: each language dimension of `K` becomes a [[LanguageScope]]. */
type ScopeOf[K] = K match {
  case CombinedLanguage[a, b] => CombinedLanguage[ScopeOf[a], ScopeOf[b]]
  case AppLanguage => LanguageScope[K]
}

/** How a [[LanguageMap]] keyed by `K` is looked up for a [[LanguageSelection]]. */
trait LanguageKey[K] {
  /** Every key, in display order. */
  def all: Seq[K]

  /** The keys to try for `selection`, best first. */
  def candidates(selection: LanguageSelection): Seq[K]

  /** The scope naming exactly `key`. */
  def exactly(key: K): ScopeOf[K]

  /** The scope covering every key. */
  def everyLanguage: ScopeOf[K]

  def covers(scope: ScopeOf[K], key: K): Boolean

  /** How many dimensions `scope` names exactly; a more specific entry beats a less specific one. */
  def specificity(scope: ScopeOf[K]): Int

  def scopeReadWriter: ReadWriter[ScopeOf[K]]
}

object LanguageKey {

  /** One language dimension: the selected language first, then `fallback`. */
  private final class SingleDimension[L <: AppLanguage](val all: Seq[L], selected: LanguageSelection => L, fallback: L)(using ReadWriter[L])
    extends LanguageKey[L] {
    def candidates(selection: LanguageSelection): Seq[L] = Seq(selected(selection), fallback).distinct

    def exactly(key: L): ScopeOf[L] = LanguageScope.Only(key)

    def everyLanguage: ScopeOf[L] = LanguageScope.AllLanguages

    def covers(scope: ScopeOf[L], key: L): Boolean = scope.covers(key)

    def specificity(scope: ScopeOf[L]): Int = if scope.isSpecific then 1 else 0

    def scopeReadWriter: ReadWriter[ScopeOf[L]] = summon[ReadWriter[LanguageScope[L]]]
  }

  given human: LanguageKey[HumanLanguage] = SingleDimension(AppLanguage.humanLanguages, _.human, LanguageSelection.defaultHuman)

  given programming: LanguageKey[ProgrammingLanguage] = SingleDimension(AppLanguage.programmingLanguages, _.programming, LanguageSelection.defaultProgramming)

  /** Both dimensions; every candidate of the second dimension is tried with each candidate of the first before
    * the next second-dimension candidate, so German Java falls back to English Java before German Python.
    */
  given combined[A, B](using first: LanguageKey[A], second: LanguageKey[B]): LanguageKey[CombinedLanguage[A, B]] with {
    def all: Seq[CombinedLanguage[A, B]] = for a <- first.all; b <- second.all yield CombinedLanguage(a, b)

    def candidates(selection: LanguageSelection): Seq[CombinedLanguage[A, B]] =
      for b <- second.candidates(selection); a <- first.candidates(selection) yield CombinedLanguage(a, b)

    def exactly(key: CombinedLanguage[A, B]): ScopeOf[CombinedLanguage[A, B]] =
      CombinedLanguage(first.exactly(key.first), second.exactly(key.second))

    def everyLanguage: ScopeOf[CombinedLanguage[A, B]] = CombinedLanguage(first.everyLanguage, second.everyLanguage)

    def covers(scope: ScopeOf[CombinedLanguage[A, B]], key: CombinedLanguage[A, B]): Boolean =
      first.covers(scope.first, key.first) && second.covers(scope.second, key.second)

    def specificity(scope: ScopeOf[CombinedLanguage[A, B]]): Int = first.specificity(scope.first) + second.specificity(scope.second)

    def scopeReadWriter: ReadWriter[ScopeOf[CombinedLanguage[A, B]]] = {
      given firstScope: ReadWriter[ScopeOf[A]] = first.scopeReadWriter

      given secondScope: ReadWriter[ScopeOf[B]] = second.scopeReadWriter

      summon[ReadWriter[CombinedLanguage[ScopeOf[A], ScopeOf[B]]]]
    }
  }
}
