package greeting

import io.bullet.borer.derivation.MapBasedCodecs.derived
import io.bullet.borer.Codec

final case class Greeting(to: String, times: Int) derives Codec
