package dev.capslock.wasmisolated.exports

import scala.scalajs.wasm.annotation.WasmExport


/** Entry points for passing arrays from the JVM to Wasm (used by the wasmIsolated runtime).
 *
 *  GraalWasm cannot take a JVM int[] directly. The runtime first creates a Wasm array with these functions,
 *  writes the elements from the JVM side, and then passes the array to the block's function.
 */
object Alloc {
  @WasmExport("wasmIsolated_alloc_Byte") def byte(n: Int): Array[Byte] = new Array[Byte](n)
  @WasmExport("wasmIsolated_alloc_Short") def short(n: Int): Array[Short] = new Array[Short](n)
  @WasmExport("wasmIsolated_alloc_Int") def int(n: Int): Array[Int] = new Array[Int](n)
  @WasmExport("wasmIsolated_alloc_Long") def long(n: Int): Array[Long] = new Array[Long](n)
  @WasmExport("wasmIsolated_alloc_Float") def float(n: Int): Array[Float] = new Array[Float](n)
  @WasmExport("wasmIsolated_alloc_Double") def double(n: Int): Array[Double] = new Array[Double](n)
}
