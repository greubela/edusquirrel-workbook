package it.evadid.vm.conversion.layer

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{GenericAstElement, Program}
import munit.FunSuite

/** A toy tree: a count of steps, written either as repeated single steps or as one repeated step. */
private sealed trait Steps extends GenericAstElement {
  override def children: Seq[GenericAstElement] = Nil
}
private final case class Single(count: Int) extends Steps
private final case class Repeated(times: Int) extends Steps

/** Folds `count` single steps into one repetition. */
private object FoldSteps extends SameTypePattern[Steps] {
  override val id = "fold-steps"
  override val patternDescription: LanguageMap[HumanLanguage] = LanguageMap.universalMap[HumanLanguage]("Fold repeated steps")
  override val relevant = true
  override def matchesPattern(ast: Steps): Boolean = ast match { case Single(count) => count > 1; case _ => false }
  override protected def astWithReplacement(in: Steps): Steps = in match { case Single(count) => Repeated(count); case other => other }
}

private object FoldProgram extends SameTypePattern[Program[Steps]] {
  override val id = "fold-program"
  override val patternDescription: LanguageMap[HumanLanguage] = LanguageMap.universalMap[HumanLanguage]("Fold every module")
  override val relevant = true
  override def matchesPattern(ast: Program[Steps]): Boolean = ast.children.exists(FoldSteps.matchesPattern)
  override protected def astWithReplacement(in: Program[Steps]): Program[Steps] = in.map(FoldSteps.applyTo(_)._1)
}

class ReplacementPatternSpec extends FunSuite {
  test("a matching tree is replaced and recorded; others are carried over") {
    assertEquals(FoldSteps.applyTo(Single(3)), (Repeated(3), Some(ReplacementInfo(FoldSteps, Single(3), Repeated(3)))))
    assertEquals(FoldSteps.applyTo(Single(1)), (Single(1), None))
  }

  test("patterns apply to a program in order and record what they replaced") {
    val program = Program[Steps](globalCode = Vector(Single(2), Single(1)))
    val result = ProgramWithReplacements.applyAllReplacements(program, Seq(FoldProgram, FoldProgram))
    assertEquals(result.programFinished.globalCode, Vector(Repeated(2), Single(1)))
    assertEquals(result.replacementsApplied.map(_.pattern.id), Vector("fold-program"))
  }
}
