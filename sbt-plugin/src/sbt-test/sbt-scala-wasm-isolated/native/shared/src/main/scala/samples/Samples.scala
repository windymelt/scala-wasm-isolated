package samples

/** Arrays that both the JVM and the blocks in Wasm build, and checksums that both compute.
 *  Comparing a checksum computed in Wasm with the one computed on the JVM checks the JVM-to-Wasm direction alone,
 *  and comparing an array built in Wasm with the one built on the JVM checks the Wasm-to-JVM direction alone.
 */
object Samples:
  /** Lengths around the multiples of the elements per Long (8 for Byte, 4 for Short, 2 for Int and Float) */
  val lengths: Seq[Int] = Seq(0, 1, 2, 3, 4, 5, 7, 8, 9, 15, 16, 17, 1000)

  private val specialFloats =
    Array(-0.0f, Float.NaN, Float.PositiveInfinity, Float.NegativeInfinity, Float.MinPositiveValue, Float.MaxValue,
      Float.MinValue)
  private val specialDoubles =
    Array(-0.0, Double.NaN, Double.PositiveInfinity, Double.NegativeInfinity, Double.MinPositiveValue, Double.MaxValue,
      Double.MinValue)

  // Negative values, the minimum and the maximum appear
  def bytes(n: Int): Array[Byte] = Array.tabulate(n)(i => (i * 37 + 11).toByte)
  def shorts(n: Int): Array[Short] = Array.tabulate(n)(i => (i * 4099 - 30000).toShort)
  def ints(n: Int): Array[Int] = Array.tabulate(n)(i => if i == 0 then Int.MinValue else i * 0x9e3779b9)
  def longs(n: Int): Array[Long] = Array.tabulate(n)(i => if i == 0 then Long.MinValue else i * 0x9e3779b97f4a7c15L)
  def floats(n: Int): Array[Float] =
    Array.tabulate(n)(i => if i < specialFloats.length then specialFloats(i) else (i - 500) / 3.0f)
  def doubles(n: Int): Array[Double] =
    Array.tabulate(n)(i => if i < specialDoubles.length then specialDoubles(i) else (i - 500) / 3.0)

  /** Sums of the elements weighted by their positions, so that the order and the length of the array count */
  def checksum(xs: Array[Byte]): Long = weighted(xs.length)(i => xs(i).toLong)
  def checksum(xs: Array[Short]): Long = weighted(xs.length)(i => xs(i).toLong)
  def checksum(xs: Array[Int]): Long = weighted(xs.length)(i => xs(i).toLong)
  def checksum(xs: Array[Long]): Long = weighted(xs.length)(i => xs(i))
  /** Floats count by their raw bits, so that -0.0 and NaN are told apart */
  def checksum(xs: Array[Float]): Long = weighted(xs.length)(i => java.lang.Float.floatToRawIntBits(xs(i)).toLong)
  def checksum(xs: Array[Double]): Long = weighted(xs.length)(i => java.lang.Double.doubleToRawLongBits(xs(i)))

  private def weighted(n: Int)(at: Int => Long): Long =
    var s = n.toLong
    var i = 0
    while i < n do
      s = s * 31 + (i + 1) * at(i)
      i += 1
    s
