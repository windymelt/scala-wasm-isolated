package imaging

/** An 8-bit RGBA image. 4 bytes per pixel, in rows from the top left */
final class Rgba(val width: Int, val height: Int, val pixels: Array[Byte])


/** The input could not be decoded as an image */
final class DecodeError(message: String) extends RuntimeException(message)


/** Small image operations written without external image libraries */
object Ops:

  /** Converts to grayscale (approximating the ITU-R BT.601 coefficients with integers scaled by 256) */
  def grayscale(img: Rgba): Rgba =
    val src = img.pixels
    val dst = new Array[Byte](src.length)
    var i = 0
    while i < src.length do
      val y = (77 * (src(i) & 0xff) + 150 * (src(i + 1) & 0xff) + 29 * (src(i + 2) & 0xff)) >> 8
      dst(i) = y.toByte
      dst(i + 1) = y.toByte
      dst(i + 2) = y.toByte
      dst(i + 3) = src(i + 3)
      i += 4
    Rgba(img.width, img.height, dst)

  /** Box blur with the given radius, applied horizontally and then vertically. Edges are extended with the edge pixels */
  def boxBlur(img: Rgba, radius: Int): Rgba =
    if radius <= 0 then img
    else
      val tmp = pass(
        img.pixels,
        img.width,
        img.height,
        radius,
        horizontal = true,
      )
      Rgba(
        img.width,
        img.height,
        pass(
          tmp,
          img.width,
          img.height,
          radius,
          horizontal = false,
        ),
      )

  private def pass(src: Array[Byte], w: Int, h: Int, r: Int, horizontal: Boolean): Array[Byte] =
    val dst = new Array[Byte](src.length)
    val len = if horizontal then w else h
    val lines = if horizontal then h else w
    val n = 2 * r + 1
    var line = 0
    while line < lines do
      var c = 0
      while c < 4 do
        // Update the window sum by adding and subtracting one pixel per step
        def at(k: Int): Int =
          val kk = if k < 0 then 0 else if k >= len then len - 1 else k
          val idx = if horizontal then (line * w + kk) * 4 + c else (kk * w + line) * 4 + c
          src(idx) & 0xff
        var sum = 0
        var k = -r
        while k <= r do { sum += at(k); k += 1 }
        var x = 0
        while x < len do
          val idx = if horizontal then (line * w + x) * 4 + c else (x * w + line) * 4 + c
          dst(idx) = ((sum + n / 2) / n).toByte
          sum += at(x + r + 1) - at(x - r)
          x += 1
        c += 1
      line += 1
    dst
  end pass
end Ops


/** Decodes image bytes, blurs them, converts to grayscale and returns QOI. The format is detected from the first bytes */
object Convert:
  def grayBlur(input: Array[Byte], radius: Int): Array[Byte] =
    val img =
      if Png.isPng(input) then Png.decode(input)
      else if input.length >= 4
        && input(0) == 'q'
        && input(1) == 'o'
        && input(2) == 'i'
        && input(3) == 'f' then Qoi.decode(input)
      else if input.length >= 2 && input(0) == 'P' then Pnm.decode(input)
      else throw DecodeError("Unknown format")
    Qoi.encode(Ops.grayscale(Ops.boxBlur(img, radius)))
