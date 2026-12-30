package it.evadid.workbook.interactions.blockchain

import it.evadid.core.util.crypto.Sha256
import it.evadid.workbook.abstractions.grading.{ImmediateVerdictGrader, WorkbookInteractionGrader}
import upickle.default.ReadWriter

/** The first input's SHA-256 hash starts with `zeros` hexadecimal zeros ([[FindSha256Prefix]]). */
final case class Sha256PrefixGrader(zeros: Int) extends ImmediateVerdictGrader[Sha256Answer] derives ReadWriter {
  def persistedName: String = Sha256PrefixGrader.codec.persistedName

  def isCorrect(answer: Sha256Answer): Boolean = Sha256.text(answer.first).startsWith("0" * zeros)
}

object Sha256PrefixGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[Sha256PrefixGrader] = WorkbookInteractionGrader.codec("Sha256PrefixGrader")
}

/** Two different numbers with the same square-middle hash ([[FindHashCollision]]); `35` and `035` are the same number. */
final case class HashCollisionGrader() extends ImmediateVerdictGrader[SquareMiddleHashAnswer] derives ReadWriter {
  def persistedName: String = HashCollisionGrader.codec.persistedName

  def isCorrect(answer: SquareMiddleHashAnswer): Boolean =
    (SquareMiddleHash.parse(answer.first), SquareMiddleHash.parse(answer.second)) match {
      case (Some(a), Some(b)) => a.input != b.input && a.hash == b.hash
      case _ => false
    }
}

object HashCollisionGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[HashCollisionGrader] = WorkbookInteractionGrader.codec("HashCollisionGrader")
}

/** A number whose square-middle hash is `target` ([[FindHashPreimage]]). */
final case class HashPreimageGrader(target: String) extends ImmediateVerdictGrader[SquareMiddleHashAnswer] derives ReadWriter {
  def persistedName: String = HashPreimageGrader.codec.persistedName

  def isCorrect(answer: SquareMiddleHashAnswer): Boolean = SquareMiddleHash.parse(answer.first).exists(_.hash == target)
}

object HashPreimageGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[HashPreimageGrader] = WorkbookInteractionGrader.codec("HashPreimageGrader")
}

/** The first `filledBlocks` blocks hold data and every block's hash starts with `zeros` zeros ([[MineChain]]). */
final case class MinedChainGrader(filledBlocks: Int, zeros: Int) extends ImmediateVerdictGrader[TeachingChain] derives ReadWriter {
  def persistedName: String = MinedChainGrader.codec.persistedName

  def isCorrect(answer: TeachingChain): Boolean =
    answer.blocks.size >= filledBlocks && answer.blocks.take(filledBlocks).forall(_.data.trim.nonEmpty) &&
      answer.validPrefixLength(zeros) == answer.blocks.size
}

object MinedChainGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[MinedChainGrader] = WorkbookInteractionGrader.codec("MinedChainGrader")
}
