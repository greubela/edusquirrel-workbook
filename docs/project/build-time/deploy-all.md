# Build time of `deployAll`

Status: **open investigation**. `deployAll` takes several minutes on the Windows development machine, while the same
steps take about a minute in a Linux container.

## What `deployAll` does

`project/BuildCommands.scala` runs `buildClientDeploy`, `buildWorkerDeploy` and `buildServerDeploy` one after another
(on purpose, so that they do not compete for the heap):

- client: `client/fullLinkJS` (Scala.js optimizer, no Closure; about 34 MB JS plus 22 MB source map),
- worker: `worker/fullLinkJS` (about 23 MB JS plus 15 MB source map),
- server: `server/assembly`.

Then each artefact is compared by SHA-256 and copied to `newest`, `stable` and `history` if it changed.

## Measurements

| Step | Linux container (4 cores, `-Xmx8G`), warm compile | Windows, IntelliJ sbt shell |
| --- | --- | --- |
| client link | 32 s | |
| worker link | 24 s | |
| server assembly | 12 s | |
| `deployAll` without changes | 7 s | 340 s (cache 85 %, "2 errors", all artefacts kept) |
| `deployAll` after a change to two core files | | 979 s (core recompile for JS and JVM, both links, assembly) |
| cold compile of client, worker and server | 5 min 20 s | |

The IntelliJ sbt shell runs with a 4 GB heap (not the 8 GB of `.jvmopts`); garbage collection takes about 2 %, so the
heap is not the bottleneck. The difference therefore more likely comes from the environment (virus scan of the large
JS and map files and of `target/`, a non-ASCII character in the path, the IntelliJ shell) or from recompiles the log
does not show.

## Next steps

1. Reproduce a change to one core file in the container and measure the recompile cascade.
2. On the Windows machine: run `deployAll` with `sbt -Dsbt.task.timings=true` and read the two errors with `last`.
3. Candidates: link client and worker in parallel, a virus-scan exclusion for the repository and `target/`, an 8 GB
   heap for the IntelliJ sbt shell, checking whether deployments need source maps.
