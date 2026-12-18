package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.MessageText

import it.evadid.vm.conversion.layer.PipelineLocation
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{GenericAstElement, Program}

/** Module 3: a named transformation of a tree of type `I` into one of type `O`. A tree the pattern matches is
  * replaced; any other is carried over unchanged (or only converted to `O`). Patterns have no inverse: writers write
  * the form the patterns produce (WRITE_PIPELINES decision B). A pattern is defined on the element that owns
  * everything it needs to see (e.g. a function body, so that every use of a loop counter is visible).
  */
private[conversion] trait ReplacementPattern[I <: GenericAstElement, O <: GenericAstElement] {
  /** A stable literal identifying the pattern in diagnostics, origins and tests ([[PatternId]]). */
  def id: String

  /** What the pattern changes, in general: its entry `Message-Pattern-<id>`. */
  def patternDescription: MessageText = Messages.pattern(id)

  /** Whether applying this pattern changes how the student's source code looks ([[PatternInfo.relevant]]); each pattern
    * declares it, with its reason.
    */
  def relevant: Boolean

  /** The pattern as diagnostics and pattern lists name it. */
  final def info: PatternInfo = PatternInfo(PatternId(id), patternDescription, relevant)

  def matchesPattern(ast: I): Boolean

  /** The replacement of a tree this pattern matches. */
  protected def astWithReplacement(in: I): O

  /** A tree this pattern does not match, as an `O`. */
  protected def astWithoutReplacement(in: I): O

  /** Where the elements this pattern replaces in `ast` stand in their source, to show what reading changes (the reading
    * routes report them as their pattern steps' diagnostics); empty when the pattern does not know.
    */
  def replacedLocations(ast: I): Seq[PipelineLocation] = Nil

  /** The diagnostics reporting this pattern's application to `ast` ([[AppliedPattern]]): one per replaced element at
    * its [[replacedLocations]]. A pattern on trees without places (Snap's blocks) reports its elements unlocated.
    */
  def applications(ast: I): Seq[PipelineDiagnostic] = replacedLocations(ast).map(AppliedPattern.diagnostic(info, _))

  /** The replacement of `ast`, if the pattern matches it. */
  final def calcReplacementInfo(ast: I): Option[ReplacementInfo[I, O]] =
    Option.when(matchesPattern(ast))(ReplacementInfo(this, ast, astWithReplacement(ast)))

  /** `ast` with this pattern applied, and what was replaced. */
  final def applyTo(ast: I): (O, Option[ReplacementInfo[I, O]]) = calcReplacementInfo(ast) match {
    case Some(info) => (info.astReplaced, Some(info))
    case None => (astWithoutReplacement(ast), None)
  }
}

/** One application of a pattern: the tree before and after. */
private[conversion] final case class ReplacementInfo[I <: GenericAstElement, O <: GenericAstElement](pattern: ReplacementPattern[I, O], astInitial: I, astReplaced: O)

/** A pattern whose trees keep their type, so patterns of this kind chain. */
private[conversion] trait SameTypePattern[T <: GenericAstElement] extends ReplacementPattern[T, T] {
  override protected def astWithoutReplacement(in: T): T = in
}

/** A program after a sequence of same-type patterns, each applied to the result of the previous ones, with every
  * replacement in the order it was made.
  */
private[conversion] final case class ProgramWithReplacements[T <: GenericAstElement](
    programInitial: Program[T],
    programFinished: Program[T],
    replacementsApplied: Vector[ReplacementInfo[?, ?]]
)

private[conversion] object ProgramWithReplacements {
  /** `program` with `patterns` applied in order, each to the whole program. */
  def applyAllReplacements[T <: GenericAstElement](program: Program[T], patterns: Seq[SameTypePattern[Program[T]]]): ProgramWithReplacements[T] = {
    val (finished, applied) = patterns.foldLeft((program, Vector.empty[ReplacementInfo[?, ?]])) { case ((current, done), pattern) =>
      val (next, info) = pattern.applyTo(current)
      (next, done ++ info)
    }
    ProgramWithReplacements(program, finished, applied)
  }
}
