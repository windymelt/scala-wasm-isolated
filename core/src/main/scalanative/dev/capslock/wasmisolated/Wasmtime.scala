package dev.capslock.wasmisolated

import scala.scalanative.unsafe.*


/** The part of the Wasmtime C API (wasmtime.h) that WasmRuntime uses.
 *
 *  Opaque C types are Ptr[Byte]. Structs that the C API reads or writes through pointers (wasmtime_val_t,
 *  wasmtime_extern_t, wasmtime_instance_t, wasmtime_arrayref_t and wasm_byte_vec_t) are buffers of the sizes in Layout.
 */
@link("wasmtime")
@extern
private[wasmisolated] object Wasmtime:
  def wasm_config_new(): Ptr[Byte] = extern
  def wasmtime_config_wasm_gc_set(config: Ptr[Byte], enable: CBool): Unit = extern
  def wasmtime_config_wasm_exceptions_set(config: Ptr[Byte], enable: CBool): Unit = extern
  def wasmtime_config_epoch_interruption_set(config: Ptr[Byte], enable: CBool): Unit = extern
  def wasm_engine_new_with_config(config: Ptr[Byte]): Ptr[Byte] = extern
  def wasmtime_engine_increment_epoch(engine: Ptr[Byte]): Unit = extern

  def wasmtime_module_new(engine: Ptr[Byte], wasm: Ptr[Byte], len: CSize, out: Ptr[Ptr[Byte]]): Ptr[Byte] = extern

  def wasmtime_store_new(engine: Ptr[Byte], data: Ptr[Byte], finalizer: Ptr[Byte]): Ptr[Byte] = extern
  def wasmtime_store_context(store: Ptr[Byte]): Ptr[Byte] = extern

  def wasmtime_store_limiter(
      store: Ptr[Byte],
      memorySize: CLongLong,
      tableElements: CLongLong,
      instances: CLongLong,
      tables: CLongLong,
      memories: CLongLong,
  ): Unit = extern

  def wasmtime_store_delete(store: Ptr[Byte]): Unit = extern
  def wasmtime_context_set_epoch_deadline(context: Ptr[Byte], ticksBeyondCurrent: CUnsignedLongLong): Unit = extern

  def wasmtime_instance_new(
      context: Ptr[Byte],
      module: Ptr[Byte],
      imports: Ptr[Byte],
      nimports: CSize,
      instance: Ptr[Byte],
      trap: Ptr[Ptr[Byte]],
  ): Ptr[Byte] = extern

  def wasmtime_instance_export_get(
      context: Ptr[Byte],
      instance: Ptr[Byte],
      name: CString,
      nameLen: CSize,
      item: Ptr[Byte],
  ): CBool = extern

  def wasmtime_func_call(
      context: Ptr[Byte],
      func: Ptr[Byte],
      args: Ptr[Byte],
      nargs: CSize,
      results: Ptr[Byte],
      nresults: CSize,
      trap: Ptr[Ptr[Byte]],
  ): Ptr[Byte] = extern

  /** Stores a new root in out, which the caller must release with wasmtime_arrayref_unroot */
  def wasmtime_anyref_as_array(context: Ptr[Byte], anyref: Ptr[Byte], out: Ptr[Byte]): CBool = extern
  def wasmtime_arrayref_len(context: Ptr[Byte], array: Ptr[Byte], out: Ptr[CUnsignedInt]): Ptr[Byte] = extern

  def wasmtime_arrayref_get(context: Ptr[Byte], array: Ptr[Byte], index: CUnsignedInt, out: Ptr[Byte]): Ptr[Byte] =
    extern

  def wasmtime_arrayref_set(context: Ptr[Byte], array: Ptr[Byte], index: CUnsignedInt, value: Ptr[Byte]): Ptr[Byte] =
    extern

  def wasmtime_arrayref_unroot(array: Ptr[Byte]): Unit = extern
  def wasmtime_val_unroot(value: Ptr[Byte]): Unit = extern

  def wasmtime_error_message(error: Ptr[Byte], message: Ptr[Byte]): Unit = extern
  def wasmtime_error_delete(error: Ptr[Byte]): Unit = extern
  def wasm_trap_message(trap: Ptr[Byte], message: Ptr[Byte]): Unit = extern
  def wasmtime_trap_code(trap: Ptr[Byte], code: Ptr[Byte]): CBool = extern
  def wasm_trap_delete(trap: Ptr[Byte]): Unit = extern
  def wasm_byte_vec_delete(vec: Ptr[Byte]): Unit = extern
end Wasmtime


/** Sizes, offsets and constants of the C API on 64-bit platforms (checked against wasmtime.h of Wasmtime 48) */
private[wasmisolated] object Layout:
  /** wasmtime_val_t: a 1-byte kind, then the value (wasmtime_valunion_t) at offset 8 */
  val ValSize = 32
  val ValOf = 8
  /** wasmtime_extern_t: a 1-byte kind, then the value at offset 8 */
  val ExternSize = 32
  val ExternOf = 8
  val InstanceSize = 16
  val ArrayRefSize = 24
  /** wasm_byte_vec_t: size_t size, then char* data at offset 8 */
  val ByteVecSize = 16

  val KindI32: Byte = 0
  val KindI64: Byte = 1
  val KindF32: Byte = 2
  val KindF64: Byte = 3
  val KindAnyRef: Byte = 7
  val ExternFunc: Byte = 0

  val TrapInterrupt: Byte = 10
