package bench

import scala.concurrent.duration.*
import dev.capslock.wasmisolated.*
import imaging.*

// Runs the image processing (shared/src/main/scala/imaging) isolated with wasmIsolated
//   sbt "demo/runMain bench.images"      checks, crafted images and measurements
//   sbt "demo/runMain bench.imagesJvm"   for comparison, processes the crafted images directly on the JVM

/** Decodes an image, blurs it, converts it to grayscale and returns QOI. Runs on the separate Wasm heap */
def grayBlurIsolated(input: Array[Byte], radius: Int)(using Limits): Array[Byte] = wasmIsolated:
  imaging.Convert.grayBlur(input, radius)

/** The same processing, run directly on the JVM */
def grayBlurJvm(input: Array[Byte], radius: Int): Array[Byte] = Convert.grayBlur(input, radius)

/** Only the transfer (captures the input and returns an array as long as the output) */
def transferOnly(input: Array[Byte], outLength: Int)(using Limits): Array[Byte] =
  wasmIsolated:
    val n = input.length
    new Array[Byte](outLength)

/** A test image (a color gradient and a circle) */
def sampleImage(w: Int, h: Int): Rgba =
  val px = new Array[Byte](w * h * 4)
  for y <- 0 until h; x <- 0 until w do
    val o = (y * w + x) * 4
    val dx = x - w / 2; val dy = y - h / 2
    val inCircle = dx * dx + dy * dy < (w * w) / 9
    px(o) = (if inCircle then 230 else x * 255 / w).toByte
    px(o + 1) = (if inCircle then 120 else y * 255 / h).toByte
    px(o + 2) = (if inCircle then 40 else 160).toByte
    px(o + 3) = 255.toByte
  Rgba(w, h, px)

/** A QOI image with a large width and height whose content is only "repeat the previous pixel 62 times" ops */
def qoiBomb(w: Int, h: Int, runs: Int): Array[Byte] =
  val header = Array[Byte]('q', 'o', 'i', 'f') ++ java.nio.ByteBuffer
    .allocate(8)
    .putInt(w)
    .putInt(h)
    .array() ++ Array[Byte](4, 0)
  header ++ Array.fill(runs)(0xfd.toByte) ++ Array[Byte](0, 0, 0, 0, 0, 0, 0, 1)

/** Encodes PNG with the JVM's ImageIO (to create test inputs) */
def toPng(img: Rgba): Array[Byte] =
  val bi = new java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
  for y <- 0 until img.height; x <- 0 until img.width do
    val o = (y * img.width + x) * 4
    val p = img.pixels
    bi.setRGB(x, y, ((p(o + 3) & 0xff) << 24) | ((p(o) & 0xff) << 16) | ((p(o + 1) & 0xff) << 8) | (p(o + 2) & 0xff))
  val out = new java.io.ByteArrayOutputStream()
  javax.imageio.ImageIO.write(bi, "png", out)
  out.toByteArray

/** An all-black w x h grayscale PNG. The data is all zeros, so zlib compresses it to about 1/1000 */
def pngBomb(w: Int, h: Int): Array[Byte] =
  val idat = new java.io.ByteArrayOutputStream()
  val z = new java.util.zip.DeflaterOutputStream(idat, new java.util.zip.Deflater(9), 1 << 16)
  val row = new Array[Byte](w + 1) // The first byte is the filter type (0 = none)
  for _ <- 0 until h do z.write(row)
  z.close()
  val out = new java.io.ByteArrayOutputStream()
  out.write(Array[Byte](0x89.toByte, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a))
  def chunk(tpe: String, data: Array[Byte]): Unit =
    val crc = new java.util.zip.CRC32()
    crc.update(tpe.getBytes("US-ASCII")); crc.update(data)
    out.write(java.nio.ByteBuffer.allocate(4).putInt(data.length).array())
    out.write(tpe.getBytes("US-ASCII")); out.write(data)
    out.write(java.nio.ByteBuffer.allocate(4).putInt(crc.getValue.toInt).array())
  chunk(
    "IHDR",
    java.nio.ByteBuffer
      .allocate(13)
      .putInt(w)
      .putInt(h)
      .put(8.toByte)
      .put(0.toByte)
      .put(0.toByte)
      .put(0.toByte)
      .put(0.toByte)
      .array(),
  )
  chunk("IDAT", idat.toByteArray)
  chunk("IEND", Array.empty)
  out.toByteArray
end pngBomb

/** A PPM with a truncated header (loops forever because of the deliberate bug in Pnm) */
val truncatedPpm: Array[Byte] = "P6\n# made by bench.images\n64 64".getBytes("US-ASCII")

def median(xs: Seq[Double]): Double = xs.sorted.apply(xs.size / 2)

def timeMs[A](body: => A): (A, Double) =
  val t = System.nanoTime(); val a = body; (a, (System.nanoTime() - t) / 1e6)

@main def images(): Unit =
  given Limits = Limits(
    timeout = 2.seconds,
    maxHeap = "64MB",
  )
  def attempt(label: String)(body: => String): Unit =
    val (r, ms) = timeMs(try body catch case e: IsolationFailure => s"stopped (${e.getMessage})")
    println(f"$label: $r ($ms%.0f ms)")

  // 1. Ordinary images
  val img = sampleImage(64, 64)
  val qoi = Qoi.encode(img)
  val ppm = Pnm.encodePpm(img)
  println(s"QOI round trip restores the pixels: ${Qoi.decode(qoi).pixels.sameElements(img.pixels)}")
  println(s"64x64 QOI is ${qoi.length} bytes, PPM is ${ppm.length} bytes")
  attempt("Blur and grayscale a 64x64 QOI"):
    val out = grayBlurIsolated(qoi, 2)
    s"${out.length} bytes, matches the JVM result: ${out.sameElements(grayBlurJvm(qoi, 2))}"
  val pngIn = toPng(img)
  attempt(s"The same for a 64x64 PNG (${pngIn.length} bytes)"):
    val out = grayBlurIsolated(pngIn, 2)
    s"${out.length} bytes, matches the JVM result: ${out.sameElements(grayBlurJvm(pngIn, 2))}"
  attempt("The same for a 64x64 PPM"):
    val out = grayBlurIsolated(ppm, 2)
    s"${out.length} bytes, matches the JVM result: ${out.sameElements(grayBlurJvm(ppm, 2))}"

  // 2. Crafted images
  val bomb = qoiBomb(16000, 16000, 64)
  attempt(s"A ${bomb.length}-byte QOI declaring 16000x16000")(s"${grayBlurIsolated(bomb, 2).length} bytes")
  attempt("A 64x64 QOI afterwards")(s"${grayBlurIsolated(qoi, 2).length} bytes")
  val mid = qoiBomb(2000, 2000, 64)
  attempt(s"A ${mid.length}-byte QOI declaring 2000x2000")(s"${grayBlurIsolated(mid, 2).length} bytes")
  val bigPng = pngBomb(16000, 16000)
  attempt(s"A 16000x16000 PNG that inflates to 256 MB (${bigPng.length} bytes)")(
    s"${grayBlurIsolated(bigPng, 2).length} bytes"
  )
  attempt("A 64x64 QOI afterwards")(s"${grayBlurIsolated(qoi, 2).length} bytes")
  val midPng = pngBomb(2000, 2000)
  attempt(s"A 2000x2000 PNG that inflates to 4 MB (${midPng.length} bytes)")(
    s"${grayBlurIsolated(midPng, 2).length} bytes"
  )
  attempt("A PPM with a truncated header")(s"${grayBlurIsolated(truncatedPpm, 2).length} bytes")
  attempt("A 64x64 QOI afterwards")(s"${grayBlurIsolated(qoi, 2).length} bytes")

  // 3. Time by size (after JIT warm-up; median of 7 runs each)
  for _ <- 1 to 200 do grayBlurJvm(Qoi.encode(sampleImage(64, 64)), 2)
  for _ <- 1 to 20 do grayBlurIsolated(Qoi.encode(sampleImage(64, 64)), 2)
  println("| Image | Input | Output | JVM | wasmIsolated | Of which transfer |")
  println("|---|---|---|---|---|---|")
  for size <- Seq(16, 32, 64, 128, 256); format <- Seq("QOI", "PNG", "PPM") do
    val src = sampleImage(size, size)
    val input = format match
      case "QOI" => Qoi.encode(src)
      case "PNG" => toPng(src)
      case _     => Pnm.encodePpm(src)
    val expected = grayBlurJvm(input, 2)
    val jvm = median((1 to 7).map(_ => timeMs(grayBlurJvm(input, 2))._2))
    val wasm = median((1 to 7).map: _ =>
      val (out, ms) = timeMs(grayBlurIsolated(input, 2))
      require(out.sameElements(expected), "Result differs from the JVM")
      ms
    )
    val transfer = median((1 to 7).map(_ => timeMs(transferOnly(input, expected.length))._2))
    println(
      f"| ${size}x$size $format | ${input.length}%,d B | ${expected.length}%,d B | $jvm%.2f ms | $wasm%.1f ms | $transfer%.1f ms |"
    )
end images

@main def imagesJvm(): Unit =
  // Process the crafted QOI directly on the JVM
  val rt = Runtime.getRuntime
  println(f"JVM heap limit: ${rt.maxMemory / 1e6}%.0f MB")
  val (r, ms) = timeMs(
    try s"${grayBlurJvm(qoiBomb(16000, 16000, 64), 2).length} bytes" catch case e: OutOfMemoryError => s"OutOfMemoryError (${e.getMessage})"
  )
  println(f"QOI declaring 16000x16000: $r ($ms%.0f ms)")
  val (r2, ms2) = timeMs(
    try s"${grayBlurJvm(pngBomb(16000, 16000), 2).length} bytes" catch case e: OutOfMemoryError => s"OutOfMemoryError (${e.getMessage})"
  )
  println(f"16000x16000 PNG that inflates to 256 MB: $r2 ($ms2%.0f ms)")
  // Process the PPM with a truncated header on another thread, and try interrupting it
  val t = new Thread(() => { grayBlurJvm(truncatedPpm, 2); () })
  t.setDaemon(true)
  t.start()
  Thread.sleep(1000)
  t.interrupt()
  Thread.sleep(1000)
  println(s"PPM with a truncated header: thread still running 1 s after interrupt: ${t.isAlive}")

/** Converts a file (sbt "demo/runMain bench.convertFile <input> <output> [radius]"). Input is QOI or P5/P6 PNM; output is QOI */
@main def convertFile(in: String, out: String, radius: Int = 2): Unit =
  given Limits = Limits(
    timeout = 2.seconds,
    maxHeap = "64MB",
  )
  val input = java.nio.file.Files.readAllBytes(java.nio.file.Path.of(in))
  val result = grayBlurIsolated(input, radius)
  java.nio.file.Files.write(java.nio.file.Path.of(out), result)
  println(s"$in (${input.length} bytes) -> $out (${result.length} bytes)")

/** Compares the PNG and DEFLATE decoders with other implementations (sbt "demo/runMain bench.pngCheck <directory>").
 *  Compares x.png in the directory with x.rgba, the RGBA computed by another implementation, and checks that wasmIsolated gives the same result as the JVM
 */
@main def pngCheck(dir: String): Unit =
  given Limits = Limits(
    timeout = 2.seconds,
    maxHeap = "64MB",
  )
  // 1. DEFLATE: inflate data compressed with java.util.zip
  val rnd = new scala.util.Random(1)
  var inflateOk = 0; var inflateAll = 0
  for size <- Seq(0, 1, 10, 300, 5000, 70000, 300000); kind <- Seq("random", "text", "zeros");
      (level, strategy) <- Seq(
        (0, 0),
        (1, 0),
        (6, 0),
        (9, 0),
        (6, java.util.zip.Deflater.FILTERED),
        (6, java.util.zip.Deflater.HUFFMAN_ONLY),
      ) do
        val data = kind match
          case "random" => Array.fill(size)(rnd.nextInt(256).toByte)
          case "text"   => Array.tabulate(size)(i => "sushi and beer, ".charAt((i * 7 + i / 13) % 16).toByte)
          case _        => new Array[Byte](size)
        val d = new java.util.zip.Deflater(level)
        d.setStrategy(strategy)
        val out = new java.io.ByteArrayOutputStream()
        val z = new java.util.zip.DeflaterOutputStream(out, d)
        z.write(data); z.close()
        inflateAll += 1
        if Inflate.zlib(out.toByteArray, data.length.max(1)).sameElements(data) then inflateOk += 1
        else println(s"Inflate mismatch: $size bytes $kind level $level strategy $strategy")
  println(s"DEFLATE inflate: $inflateOk of $inflateAll cases match")

  // 2. PNG: PNGs written by other implementations, and the RGBA they computed
  val files = java.io.File(dir).listFiles().filter(_.getName.endsWith(".png")).sortBy(_.getName)
  for f <- files do
    val in = java.nio.file.Files.readAllBytes(f.toPath)
    val expected = java.nio.file.Files.readAllBytes(java.nio.file.Path.of(f.getPath.stripSuffix(".png") + ".rgba"))
    val img = Png.decode(in)
    val same = grayBlurIsolated(in, 1).sameElements(grayBlurJvm(in, 1))
    println(
      s"${f.getName} (${img.width}x${img.height}): pixels match ${img.pixels.sameElements(expected)}, wasmIsolated matches JVM $same"
    )

  // 3. Compare PNGs written by the JVM's ImageIO (which picks a filter per row) with the pixels ImageIO reads
  for (label, tpe) <- Seq(
    "ARGB" -> java.awt.image.BufferedImage.TYPE_INT_ARGB,
    "RGB" -> java.awt.image.BufferedImage.TYPE_3BYTE_BGR,
    "palette" -> java.awt.image.BufferedImage.TYPE_BYTE_INDEXED,
    "1-bit" -> java.awt.image.BufferedImage.TYPE_BYTE_BINARY,
  ) do
    val bi = new java.awt.image.BufferedImage(97, 61, tpe)
    for y <- 0 until 61; x <- 0 until 97 do
      val a = if tpe == java.awt.image.BufferedImage.TYPE_INT_ARGB then (x * 5 + y) % 256 else 255
      bi.setRGB(x, y, (a << 24) | ((x * 37 + y * 11) % 256 << 16) | ((y * 29) % 256 << 8) | (rnd.nextInt(4) * 60))
    val out = new java.io.ByteArrayOutputStream()
    javax.imageio.ImageIO.write(bi, "png", out)
    val img = Png.decode(out.toByteArray)
    var ok = true
    for y <- 0 until 61; x <- 0 until 97 do
      val o = (y * 97 + x) * 4
      val got = ((img.pixels(o + 3) & 0xff) << 24) | ((img.pixels(o) & 0xff) << 16) | ((img.pixels(
        o + 1
      ) & 0xff) << 8) | (img.pixels(o + 2) & 0xff)
      if got != bi.getRGB(x, y) then ok = false
    println(s"$label PNG written by ImageIO (${out.size} bytes): pixels match $ok")
end pngCheck
