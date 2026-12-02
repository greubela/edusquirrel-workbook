package it.evadid.vm.conversion

import it.evadid.vm.conversion.project.*

/** Public Layer 0 I/O. Derivation and conversion remain in the language pipelines. */
object ProgrammingStateConverter {
  def readText(text: String, kind: SourceKind): RawProgram =
    RawProgram(Vector(RawModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text)))

  def writeProject(raw: RawProgram, format: ProgrammingProjectFormat): Array[Byte] = ProjectCodec.writeProject(raw, format)
}
