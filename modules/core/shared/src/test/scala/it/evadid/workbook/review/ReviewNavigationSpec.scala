package it.evadid.workbook.review

import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

class ReviewNavigationSpec extends FunSuite {
  test("moving wraps around at both ends and stays at 0 without items") {
    assertEquals(ReviewNavigation.moved(2, 1, 3), 0)
    assertEquals(ReviewNavigation.moved(0, -1, 3), 2)
    assertEquals(ReviewNavigation.moved(1, 7, 3), 2)
    assertEquals(ReviewNavigation.moved(0, 1, 0), 0)
  }
  test("the next open position follows the current one submission by submission and starts over at the first") {
    val open = Seq(ReviewPosition(0, 2), ReviewPosition(1, 0), ReviewPosition(1, 3))
    assertEquals(ReviewNavigation.nextOpen(ReviewPosition(0, 2), open), Some(ReviewPosition(1, 0)))
    assertEquals(ReviewNavigation.nextOpen(ReviewPosition(1, 1), open), Some(ReviewPosition(1, 3)))
    assertEquals(ReviewNavigation.nextOpen(ReviewPosition(1, 3), open), Some(ReviewPosition(0, 2)))
    assertEquals(ReviewNavigation.nextOpen(ReviewPosition(0, 0), Nil), None)
  }
  test("an unreadable file is a problem, not a submission") {
    val read = ReviewReading.read("broken.eva", "not a session".getBytes(UTF_8), None)
    assertEquals(read.left.map(problem => (problem.fileName, problem.reason)), Left(("broken.eva", ReviewProblem.Unreadable)))
  }
  test("archives and session files hold submissions") {
    assert(ReviewReading.holdsSubmissions("alex.EVA"))
    assert(ReviewReading.holdsSubmissions("alex.eva.zip"))
    assert(!ReviewReading.holdsSubmissions("notes.txt"))
  }
}
