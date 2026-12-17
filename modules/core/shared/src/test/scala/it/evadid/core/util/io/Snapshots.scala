package it.evadid.core.util.io

/** Reference files a test compares what it writes with. A difference is a change of what is written; when intended,
  * rewrite them with `UPDATE_PERSISTED_SNAPSHOTS=1` (`UPDATE_PERSISTED_SNAPSHOTS=1 sbt "coreJVM/testOnly *SnapshotSpec"`).
  */
object Snapshots {
  private val update = TestFiles.environment("UPDATE_PERSISTED_SNAPSHOTS").contains("1")

  /** Whether the file `path` holds `written`; rewritten instead when updating. */
  def matches(path: String, written: String): Boolean =
    if update then {
      TestFiles.write(path, written);
      true
    }
    else TestFiles.exists(path) && TestFiles.read(path) == written
}
