# wasmIsolated example

`demo` is an example application using wasmIsolated. `shared/src/main/scala` contains sources compiled for both the JVM and Wasm (case classes and image processing). This document describes how to run the demo and records the results measured with it.

## Running

The example builds with sbt 2.x. It uses version `0.1.0-SNAPSHOT` of the libraries and the plugin, published with `publishLocal` from the root build. Run the following in the root first.

```sh
sbt 'set ThisBuild / version := "0.1.0-SNAPSHOT"; publishLocal'
```

To use another version, pass it with `sbt -DwasmIsolated.version=<version>`.

```sh
cd example
sbt demo/run                     # demo (computation, timeout, out of memory, too-deep recursion)
sbt "demo/runMain bench.measure" # measurements
sbt "demo/runMain bench.errors"  # list of compile errors reported by the macro
sbt "demo/runMain bench.arrays"  # checks and measurements for passing arrays
sbt "demo/runMain bench.cbor"    # checks and measurements for passing case classes, Strings and so on as CBOR (borer)
sbt "demo/runMain bench.images"  # checks and measurements for isolated image processing
sbt "demo/runMain bench.imagesJvm" # for comparison, processes the crafted images directly on the JVM (takes about a minute)
sbt "demo/runMain bench.convertFile in.png out.qoi 2"  # converts a file
sbt "demo/runMain bench.pngCheck /tmp/pngcases"  # compares the DEFLATE and PNG decoders with other implementations (create the input with tools/png_cases.py)
```

## Measurements (2026-11-26, 4-core cloud VM, OpenJDK 21.0.13)

The measurements in this section and in *Isolating image processing* were taken before arrays were passed as `Array[Long]`. See *Measurements after packing arrays into `Array[Long]`* for the transfer times after the change.

Output of `sbt demo/run`:

```
fib(32): 2178309
Computation that never ends: Stopped because it did not finish within 500 ms
Computation that exhausts memory: Stopped because it exceeded the heap limit of 32MB
Recursion that is too deep: Wasm execution failed: call stack exhausted
Passing arrays: [20, 40, 60]
Passing case classes: Receipt(List(Sushi x2 = 3600, Beer x3 = 1800),4860,540)
fib(20) afterwards: 6765
```

| Measured | Result |
|---|---|
| fib(35), JVM (the same Scala code) | 50-70 ms |
| fib(35), wasmIsolated (ISOLATED, second and later calls) | 60-140 ms |
| fib(35), wasmIsolated (UNTRUSTED, second and later calls) | 160-620 ms |
| fib(35), the same main.wasm on Node.js 22 | 63 ms |
| First call (creates the separate heap and the instance) | about 600 ms |
| One small call (`a + b`) | about 15-20 µs (including registering the timer) |
| Time to stop a runaway block with a limit of 100 ms / 500 ms / 1 s | 125-130 ms / 505 ms / 1,005 ms |
| From `clean` to running the demo (excluding sbt startup) | 16 s |
| Size of main.wasm (5 blocks) | 44.9 KB |

Passing arrays (2026-11-27, ISOLATED, `sbt "demo/runMain bench.arrays"`):

| Elements in `Array[Int]` | Capture | Return | Round trip (`xs.reverse`) |
|---|---|---|---|
| 1,000 | 2.6-3.9 ms | 2.1-3.0 ms | 5.3-6.0 ms |
| 100,000 | 109-122 ms | 115-116 ms | 241-243 ms |
| 1,000,000 | 1.10-1.14 s | 1.18-1.24 s | 2.35-2.40 s |

- About 1.1-1.2 µs per element, because each element makes a round trip between Java and the separate heap (`getArrayElement` and `as(int[].class)` were about equally fast).
- Round-tripped values matched for all six types (`Byte` / `Short` / `Int` / `Long` / `Float` / `Double`) and for empty arrays.

Passing values as CBOR (borer 1.19.0) (2026-11-27, ISOLATED, `sbt "demo/runMain bench.cbor"`, second and later calls):

| Items in `Order` (CBOR size) | Sum on the JVM | Capture and sum | Round trip of `Order` |
|---|---|---|---|
| 10 (406 bytes) | 0.02 ms | 2.6-3.9 ms | 5.9-6.8 ms |
| 1,000 (37,936 bytes) | 0.3-0.6 ms | 68-122 ms | 130-135 ms |
| 10,000 (388,936 bytes) | 2.6-2.7 ms | 452-505 ms | 979-1,006 ms |

- Round trips of `String`, `List[Int]`, `Map[String, Int]` and a case class gave matching values.
- We believe most of the time goes to copying the bytes one element at a time (about 1.2 µs per byte), but we have not measured it separately from borer's processing (unverified).
- Linking borer grew main.wasm from 44.9 KB to 497 KB (14 blocks).
- We ran the measurements several times on the same VM, and they varied widely, so the tables show ranges.
- After switching to compiling blocks with Scala 3 (20:52 UTC the same day), fib(35) took 31-38 ms on the JVM and 73-96 ms with wasmIsolated (ISOLATED), and the first call took 351 ms. The whole VM had become faster, so these numbers cannot be compared directly with the table above.
- We believe UNTRUSTED is slower because of the limits it requires, such as `sandbox.MaxStackFrames`, but we have not isolated the cause (unverified).
- For comparison: on JDK 21, `Thread.stop` throws `UnsupportedOperationException`, and `Thread.interrupt` did not stop a pure computation loop (checked with `Stop.java`).

## Isolating image processing (2026-11-27)

`shared/src/main/scala/imaging/` contains small image processing code written without external libraries. It is compiled for both the JVM and Wasm, so the same code can be called on the JVM and inside blocks.

- `Png`: reads PNG. Non-interlaced images of every color type, with bit depths 1/2/4/8 for gray and palette and 8/16 for the others (16-bit samples use the upper 8 bits). The tRNS chunk is read only for palette images.
- `Inflate`: inflates zlib and DEFLATE. Written from scratch because the Scala.js standard library has no `java.util.zip` (checked in the scalajs-javalib 1.23.0 jar). Huffman codes are decoded one bit at a time (as in puff.c, which comes with zlib).
- `Qoi`: reads and writes [QOI](https://qoiformat.org/), a lossless format that encodes pixels compactly as runs of the previous pixel and differences from it.
- `Pnm`: reads PGM (P5) and PPM (P6), and writes PPM.
- `Ops`: box blur and grayscale.
- `Convert.grayBlur`: detects the format (PNG, QOI or PNM) from the first bytes, decodes, blurs, converts to grayscale and returns QOI.

```scala
def grayBlurIsolated(input: Array[Byte], radius: Int)(using Limits): Array[Byte] =
  wasmIsolated { imaging.Convert.grayBlur(input, radius) }
```

`Pnm` contains a **deliberate bug** in its header parser. It does not advance on a non-digit character or at end of file, so a file with a truncated header causes an infinite loop. This is a kind of bug common in decoders, added for testing.

### Correctness

- Encoding and decoding with our own QOI implementation restores the original pixels.
- We converted an 80×48 QOI image written with `qoi` 0.8.0 from PyPI (including rows with different alpha and noisy pixels) with `bench.convertFile`, decoded the result with `qoi`, and compared it with grayscale and radius-2 blur values computed with numpy. All pixels matched for radius 0 and 2.
- `bench.pngCheck`: our `Inflate` correctly restored all 126 inputs compressed with `java.util.zip.Deflater` (0 to 300,000 bytes; random data, repeated text and runs of zeros; levels 0/1/6/9 with FILTERED and HUFFMAN_ONLY).
- `bench.pngCheck`: all pixels of the 24 PNGs created with `tools/png_cases.py` matched the RGBA computed by other implementations: 15 combinations of color type and bit depth written with pypng 0.20220715.0 (including tRNS for palettes), 4 images written with Pillow 13.0.0 (with sub, up and Paeth filters chosen per row), and 5 images with the same filter on every row (none, sub, up, average and Paeth). For all of them, the result of wasmIsolated matched the result on the JVM.
- All pixels of ARGB, RGB, palette and 1-bit PNGs written with the JVM's ImageIO matched ImageIO's `getRGB` (inspecting the ARGB PNG showed that ImageIO wrote every row without a filter).
- For every size in the measurements below, the result of wasmIsolated matched the result on the JVM byte for byte.

### Crafted images (`Limits(timeout = 2.seconds, maxHeap = "64MB")`)

| Input | wasmIsolated (3 runs) | Directly on the JVM (`bench.imagesJvm`, heap limit 3,586 MB) |
|---|---|---|
| A QOI image (86 bytes) declaring 16000×16000, with 64 run ops as its content | Stopped by the memory limit in 29-51 ms | Did not stop; returned a 4,129,055-byte image after 37.6-49.5 s (2 runs) (allocates 1 GB for the pixels alone) |
| An all-black 16000×16000 grayscale PNG (248,907 bytes; 256 MB inflated) | Stopped by the memory limit in 838-919 ms | Did not stop; returned a 4,129,055-byte image after 47.4 s |
| A QOI image of the same kind declaring 2000×2000 (86 bytes) | Did not stop; returned 64,539 bytes in 944-1,045 ms (within the 64MB limit) | (not measured) |
| An all-black 2000×2000 PNG (3,958 bytes; 4 MB inflated) | Did not stop; returned 64,539 bytes in 794-1,011 ms | (not measured) |
| A PPM with a truncated header | Stopped by the timeout in 2,009-2,010 ms | Run on another thread; the thread was still running 1 s after `Thread.interrupt` |

After each stop, converting a 64×64 image worked correctly (11-33 ms).

`Png` stops reading once the inflated data exceeds the length determined by the width and height. Still, if the width and height themselves are large, it inflates up to that length. The PNG specification allows widths and heights up to 2^31-1, so the decoder must decide how much to accept.

### Time by size (2026-11-27, 4-core cloud VM, OpenJDK 21.0.13, ISOLATED)

The blur radius is 2. Each value is the median of 7 runs after JIT warm-up, shown as the range over 3 executions. "Of which transfer" is the time of a block that only captures the input and returns an array as long as the output. The PNG inputs were written with the JVM's ImageIO.

| Image | Input | Output | JVM | wasmIsolated | Of which transfer |
|---|---|---|---|---|---|
| 16×16 QOI | 715 B | 393 B | 0.01 ms | 1.1 ms | 1.0 ms |
| 16×16 PNG | 337 B | 393 B | 0.24-0.26 ms | 1.1-1.2 ms | 0.7 ms |
| 16×16 PPM | 781 B | 393 B | 0.02 ms | 1.1-1.2 ms | 1.1 ms |
| 32×32 QOI | 2,641 B | 1,205 B | 0.04 ms | 3.6-3.8 ms | 3.5-3.6 ms |
| 32×32 PNG | 964 B | 1,205 B | 0.72-0.78 ms | 2.8-2.9 ms | 2.1 ms |
| 32×32 PPM | 3,085 B | 1,205 B | 0.08 ms | 4.0-4.1 ms | 3.6 ms |
| 64×64 QOI | 5,525 B | 3,499 B | 0.12-0.13 ms | 6.8-7.2 ms | 6.6-6.9 ms |
| 64×64 PNG | 3,521 B | 3,499 B | 0.97-1.04 ms | 6.9-7.2 ms | 5.6-6.1 ms |
| 64×64 PPM | 12,301 B | 3,499 B | 0.26-0.28 ms | 12.2-13.7 ms | 12.1-12.4 ms |
| 128×128 QOI | 21,874 B | 12,001 B | 0.57-0.59 ms | 29.6-30.0 ms | 24.4-26.2 ms |
| 128×128 PNG | 14,347 B | 12,001 B | 2.06-3.39 ms | 21.3-24.1 ms | 19.4-19.8 ms |
| 128×128 PPM | 49,167 B | 12,001 B | 0.61-1.02 ms | 44.0-44.7 ms | 43.4-45.7 ms |
| 256×256 QOI | 44,538 B | 29,280 B | 1.78-1.86 ms | 56.2-65.9 ms | 53.9-55.2 ms |
| 256×256 PNG | 59,185 B | 29,280 B | 4.43-4.50 ms | 73.1-76.3 ms | 65.6-67.9 ms |
| 256×256 PPM | 196,623 B | 29,280 B | 1.66-1.72 ms | 166.3-171.3 ms | 161.9-166.7 ms |

- Most of the wasmIsolated time is the transfer, at about 0.7 µs per byte (162-167 ms for the 225,903 bytes of input and output of the 256×256 PPM).
- PNG is slower than the other formats even on the JVM, because inflating DEFLATE decodes Huffman codes one bit at a time. The difference between wasmIsolated and the transfer is also largest for PNG (about 5-10 ms at 256×256). However, the difference overlaps with the variance, so we cannot attribute it to processing time inside Wasm (unverified).
- Formats with smaller inputs (QOI and PNG) transfer faster.
- With PNG included, main.wasm is 547 KB (including borer).

## Measurements after packing arrays into `Array[Long]` (2026-12-06, 18-core machine, GraalVM CE 25.6.5.1, ISOLATED)

Since then, arrays of `Byte`, `Short`, `Int` and `Float` cross the boundary as `Array[Long]`, with 8, 4, 2 and 2 elements packed into each `Long`. This section records the transfer times measured after the change. The machine and the JDK differ from the measurements above, so compare the numbers within this section only. The measurements varied widely between runs, so the tables show ranges.

Passing arrays (`sbt "demo/runMain bench.arrays"`, 2 executions, runs 2 and 3 of each):

| Elements in `Array[Int]` | Capture | Return | Round trip (`xs.reverse`) |
|---|---|---|---|
| 1,000 | 2.0-3.8 ms | 1.6-3.4 ms | 6.8-11.6 ms |
| 100,000 | 76-94 ms | 71-126 ms | 133-156 ms |
| 1,000,000 | 711-792 ms | 766-879 ms | 1.36-1.59 s |

- Round-tripped values matched for all six types (`Byte` / `Short` / `Int` / `Long` / `Float` / `Double`) and for empty arrays.
- In a separate measurement on the same machine (`Array[Byte]` of 368,928 bytes and `Array[Int]` of 1,000,000 elements, the median of each execution, 3 executions before and after the change), passing the `Byte` array took 44-67 ms instead of 306-348 ms, and returning it took 47-76 ms instead of 293-353 ms. Passing the `Int` array took 444-665 ms instead of 808-899 ms, and returning it took 513-668 ms instead of 893-1,046 ms.

Passing values as CBOR (`sbt "demo/runMain bench.cbor"`, 2 executions, runs 2 and 3 of each):

| Items in `Order` (CBOR size) | Sum on the JVM | Capture and sum | Round trip of `Order` |
|---|---|---|---|
| 10 (378 bytes) | 0.03-0.08 ms | 3.4-4.3 ms | 6.8-9.5 ms |
| 1,000 (35,928 bytes) | 0.40-1.10 ms | 31-114 ms | 43-110 ms |
| 10,000 (368,928 bytes) | 4.5-7.9 ms | 171-796 ms | 462-981 ms |

Crafted images (`sbt "demo/runMain bench.images"`, `Limits(timeout = 2.seconds, maxHeap = "64MB")`, 3 executions):

| Input | wasmIsolated |
|---|---|
| A QOI image (86 bytes) declaring 16000×16000 | Stopped by the memory limit in 33-45 ms |
| An all-black 16000×16000 grayscale PNG (248,907 bytes; 256 MB inflated) | Stopped by the memory limit in 1,276-1,424 ms |
| A QOI image of the same kind declaring 2000×2000 (86 bytes) | Did not stop; returned 64,539 bytes in 1,187-1,711 ms |
| An all-black 2000×2000 PNG (3,958 bytes; 4 MB inflated) | Did not stop; returned 64,539 bytes in 1,176-1,460 ms |
| A PPM with a truncated header | Stopped by the timeout in 2,009-2,016 ms |

Time by size (`sbt "demo/runMain bench.images"`; the blur radius is 2; each value is the median of 7 runs after JIT warm-up, shown as the range over 3 executions):

| Image | Input | Output | JVM | wasmIsolated | Of which transfer |
|---|---|---|---|---|---|
| 16×16 QOI | 715 B | 393 B | 0.04-0.14 ms | 0.4-0.6 ms | 0.4-0.5 ms |
| 16×16 PNG | 337 B | 393 B | 0.47-0.52 ms | 0.9-1.1 ms | 0.3-0.4 ms |
| 16×16 PPM | 781 B | 393 B | 0.06-0.07 ms | 0.4-0.7 ms | 0.3-0.5 ms |
| 32×32 QOI | 2,641 B | 1,205 B | 0.15-0.17 ms | 1.0-1.5 ms | 1.0-2.5 ms |
| 32×32 PNG | 964 B | 1,205 B | 1.60-3.73 ms | 2.7-4.2 ms | 0.8-1.5 ms |
| 32×32 PPM | 3,085 B | 1,205 B | 0.20-0.50 ms | 1.4-2.1 ms | 0.9-1.1 ms |
| 64×64 QOI | 5,525 B | 3,499 B | 0.56-1.03 ms | 2.3-2.8 ms | 1.8-2.1 ms |
| 64×64 PNG | 3,521 B | 3,499 B | 2.13-2.90 ms | 3.8-5.1 ms | 1.3-1.7 ms |
| 64×64 PPM | 12,301 B | 3,499 B | 0.66-0.90 ms | 3.3-4.1 ms | 3.0-4.0 ms |
| 128×128 QOI | 21,874 B | 12,001 B | 3.21-3.91 ms | 20.3-21.2 ms | 7.7-8.3 ms |
| 128×128 PNG | 14,347 B | 12,001 B | 5.82-8.67 ms | 11.9-13.0 ms | 5.7-6.3 ms |
| 128×128 PPM | 49,167 B | 12,001 B | 2.69-4.69 ms | 14.0-14.8 ms | 11.7-14.2 ms |
| 256×256 QOI | 44,538 B | 29,280 B | 3.73-32.15 ms | 22.1-25.3 ms | 13.8-16.6 ms |
| 256×256 PNG | 59,185 B | 29,280 B | 10.68-22.64 ms | 34.9-40.3 ms | 17.9-24.1 ms |
| 256×256 PPM | 196,623 B | 29,280 B | 3.47-4.07 ms | 47.9-76.0 ms | 40.5-60.1 ms |

- For every size, the result of wasmIsolated matched the result on the JVM byte for byte.
- The transfer of the 256×256 PPM (225,903 bytes of input and output) took 40.5-60.1 ms instead of 161.9-166.7 ms in the measurements above. The machines differ, so this comparison is approximate.
- For each execution, we started a new sbt server and checked that main.wasm contained the export `wasmIsolated_unpack_Byte`, because an sbt server that is already running ignores a different `-DwasmIsolated.version`.
