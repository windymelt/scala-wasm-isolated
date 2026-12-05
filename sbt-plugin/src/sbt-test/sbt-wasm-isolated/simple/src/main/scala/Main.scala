import scala.concurrent.duration.*
import wasmisolated.*
import greeting.Greeting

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

@main def check(): Unit =
  given Limits = Limits(timeout = 300.millis, maxHeap = "32MB")
  assert(fib(20) == 6765L, "fib")
  assert(evens(Array(1, 2, 3, 4)).toSeq == Seq(2, 4), "evens")
  assert(greet(Greeting("wasm", 2)) == "hello, wasm; hello, wasm", "greet")
  val stopped = try { spin(); false } catch case _: TimedOut => true
  assert(stopped, "timeout")
  assert(fib(10) == 55L, "fib after timeout")
  println("wasm-isolated: ok")
