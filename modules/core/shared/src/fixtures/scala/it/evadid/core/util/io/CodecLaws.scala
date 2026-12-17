package it.evadid.core.util.io

import munit.{Assertions, Location}
import upickle.default.{ReadWriter, read, readBinary, write, writeBinary}

/** The law every codec keeps, for specs on all platforms: a value reads back from what its codec writes. */
object CodecLaws extends Assertions {

  /** `value` reads back equal from its JSON text and from its MessagePack bytes; returns the copy read from JSON. */
  def assertRoundTrips[T: ReadWriter](value: T)(using Location): T = {
    val restored = read[T](write(value))
    assertEquals(restored, value)
    assertEquals(readBinary[T](writeBinary(value)), value)
    restored
  }
}
