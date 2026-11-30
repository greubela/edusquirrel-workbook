package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import munit.FunSuite
import com.raquo.laminar.api.L.{Signal, Val}
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditorConfig, EvaEditorLabels, EvaEditorTab}
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.conversion.dependencies.{ProgrammingEnvironment, ProgrammingLibrary}

class EvaEditorTabSpec extends FunSuite {
  private val tabs = EvaEditorConfig.tabs(EvaEditorConfig.Default.enabledLanguages, EvaEditorConfig.Default.snapConfig)
  test("language choices convert raw matching drafts without parsing them") {
    val java = ProgrammingState.fromRaw("class Unfinished {", Java)
    val python = ProgrammingState.fromRaw("def unfinished(", Python)
    assertEquals(tabs.find(_.language == Java).get.convert(java, ProgrammingEnvironment.all).finalState.get, java.toJavaStructured)
    assertEquals(tabs.find(_.language == Python).get.convert(python, ProgrammingEnvironment.all).finalState.get, python.toPythonStructured)
  }
  test("Snap conversion preserves the full typed project and opaque assets") {
    val source = ProgrammingState.fromRaw("<project/>", SnapLanguage).toSnapScalaModel
    assertEquals(tabs.find(_.language == SnapLanguage).get.convert(source, ProgrammingEnvironment.all).finalState.get, source)
  }
  test("conversions read the draft in the exercise environment") {
    val python = ProgrammingState.fromRaw("forward(10)\n", Python)
    def java(environment: ProgrammingEnvironment) = tabs.find(_.language == Java).get.convert(python, environment).finalState.get
    val turtle = it.evadid.vm.conversion.dependencies.KnownDependencies.turtle
    assert(java(ProgrammingEnvironment.all).availableDependencies.contains(turtle), java(ProgrammingEnvironment.all).toString)
    assert(!java(ProgrammingEnvironment.all).toString.contains("class Turtle"), "the library is a dependency, not program code")
    assert(!java(ProgrammingEnvironment.of(ProgrammingLibrary.System)).toString.contains("Turtle.forward"),
      "a call of an excluded library is not a library call: " + java(ProgrammingEnvironment.of(ProgrammingLibrary.System)).toString)
  }
  private def current(signal: Signal[String]): String = {
    val owner = new com.raquo.airstream.ownership.ManualOwner
    try signal.observe(using owner).now() finally owner.killSubscriptions()
  }

  test("tab metadata follows the configured order without constructing editors") {
    assertEquals(tabs.map(_.language), List(SnapLanguage, Python, Java, EvaLanguage))
    val labels = EvaEditorLabels.fromContent(id => Val(if id.entryKey == "blockeditor-tab" then "Blocks" else "_"))
    val binding = EvaEditorTab.Binding(com.raquo.laminar.api.L.Var(ProgrammingState.fromRaw("", Python)),
      com.raquo.laminar.api.L.Var(FractionalCodeEditorConfig.Default), com.raquo.laminar.api.L.Var(it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig.Testing), EvaTestContext(labels))
    assertEquals(tabs.map(tab => current(tab.caption(binding))), List("Snap!", "Python", "Java", "Blocks"))
  }
}
