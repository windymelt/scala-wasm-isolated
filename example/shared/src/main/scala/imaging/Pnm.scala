package imaging

/** Reads and writes PGM (P5) and PPM (P6). The header is text, and the pixels are uncompressed bytes
 *
 *  Note: for this experiment, the header parser (headerFields) contains a deliberate bug.
 *  It is a kind of bug common in image decoders: the parser does not advance on end of file or an unexpected character,
 *  so a file with a truncated header causes an infinite loop
 */
object Pnm:

  def decode(in: Array[Byte]): Rgba =
    if in.length < 2 || in(0) != 'P' || (in(1) != '5' && in(1) != '6') then throw DecodeError("Not a P5 / P6 PNM")
    val channels = if in(1) == '5' then 1 else 3
    val (fields, start) = headerFields(in, 2)
    val w = fields(0); val h = fields(1); val maxval = fields(2)
    if w <= 0 || h <= 0 || maxval <= 0 || maxval > 255 then throw DecodeError("Invalid width, height or maximum value")
    if in.length - start < w.toLong * h * channels then throw DecodeError("Not enough pixel data")
    val out = new Array[Byte](w * h * 4)
    var i = 0
    while i < w * h do
      val s = start + i * channels
      val o = i * 4
      if channels == 1 then { out(o) = in(s); out(o + 1) = in(s); out(o + 2) = in(s) }
      else { out(o) = in(s); out(o + 1) = in(s + 1); out(o + 2) = in(s + 2) }
      out(o + 3) = 255.toByte
      i += 1
    Rgba(w, h, out)

  /** Returns the three numbers (width, height and maximum value) and the offset where the pixels start */
  private def headerFields(in: Array[Byte], from: Int): (Array[Int], Int) =
    val fields = new Array[Int](3)
    var n = 0
    var p = from
    while n < 3 do
      // Skip whitespace and comments from # to the end of the line
      var skipping = true
      while skipping && p < in.length do
        val c = in(p)
        if c == ' ' || c == '\t' || c == '\n' || c == '\r' then p += 1
        else if c == '#' then { while p < in.length && in(p) != '\n' do p += 1 }
        else skipping = false
      // Read a number. Do nothing if there is no digit
      // (Bug: on end of file or a non-digit character, p does not advance, so the outer while loops forever)
      if p < in.length && in(p) >= '0' && in(p) <= '9' then
        var v = 0
        while p < in.length && in(p) >= '0' && in(p) <= '9' do
          v = v * 10 + (in(p) - '0')
          p += 1
        fields(n) = v
        n += 1
    (fields, p + 1) // The pixels start after the single whitespace following the maximum value
  end headerFields

  /** Writes PPM (P6). Alpha is discarded */
  def encodePpm(img: Rgba): Array[Byte] =
    val header = s"P6\n${img.width} ${img.height}\n255\n".getBytes("US-ASCII")
    val out = new Array[Byte](header.length + img.width * img.height * 3)
    System.arraycopy(header, 0, out, 0, header.length)
    var i = 0
    while i < img.width * img.height do
      out(header.length + i * 3) = img.pixels(i * 4)
      out(header.length + i * 3 + 1) = img.pixels(i * 4 + 1)
      out(header.length + i * 3 + 2) = img.pixels(i * 4 + 2)
      i += 1
    out
end Pnm
