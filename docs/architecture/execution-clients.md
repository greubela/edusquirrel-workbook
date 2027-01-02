# Execution clients and backend selection

`ExecutionClient` is the common command interface for local, HTTP server and browser-worker
([worker backend](worker-execution-backend.md)) execution. The transport (`ExecutionCommandFactory`, clients, formats)
lives in `distribution`; each command is declared next to its domain (e.g. `WorkerCommands` in `vm.worker`,
`SQLCommands` in `workbook.sync`), and [`Commands`](../../modules/core/shared/src/main/scala/it/evadid/workbook/registry/Commands.scala)
in `workbook.registry` lists them all. The transport reads a command's policies (privacy filter, audit log, login,
worker or backend) from that list as a `given CommandRegistry`, so it never imports the commands' domains. Handlers live
where their dependencies are available.

## Choose an executor explicitly

| Executor | Where code runs | Suitable work |
| --- | --- | --- |
| `LocalExecutionClient` | Calling process/event loop | Small shared calculations; handlers already running on the JVM server |
| `RemoteExecutionClient` via `fullInfo.defaults.backendExecutor` | HTTP/JVM backend | Database, accounts and other server-only services |
| `WebWorkerExecutionClient` via `PageWorkers.page.shared` | Dedicated browser worker | Registered DOM-independent CPU jobs without occupying the GUI event loop |
| `ExecutionClientChain` | The first member client that takes the command | Finding a command's handler; falling back where a client gives no answer |
| `ParallelExecutionClient` | A member client with room | Several equal workers side by side (the page's program-form workers) |

A Scala.js `Future` on the main context is scheduling, not another thread: heavy local work still blocks the GUI. A
worker has its own event loop but no document, Laminar or UI services; a backend only the services installed there. An
executor runs only the commands registered with it.

A chain goes on to its next client only when one gives no answer (a worker that cannot be loaded or crashed, an
unreachable server); an answer that reports an error of the command is the result, since another client would compute
the same, and a request that ran out of time is not started over. A parallel client lets each member run `perClient`
commands at a time; the others wait in its queue in order, so a slow job never holds up one that another member could
run, and later members (workers created on their first request) start only while the earlier ones are busy.

`backendExecutor` captures the signed token when created (`backendExecutorWithCredentials(token)` binds a specific
session); outstanding requests keep it after a user switch. Workers receive no credentials, so commands needing server
authorization never run locally or in a worker.

## Define a typed command

This example is complete for local execution. Put its request/response and factory
in shared core when browser, worker or server consumers need them:

```scala
import it.evadid.distribution.command.ExecutionCommandFactory
import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global
import upickle.default.ReadWriter

case class SquareRequest(value: Int) derives ReadWriter
case class SquareResponse(value: Long) derives ReadWriter
val square = ExecutionCommandFactory[SquareRequest, SquareResponse]("example.square")
val local = square.toLocalExecutionClient((request, _) =>
  Future.successful(SquareResponse(request.value.toLong * request.value.toLong)))
val result: Future[SquareResponse] =
  square.sendCommandTo(local, SquareRequest(7)).map(_.result)
```

`sendCommandTo` fails its future on command errors; `handleCommand[O]` returns `ExecutionInfo[O]`
(`ExecutionSuccess` or `ExecutionFailure`). On the wire, `ExecutionClientResponse` carries the serialized result or
exception, timestamps and logs, so both sides need the request and response codecs.

## Progress before the result

A command may report updates before its result through an
[`ExecutionProgress`](../../modules/core/shared/src/main/scala/it/evadid/distribution/command/ExecutionProgress.scala):
handlers built with `toReportingLocalExecutionClient` receive one, and callers pass one to `sendCommandTo` or
`executeResponse` (default: ignored). Chains and parallel clients pass it on; the worker posts each update as a
`WorkerExecutionProtocol.Progress` of the request before its `Response`; the HTTP backend drops updates. A result
must therefore never depend on its progress. `ExecutionProgress.started` marks when the work begins, from which the
worker client counts its time limit: `toLocalExecutionClient` handlers start at once, a reporting handler calls it
itself (a Python job once Pyodide is loaded and earlier jobs are done; loading Pyodide ahead reports no start).

```scala
import it.evadid.distribution.command.ExecutionProgress
val counting = ExecutionCommandFactory[Int, Int]("example.count")
val local = counting.toReportingLocalExecutionClient((to, _, progress) => {
  (1 to to).foreach(progress.send(_))
  Future.successful(to)
})
counting.sendCommandTo(local, 3, progress = ExecutionProgress.of[Int](println)) // prints 1, 2, 3
```

Declaring a factory registers no remote handler: add it to `Commands.backend` or `Commands.worker`, server handlers to
[`BackendCommandHandler`](../../modules/server/src/main/scala/it/evadid/server/commands/BackendCommandHandler.scala)'s
table (with their [access rule](backend-server.md#contracts)) and worker handlers to `WorkerCommandHandler`.

## Call a backend command

Server-only services use `fullInfo.defaults.backendExecutor`. Example: mail the
logged-in user a generated file and an uploaded one (`SendMailRequest` in
[`MailCommands`](../../modules/core/shared/src/main/scala/it/evadid/workbook/session/MailCommands.scala)):

```scala
import it.evadid.core.datastructures.file.{CopyrightInfo, NamedDataFileDescription}
import it.evadid.workbook.session.MailCommands.{SendMailRequest, SendMailResponse, sendMailCommand}
import it.evadid.homepage.control.model.FullInfo
import org.scalajs.dom
import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global

def mailAnswersToMe(fullInfo: FullInfo, answersCsv: String, picked: dom.File): Future[SendMailResponse] =
  fullInfo.current.userInfo.map(_.user.mail) match {
    case None => Future.failed(IllegalStateException("Log in to receive the mail."))
    case Some(ownMail) =>
      val answers = NamedDataFileDescription("answers.csv", answersCsv.getBytes("UTF-8"),
        CopyrightInfo.unknownCopyrightInfo, Some("text/csv;charset=utf-8"))
      val request = fullInfo.contentControl.fileFactory.fromFile(picked).loadData()
        .map(upload => SendMailRequest(ownMail, "Meine Antworten", "Im Anhang meine Antworten.", List(answers, upload)))
      sendMailCommand.waitAndSendCommandTo(fullInfo.defaults.backendExecutor, request).map(_.result)
  }
```

Mail goes only to the requester's own address; the decoded body is limited to 100 MB. An attachment travels as name,
declared media type, copyright and Base64 bytes, never its source location. Nameless attachments (name `data:` URL
content explicitly), names with control characters and invalid media types fail with a message; without a declared
type the file name decides.

## Build and verify

```sh
sbt buildClientDev buildWorkerDev
sbt 'coreJVM/testOnly *ExecutionInfoIntegrationSpec'
sbt 'coreJS/testOnly *WorkerExecutionSpec'
sbt 'worker/testOnly *BackendWorkerTest'
npm run test:workbooks -- worker-execution
```
