package it.evadid.vm.blocks

import it.evadid.core.datastructures.color.RGBColor

/** Block drawings for tests that do not read `colors.css`: every colour of the palette distinct. */
object BlockFixtures {
  val palette: BlockPalette = BlockPalette.fromTokens { token =>
    val hash = token.hashCode
    RGBColor(hash & 0xff, (hash >> 8) & 0xff, (hash >> 16) & 0xff)
  }

  val rendering: BlockRenderingConfig = BlockRenderingConfig(palette)
}
