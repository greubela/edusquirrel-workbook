package it.evadid.vm.editing.commits

import it.evadid.vm.editing.commits.SourceDiff.{Kind, Position, Region, Span}
import munit.FunSuite

class SourceDiffSpec extends FunSuite {
  private def kinds(committed: String, shown: String) = SourceDiff.spans(committed, shown).map(span =>
    (span.kind, shown.substring(span.shown.start.offset, span.shown.end.offset), committed.substring(span.committed.start.offset, span.committed.end.offset)))

  test("added, removed and changed regions, with both texts' positions") {
    val committed = "a = 1\nb = 2\nc = 3\n"
    assertEquals(kinds(committed, "a = 1\nb = 2\nx = 9\nc = 3\n"), Vector((Kind.Added, "x = 9\n", "")))
    assertEquals(kinds(committed, "a = 1\nc = 3\n"), Vector((Kind.Removed, "", "b = 2\n")))
    assertEquals(kinds(committed, "a = 1\nb = 42\nc = 3\n"), Vector((Kind.Added, "4", "")))
    assertEquals(kinds(committed, "a = 1\nb = 7\nc = 3\n"), Vector((Kind.Changed, "7", "2")))
    assertEquals(SourceDiff.spans(committed, "a = 1\nb = 7\nc = 3\n"),
      Vector(Span(Kind.Changed, Region(Position(10, 2, 5), Position(11, 2, 6)), Region(Position(10, 2, 5), Position(11, 2, 6)))))
    assertEquals(SourceDiff.spans(committed, committed), Vector.empty)
  }

  test("separate changes stay separate") {
    assertEquals(kinds("a\nb\nc\nd\n", "A\nb\nc\nD\n").map(_._1), Vector(Kind.Changed, Kind.Changed))
  }

  test("committed lines map to their shown lines") {
    val line = SourceDiff.shownLine("a\nb\nc\n", "x\ny\na\nc\n")
    assertEquals(Seq(1, 2, 3).map(line), Seq(3, 4, 4))
  }
}

class UncommittedChangesSpec extends FunSuite {
  test("unreadable code is reported only where it was changed") {
    import it.evadid.core.datastructures.language.AppLanguage.Java
    import it.evadid.vm.naming.BeEntityName
    val main = BeEntityName.fromCodeString("Main")
    val committed = "class Main {\n  void a() {\n    int x = 1;\n  }\n}"
    val shown = committed.replace("int x = 1;", "int x = = 1;")
    val changes = UncommittedChanges.of(Java, Seq(main -> committed), Seq(main -> shown))
    assertEquals(changes.spans.map(_.kind), Vector(SourceDiff.Kind.Added))
    assertEquals(changes.unreadable.map(_.start.line), Vector(3))
    assertEquals(UncommittedChanges.of(Java, Seq(main -> shown), Seq(main -> shown)), UncommittedChanges.none)
  }
}
