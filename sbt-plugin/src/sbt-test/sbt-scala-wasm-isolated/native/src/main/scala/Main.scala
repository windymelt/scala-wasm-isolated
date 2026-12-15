import scala.concurrent.duration.*
import dev.capslock.wasmisolated.*
import greeting.Greeting
import samples.Samples

def fib(n: Long)(using Limits): Long =
  wasmIsolated:
    def go(k: Long): Long = if k < 2 then k else go(k - 1) + go(k - 2)
    go(n)

def evens(xs: Array[Int])(using Limits): Array[Int] =
  wasmIsolated { xs.filter(_ % 2 == 0) }

def greet(g: Greeting)(using Limits): String =
  wasmIsolated { List.fill(g.times)(s"hello, ${g.to}").mkString("; ") }

def spin()(using Limits): Long =
  wasmIsolated:
    var i = 0L
    while i >= 0 do i = (i + 1) % 1000
    i

// Each array type in both directions (see Samples). The source of a block is compiled without the imports of
// this file, so the blocks name samples.Samples in full
def inBytes(xs: Array[Byte])(using Limits): Long = wasmIsolated { samples.Samples.checksum(xs) }
def inShorts(xs: Array[Short])(using Limits): Long = wasmIsolated { samples.Samples.checksum(xs) }
def inInts(xs: Array[Int])(using Limits): Long = wasmIsolated { samples.Samples.checksum(xs) }
def inLongs(xs: Array[Long])(using Limits): Long = wasmIsolated { samples.Samples.checksum(xs) }
def inFloats(xs: Array[Float])(using Limits): Long = wasmIsolated { samples.Samples.checksum(xs) }
def inDoubles(xs: Array[Double])(using Limits): Long = wasmIsolated { samples.Samples.checksum(xs) }

def outBytes(n: Int)(using Limits): Array[Byte] = wasmIsolated { samples.Samples.bytes(n) }
def outShorts(n: Int)(using Limits): Array[Short] = wasmIsolated { samples.Samples.shorts(n) }
def outInts(n: Int)(using Limits): Array[Int] = wasmIsolated { samples.Samples.ints(n) }
def outLongs(n: Int)(using Limits): Array[Long] = wasmIsolated { samples.Samples.longs(n) }
def outFloats(n: Int)(using Limits): Array[Float] = wasmIsolated { samples.Samples.floats(n) }
def outDoubles(n: Int)(using Limits): Array[Double] = wasmIsolated { samples.Samples.doubles(n) }

/** Updates a copy of the passed array inside Wasm */
def zeroFirst(xs: Array[Byte])(using Limits): Array[Byte] =
  wasmIsolated:
    val ys = xs.clone()
    if ys.nonEmpty then ys(0) = 0
    ys

def checkArrays()(using Limits): Unit =
  def same[A](label: String, n: Int, actual: Array[A], expected: Array[A], bits: A => Long): Unit =
    assert(actual.length == expected.length, s"$label n=$n: length ${actual.length} != ${expected.length}")
    assert(actual.indices.forall(i => bits(actual(i)) == bits(expected(i))), s"$label n=$n: elements differ")
  for n <- Samples.lengths do
    assert(inBytes(Samples.bytes(n)) == Samples.checksum(Samples.bytes(n)), s"in Byte n=$n")
    assert(inShorts(Samples.shorts(n)) == Samples.checksum(Samples.shorts(n)), s"in Short n=$n")
    assert(inInts(Samples.ints(n)) == Samples.checksum(Samples.ints(n)), s"in Int n=$n")
    assert(inLongs(Samples.longs(n)) == Samples.checksum(Samples.longs(n)), s"in Long n=$n")
    assert(inFloats(Samples.floats(n)) == Samples.checksum(Samples.floats(n)), s"in Float n=$n")
    assert(inDoubles(Samples.doubles(n)) == Samples.checksum(Samples.doubles(n)), s"in Double n=$n")
    same("out Byte", n, outBytes(n), Samples.bytes(n), _.toLong)
    same("out Short", n, outShorts(n), Samples.shorts(n), _.toLong)
    same("out Int", n, outInts(n), Samples.ints(n), _.toLong)
    same("out Long", n, outLongs(n), Samples.longs(n), identity)
    same("out Float", n, outFloats(n), Samples.floats(n), f => java.lang.Float.floatToRawIntBits(f).toLong)
    same("out Double", n, outDoubles(n), Samples.doubles(n), java.lang.Double.doubleToRawLongBits)
    val xs = Samples.bytes(n)
    val ys = zeroFirst(xs)
    assert(xs.sameElements(Samples.bytes(n)), s"the passed array changed n=$n")
    assert(ys.drop(1).sameElements(xs.drop(1)) && ys.headOption.forall(_ == 0), s"zeroFirst n=$n")

@main def check(): Unit =
  given Limits = Limits(timeout = 300.millis, maxHeap = "32MB")
  assert(fib(20) == 6765L, "fib")
  assert(evens(Array(1, 2, 3, 4)).toSeq == Seq(2, 4), "evens")
  assert(greet(Greeting("wasm", 2)) == "hello, wasm; hello, wasm", "greet")
  val stopped = try { spin(); false } catch case _: TimedOut => true
  assert(stopped, "timeout")
  assert(fib(10) == 55L, "fib after timeout")
  checkArrays()
  println("wasm-isolated: ok")
