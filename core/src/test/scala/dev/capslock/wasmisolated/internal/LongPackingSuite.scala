package dev.capslock.wasmisolated.internal

import munit.ScalaCheckSuite
import org.scalacheck.Prop.forAll
import org.scalacheck.{ Arbitrary, Gen }

import java.nio.{ ByteBuffer, ByteOrder }


/** Checks LongPacking against java.nio.ByteBuffer, which defines the layout independently of LongPacking:
 *  the elements written little-endian one after another, read back as little-endian Longs, padded with zeros.
 *  Checking pack and unpack separately against ByteBuffer catches mistakes that a round trip alone would hide,
 *  such as the same wrong bit order on both sides.
 */
class LongPackingSuite extends ScalaCheckSuite:

  /** Longs that ByteBuffer makes from the bytes that write puts for n elements of size bytes each */
  private def layout(n: Int, size: Int)(write: ByteBuffer => Unit): Array[Long] =
    val longs = (n * size + 7) / 8
    val buf = ByteBuffer.allocate(longs * 8).order(ByteOrder.LITTLE_ENDIAN)
    write(buf)
    buf.flip()
    buf.limit(longs * 8)
    val out = new Array[Long](longs)
    buf.asLongBuffer().get(out)
    out

  /** Arrays of every length from 0, so that every remainder modulo the elements per Long appears */
  private def arrays[A: scala.reflect.ClassTag](elem: Gen[A]): Gen[Array[A]] = Gen
    .sized(s => Gen.choose(0, s.max(0)).flatMap(n => Gen.listOfN(n, elem)))
    .map(_.toArray)

  private val bytes = arrays(Arbitrary.arbitrary[Byte])
  private val shorts = arrays(Arbitrary.arbitrary[Short])
  private val ints = arrays(Arbitrary.arbitrary[Int])
  /** Floats from every bit pattern, so that NaNs with any payload and -0.0 appear */
  private val floats = arrays(Arbitrary.arbitrary[Int].map(java.lang.Float.intBitsToFloat))

  private def bits(xs: Array[Float]): Seq[Int] = xs.toSeq.map(java.lang.Float.floatToRawIntBits)

  // Byte

  property("packBytes lays out the bytes as ByteBuffer does"):
    forAll(bytes): xs =>
      LongPacking.packBytes(xs).toSeq == layout(xs.length, 1)(_.put(xs)).toSeq

  property("unpackBytes reads back the bytes from the ByteBuffer layout"):
    forAll(bytes): xs =>
      LongPacking.unpackBytes(layout(xs.length, 1)(_.put(xs)), xs.length).toSeq == xs.toSeq

  // Short

  property("packShorts lays out the shorts as ByteBuffer does"):
    forAll(shorts): xs =>
      LongPacking.packShorts(xs).toSeq == layout(xs.length, 2)(b => xs.foreach(b.putShort)).toSeq

  property("unpackShorts reads back the shorts from the ByteBuffer layout"):
    forAll(shorts): xs =>
      LongPacking.unpackShorts(layout(xs.length, 2)(b => xs.foreach(b.putShort)), xs.length).toSeq == xs.toSeq

  // Int

  property("packInts lays out the ints as ByteBuffer does"):
    forAll(ints): xs =>
      LongPacking.packInts(xs).toSeq == layout(xs.length, 4)(b => xs.foreach(b.putInt)).toSeq

  property("unpackInts reads back the ints from the ByteBuffer layout"):
    forAll(ints): xs =>
      LongPacking.unpackInts(layout(xs.length, 4)(b => xs.foreach(b.putInt)), xs.length).toSeq == xs.toSeq

  // Float (compared by raw bits, because NaN != NaN and -0.0 == 0.0)

  property("packFloats lays out the raw bits of the floats as ByteBuffer does"):
    forAll(floats): xs =>
      LongPacking.packFloats(xs).toSeq == layout(xs.length, 4)(b => bits(xs).foreach(b.putInt)).toSeq

  property("unpackFloats reads back the raw bits of the floats from the ByteBuffer layout"):
    forAll(floats): xs =>
      bits(LongPacking.unpackFloats(layout(xs.length, 4)(b => bits(xs).foreach(b.putInt)), xs.length)) == bits(xs)

  // Number of Longs

  property("pack uses the smallest number of Longs that holds the elements"):
    forAll(Gen.choose(0, 1000)): n =>
      LongPacking.longsForBytes(n) * 8 >= n
        && (LongPacking.longsForBytes(n) - 1) * 8 < n
        && LongPacking.longsForShorts(n) * 4 >= n
        && (LongPacking.longsForShorts(n) - 1) * 4 < n
        && LongPacking.longsForInts(n) * 2 >= n
        && (LongPacking.longsForInts(n) - 1) * 2 < n
        && LongPacking.longsForFloats(n) == LongPacking.longsForInts(n)
end LongPackingSuite
