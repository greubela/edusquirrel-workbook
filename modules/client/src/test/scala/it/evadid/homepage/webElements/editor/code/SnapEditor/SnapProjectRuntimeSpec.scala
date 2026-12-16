package it.evadid.homepage.webElements.editor.code.SnapEditor

import munit.FunSuite

class SnapProjectRuntimeSpec extends FunSuite {
  test("Snap's globals are the variables of the project's first scene, not those of its sprites") {
    val xml =
      """<project name="p" app="Snap! 10" version="2"><scenes select="1"><scene name="p"><notes></notes>""" +
        """<hidden></hidden><headers></headers><code></code><blocks></blocks><stage name="Stage"><sprites><sprite name="S">""" +
        """<variables><variable name="local"><l>1</l></variable></variables></sprite></sprites></stage><variables>""" +
        """<variable name="score"><l>0</l></variable><variable name="a &amp; b" transient="true"><l>0</l></variable>""" +
        """</variables></scene></scenes></project>"""
    assertEquals(SnapProjectRuntime.sceneGlobalVariableNames(xml), List("score", "a & b"))
    assertEquals(SnapProjectRuntime.sceneGlobalVariableNames("<project><scenes>"), Nil, "broken XML")
  }
}
