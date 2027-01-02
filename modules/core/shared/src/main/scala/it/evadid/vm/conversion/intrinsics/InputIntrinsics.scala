package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.conversion.dependencies.LibraryTexts
import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue, WorldStep}
import it.evadid.vm.naming.ErrorKind
import it.evadid.vm.modules.{ModuleCommand, SystemCommand}
import it.evadid.vm.types.BeDataType.String as Text

/** Reading from outside the program: a line of the run's input ([[it.evadid.vm.code.defining.BeIntrinsic.ReadLine]]), which
  * Java reads with its `WorkbookHelper` ([[it.evadid.vm.conversion.dependencies.KnownDependencies.workbookHelper]]), and the text behind
  * a URL. Snap has no reporter that asks: "ask and wait" is a command and "answer" a block of its own, so Snap reads no line.
  */
private[vm] object InputIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.*

  override val operations: Seq[SharedOperation] = Seq(
    SharedOperation.fixed(function(BeIntrinsic.ReadLine, "read_line", "prompt" -> Text)(Text))(
      Java -> call("WorkbookHelper", "readLine"), Python -> call("input"))(
      // The prompt is written first; past the last line the run fails, as Python's `input` does.
      Behaviour.InWorld { call =>
        val prompt = Some(call.operands.allShown.mkString).filter(_.nonEmpty).map(text => ModuleCommand.System(SystemCommand.PrintToOut(text)))
        call.inputs.line(call.linesRead) match {
          case Some(line) => WorldStep(RuntimeValue.Text(line), prompt, linesRead = 1)
          case None => WorldStep(command = prompt, failure = Some(RuntimeValue.Error(ErrorKind.General, ModuleInputs.endOfInput)))
        }
      }),
    SharedOperation.fixed(declared(BeIntrinsic.FetchText, LibraryTexts.Python.web, "fetch_text"))(
      Java -> call("Web", "fetchText"), Python -> call("web", "fetch_text"), SnapLanguage -> call("reportURL"))(
      Behaviour.NotSimulated("A web page cannot be read in advance.")))

  /** Python's `input()` asks with an empty prompt. */
  override val patterns: Seq[CallPattern] = Seq(CallPattern(Python, Seq("input"), arguments =>
    Option.when(arguments.isEmpty)(call(BeIntrinsic.ReadLine, SourceForm.option("")))))
}
