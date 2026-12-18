package it.evadid.workbook.review

/** Where the reviewer is: the submission and the criterion, by index. */
final case class ReviewPosition(submission: Int, criterion: Int)

/** How the reviewer moves through the submissions and criteria of a review. */
object ReviewNavigation {
  /** The positions no scheme and no reviewer decided, submission by submission. */
  def openPositions(all: Seq[ReviewedSubmission], decided: ReviewDecisions): Vector[ReviewPosition] =
    all.toVector.zipWithIndex.flatMap((reviewed, submission) => reviewed.scheme.criteria.zipWithIndex.collect {
      case (criterion, index) if reviewed.met(criterion, decided).isEmpty => ReviewPosition(submission, index)
    })

  /** `index` moved `by` places among `size`, wrapping around at both ends. */
  def moved(index: Int, by: Int, size: Int): Int = if size == 0 then 0 else (((index + by) % size) + size) % size

  /** The first of `open` after `current`, submission by submission, starting over at the first. */
  def nextOpen(current: ReviewPosition, open: Seq[ReviewPosition]): Option[ReviewPosition] = {
    def order(at: ReviewPosition) = (at.submission, at.criterion)

    open.find(at => Ordering[(Int, Int)].gt(order(at), order(current))).orElse(open.headOption)
  }
}
