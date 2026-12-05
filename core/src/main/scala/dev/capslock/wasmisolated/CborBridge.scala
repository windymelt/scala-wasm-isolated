package dev.capslock.wasmisolated

import io.bullet.borer.{ Cbor, Decoder, Encoder }


/** Values that are neither numbers nor arrays of numbers cross the Wasm boundary as CBOR bytes encoded with borer (used by the macro) */
object CborBridge:
  def toBytes[A](value: A)(using Encoder[A]): Array[Byte] = Cbor.encode(value).toByteArray
  def fromBytes[A](bytes: Array[Byte])(using Decoder[A]): A = Cbor.decode(bytes).to[A].value
