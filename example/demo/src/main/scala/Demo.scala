import scala.concurrent.duration.*
import dev.capslock.wasmisolated.*
import shop.*

/** 1. Only the block runs as Wasm. The outer n is captured as a value */
def fibonacci(n: Long): Long =
  wasmIsolated:
    def fib(k: Long): Long = if k < 2 then k else fib(k - 1) + fib(k - 2)
    fib(n)

// The Limits in the context set the limits for 2 and 3
given Limits = Limits(
  timeout = 500.millis,
  maxHeap = "32MB",
)

/** 2. A computation that never ends */
def spin(): Long = wasmIsolated:
  var i = 0L
  while i >= 0 do i = (i + 1) % 1000
  i

/** 3. A computation that exhausts memory */
def hog(): Int = wasmIsolated:
  var keep = List.empty[Array[Long]]
  while true do keep = Array.ofDim[Long](1 << 16) :: keep
  keep.length

/** 4. Recursion that is too deep */
def deep(): Long = wasmIsolated:
  def down(k: Long): Long = if k == 0 then 0 else 1 + down(k - 1)
  down(100_000_000L)

/** 5. Captures an array and returns an array */
def evens(xs: Array[Int]): Array[Int] = wasmIsolated:
  xs.filter(_ % 2 == 0).map(_ * 10)

/** 6. Captures a case class and returns a case class (passed as CBOR bytes with borer; the types are in shared/) */
def checkout(order: Order): Receipt =
  wasmIsolated:
    import shop.Receipt // The block does not inherit the caller's imports
    val lines = order.items.map(i => s"${i.name} x${i.quantity} = ${i.unitPrice * i.quantity}")
    val subtotal = order.items.map(i => i.unitPrice * i.quantity).sum
    val discount = if order.coupon.contains("BEER10") then subtotal / 10 else 0
    Receipt(lines, subtotal - discount, discount)

def attempt[A](label: String)(body: => A): Unit =
  try println(s"$label: ${body}")
  catch case e: IsolationFailure => println(s"$label: ${e.getMessage}")

@main def demo(): Unit =
  attempt("fib(32)")(fibonacci(32))
  attempt("Computation that never ends")(spin())
  attempt("Computation that exhausts memory")(hog())
  attempt("Recursion that is too deep")(deep())
  attempt("Passing arrays")(evens(Array(1, 2, 3, 4, 5, 6)).mkString("[", ", ", "]"))
  attempt("Passing case classes")(
    checkout(Order("Meru", List(Item("Sushi", 1800, 2), Item("Beer", 600, 3)), Some("BEER10")))
  )
  // 7. After the stops, the JVM and other blocks keep running normally
  attempt("fib(20) afterwards")(fibonacci(20))
