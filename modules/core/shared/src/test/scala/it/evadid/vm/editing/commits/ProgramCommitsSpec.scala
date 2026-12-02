package it.evadid.vm.editing.commits

import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.history.InteractionState
import it.evadid.workbook.history.InteractionState.{DesignatedInteractionState, InteractionStateChange}
import it.evadid.workbook.interactions.programming.state.{JavaStateMetaInformation, ProgrammingState, ProgrammingStateJavaStructured,
  ProgrammingStatePythonStructured, PythonStateMetaInformation}
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite

import java.time.Instant
import scala.collection.immutable.VectorMap

class ProgramCommitsSpec extends FunSuite {
  private val main = BeEntityName.fromCodeString("Main")
  private def java(source: String) = ProgrammingStateJavaStructured(VectorMap(main -> source), JavaStateMetaInformation(Set.empty))
  private def edit(state: ProgrammingStateJavaStructured, source: String) = state.withEdited(java(source))

  private val original = "class Main {\n  void a() {\n    int x = 1;\n  }\n\n  void b() {\n    int y = 2;\n  }\n}"

  test("an edited view is kept apart from the committed classes") {
    val edited = edit(java(original), original.replace("int x = 1", "int x = 3"))
    assertEquals(edited.definedClasses, java(original).definedClasses)
    assertEquals(edited.edited.definedClasses(main), original.replace("int x = 1", "int x = 3"))
    assertEquals(edit(edited, original).uncommitted, None, "a view equal to the committed classes is no change")
  }

  test("methods commit one by one: easy ones first, unreadable ones later") {
    val view = original.replace("int x = 1;", "int x = 3;").replace("int y = 2;", "int y = = ;")
    val edited = edit(java(original), view)
    val easy = edited.committed(CommitSize.Easy)
    assertEquals(easy.definedClasses(main), original.replace("int x = 1;", "int x = 3;"))
    assertEquals(easy.uncommitted.map(_(main)), Some(view), "the unreadable method stays uncommitted")
    val all = edited.committed(CommitSize.Unreadable)
    assertEquals(all.definedClasses(main), view)
    assertEquals(all.uncommitted, None)
  }

  test("a method that changes how the rest of its class reads does not commit") {
    val view = original.replace("int x = 1;\n  }", "int x = 1;\n  if (true) {\n  }")
    val edited = edit(java(original), view)
    assertEquals(ProgramCommits.largest(it.evadid.core.datastructures.language.AppLanguage.Java,
      edited.definedClasses.toSeq, edited.uncommitted.get.toSeq), Some(CommitSize.Impossible))
    assertEquals(edited.committed(CommitSize.Unreadable).definedClasses(main), original)
  }

  test("a new class commits the whole program") {
    val view = ProgrammingStateJavaStructured(VectorMap(main -> original, BeEntityName.fromCodeString("Box") -> "class Box {\n}"),
      JavaStateMetaInformation(Set.empty))
    val committed = java(original).withEdited(view).committed(CommitSize.Easy)
    assertEquals(committed.definedClasses.keys.toSeq.map(_.universalInterpretation()), view.definedClasses.keys.toSeq.map(_.universalInterpretation()))
    assertEquals(committed.uncommitted, None)
  }

  test("Python functions commit like Java methods") {
    val source = "def a():\n    x = 1\n\ndef b():\n    y = 2\n\na()\n"
    val state = ProgrammingStatePythonStructured(VectorMap.empty, source, PythonStateMetaInformation(Set.empty))
    val view = source.replace("x = 1", "x = 3").replace("y = 2", "y = = 2")
    val edited = state.withEdited(state.copy(mainScript = view))
    assertEquals(edited.committed(CommitSize.Easy).mainScript, source.replace("x = 1", "x = 3"))
    assertEquals(edited.committed(CommitSize.Unreadable).mainScript, view)
    assertEquals(edited.committed(CommitSize.Unreadable).uncommitted, None)
  }

  test("the importance follows what was committed") {
    def change(before: ProgrammingState, after: ProgrammingState) = ProgrammingState.importance(
      InteractionStateChange(InteractionState(before, UpdateImportance.MAJOR, Instant.EPOCH), DesignatedInteractionState(after, Instant.EPOCH)))
    val view = original.replace("int x = 1;", "int x = 3;").replace("int y = 2;", "int y = = ;")
    val edited = edit(java(original), view)
    assertEquals(change(java(original), edited), UpdateImportance.TEMPORARY)
    assertEquals(change(edited, edited.committed(CommitSize.Easy)), UpdateImportance.MINOR)
    assertEquals(change(edited, edited.committed(CommitSize.Unreadable)), UpdateImportance.MAJOR)
  }

  test("saved answers keep their uncommitted classes; committed ones save as before") {
    val edited: ProgrammingState = edit(java(original), original.replace("1", "3"))
    assertEquals(upickle.default.read[ProgrammingState](upickle.default.write(edited)), edited)
    assert(!upickle.default.write[ProgrammingState](java(original)).contains("uncommitted"))
  }
  test("adding an attribute after the final Python method commits as an owner change") {
    val key = BeEntityName.fromCodeString("Box")
    val code = "class Box:\n    @staticmethod\n    def size(n: float) -> float:\n        pass\n"
    val before = ProgrammingStatePythonStructured(VectorMap(key -> code), "", PythonStateMetaInformation(Set.empty))
    val after = before.withSource(VectorMap(key -> PythonMethodEditing.insert(code, "count: int = 5", false)), "")
    val committed = before.withEdited(after).committed(CommitSize.Easy)
    assertEquals(committed.definedClasses, after.definedClasses)
    assertEquals(committed.uncommitted, None)
  }

}
