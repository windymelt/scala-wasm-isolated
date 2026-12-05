package dev.capslock.wasmisolated.internal

/** Packs arrays of elements smaller than 8 bytes into Array[Long], and unpacks them.
 *
 *  With a separate heap (SandboxPolicy.ISOLATED), every element that the JVM reads from or writes to a Wasm array
 *  crosses the heap boundary, at about the same cost whatever the size of the element. So arrays of Byte, Short,
 *  Int and Float cross the boundary as Array[Long], with several elements in each Long.
 *
 *  Element p is stored in Long p / k (k elements per Long), at bit offset (p % k) * (bits of the element), that is,
 *  little-endian. The last Long holds zeros after the last element. Float is stored as its raw bits
 *  (floatToRawIntBits), so every bit pattern, NaN included, is kept.
 *
 *  This file is compiled both by core (Scala 3, on the JVM) and by exports (Scala 2.13, into Wasm), so that
 *  both sides of the boundary use the same code.
 */
object LongPacking {

  /** Number of Longs that hold n elements of Byte */
  def longsForBytes(n: Int): Int = (n + 7) / 8

  /** Packs a into Longs, 8 elements per Long */
  def packBytes(a: Array[Byte]): Array[Long] = {
    val out = new Array[Long](longsForBytes(a.length))
    var p = 0
    while (p < a.length) {
      val j = p % 8
      out(p / 8) |= (a(p).toLong & 0xffL) << (8 * j)
      p += 1
    }
    out
  }

  /** Unpacks the first n elements of Byte from Longs packed by packBytes */
  def unpackBytes(longs: Array[Long], n: Int): Array[Byte] = {
    val a = new Array[Byte](n)
    var p = 0
    while (p < n) {
      val l = longs(p / 8)
      val j = p % 8
      a(p) = (l >>> (8 * j)).toByte
      p += 1
    }
    a
  }

  /** Number of Longs that hold n elements of Short */
  def longsForShorts(n: Int): Int = (n + 3) / 4

  /** Packs a into Longs, 4 elements per Long */
  def packShorts(a: Array[Short]): Array[Long] = {
    val out = new Array[Long](longsForShorts(a.length))
    var p = 0
    while (p < a.length) {
      val j = p % 4
      out(p / 4) |= (a(p).toLong & 0xffffL) << (16 * j)
      p += 1
    }
    out
  }

  /** Unpacks the first n elements of Short from Longs packed by packShorts */
  def unpackShorts(longs: Array[Long], n: Int): Array[Short] = {
    val a = new Array[Short](n)
    var p = 0
    while (p < n) {
      val l = longs(p / 4)
      val j = p % 4
      a(p) = (l >>> (16 * j)).toShort
      p += 1
    }
    a
  }

  /** Number of Longs that hold n elements of Int */
  def longsForInts(n: Int): Int = (n + 1) / 2

  /** Packs a into Longs, 2 elements per Long */
  def packInts(a: Array[Int]): Array[Long] = {
    val out = new Array[Long](longsForInts(a.length))
    var p = 0
    while (p < a.length) {
      val j = p % 2
      out(p / 2) |= (a(p).toLong & 0xffffffffL) << (32 * j)
      p += 1
    }
    out
  }

  /** Unpacks the first n elements of Int from Longs packed by packInts */
  def unpackInts(longs: Array[Long], n: Int): Array[Int] = {
    val a = new Array[Int](n)
    var p = 0
    while (p < n) {
      val l = longs(p / 2)
      val j = p % 2
      a(p) = (l >>> (32 * j)).toInt
      p += 1
    }
    a
  }

  /** Number of Longs that hold n elements of Float */
  def longsForFloats(n: Int): Int = (n + 1) / 2

  /** Packs a into Longs, 2 elements per Long */
  def packFloats(a: Array[Float]): Array[Long] = {
    val out = new Array[Long](longsForFloats(a.length))
    var p = 0
    while (p < a.length) {
      val j = p % 2
      out(p / 2) |= (java.lang.Float.floatToRawIntBits(a(p)).toLong & 0xffffffffL) << (32 * j)
      p += 1
    }
    out
  }

  /** Unpacks the first n elements of Float from Longs packed by packFloats */
  def unpackFloats(longs: Array[Long], n: Int): Array[Float] = {
    val a = new Array[Float](n)
    var p = 0
    while (p < n) {
      val l = longs(p / 2)
      val j = p % 2
      a(p) = java.lang.Float.intBitsToFloat((l >>> (32 * j)).toInt)
      p += 1
    }
    a
  }
}
