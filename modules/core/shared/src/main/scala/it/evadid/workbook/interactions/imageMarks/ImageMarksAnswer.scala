package it.evadid.workbook.interactions.imageMarks

import it.evadid.core.datastructures.geometry.Point
import upickle.default.ReadWriter

/** A mark in a picture: its place as fractions of the picture's width and height (0 to 1, from the upper left), so that
  * it stays at any size, and the learner's line of text about it, empty while there is none.
  */
case class ImageMark(place: Point[Double], text: String = "") derives ReadWriter

/** The places a learner marked in a picture, in the order of their numbers. */
case class ImageMarksAnswer(marks: Seq[ImageMark] = Nil) derives ReadWriter {

  /** With a further mark at `place`, which gets the next number. */
  def mark(place: Point[Double]): ImageMarksAnswer = ImageMarksAnswer(marks :+ ImageMark(ImageMarksAnswer.inPicture(place)))

  /** With the mark at `index` at `place`; unchanged where there is no such mark, as for the other changes of one mark. */
  def move(index: Int, place: Point[Double]): ImageMarksAnswer = change(index, _.copy(place = ImageMarksAnswer.inPicture(place)))

  def describe(index: Int, text: String): ImageMarksAnswer = change(index, _.copy(text = text))

  /** Without the mark at `index`; the later ones move up by one number. */
  def remove(index: Int): ImageMarksAnswer = ImageMarksAnswer(marks.patch(index, Nil, if marks.indices.contains(index) then 1 else 0))

  private def change(index: Int, changed: ImageMark => ImageMark): ImageMarksAnswer =
    marks.lift(index).fold(this)(mark => ImageMarksAnswer(marks.updated(index, changed(mark))))
}

object ImageMarksAnswer {
  /** `place` within the picture, a place outside moved to its edge; to ten thousandths, finer than any screen shows. */
  private def inPicture(place: Point[Double]): Point[Double] = {
    def within(value: Double): Double = math.round(value.max(0).min(1) * 10000) / 10000.0

    Point(within(place.x), within(place.y))
  }
}
