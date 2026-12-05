package dev.capslock.wasmisolated

import scala.concurrent.duration.*


/** Limits for a single run of a wasmIsolated block */
final case class Limits(timeout: FiniteDuration = 2.seconds, maxHeap: String = "64MB")

object Limits:
  /** Used when no Limits is in the context */
  given default: Limits = Limits()


/** A block was stopped or failed */
sealed abstract class IsolationFailure(message: String) extends RuntimeException(message)


final class TimedOut(val limit: FiniteDuration) extends IsolationFailure(
  s"Stopped because it did not finish within ${limit.toMillis} ms"
)


final class OutOfMemory(val limit: String) extends IsolationFailure(
  s"Stopped because it exceeded the heap limit of $limit"
)


final class Crashed(detail: String) extends IsolationFailure(s"Wasm execution failed: $detail")
