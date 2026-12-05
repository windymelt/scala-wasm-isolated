package dev.capslock.wasmisolated.exports

import dev.capslock.wasmisolated.internal.LongPacking

import scala.scalajs.wasm.annotation.WasmExport


/** Entry points for passing arrays of elements smaller than 8 bytes (used by the wasmIsolated runtime).
 *
 *  The runtime moves these arrays across the heap boundary as Array[Long] (see LongPacking).
 *  `wasmIsolated_unpack_*` turns an Array[Long] written by the JVM into an array of the element type,
 *  and `wasmIsolated_pack_*` turns an array of the element type into an Array[Long] for the JVM to read.
 */
object Batch {

  @WasmExport("wasmIsolated_unpack_Byte")
  def unpackByte(longs: Array[Long], n: Int): Array[Byte] = LongPacking.unpackBytes(longs, n)

  @WasmExport("wasmIsolated_pack_Byte")
  def packByte(a: Array[Byte]): Array[Long] = LongPacking.packBytes(a)

  @WasmExport("wasmIsolated_unpack_Short")
  def unpackShort(longs: Array[Long], n: Int): Array[Short] = LongPacking.unpackShorts(longs, n)

  @WasmExport("wasmIsolated_pack_Short")
  def packShort(a: Array[Short]): Array[Long] = LongPacking.packShorts(a)

  @WasmExport("wasmIsolated_unpack_Int")
  def unpackInt(longs: Array[Long], n: Int): Array[Int] = LongPacking.unpackInts(longs, n)

  @WasmExport("wasmIsolated_pack_Int")
  def packInt(a: Array[Int]): Array[Long] = LongPacking.packInts(a)

  @WasmExport("wasmIsolated_unpack_Float")
  def unpackFloat(longs: Array[Long], n: Int): Array[Float] = LongPacking.unpackFloats(longs, n)

  @WasmExport("wasmIsolated_pack_Float")
  def packFloat(a: Array[Float]): Array[Long] = LongPacking.packFloats(a)
}
