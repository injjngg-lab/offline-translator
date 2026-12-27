package com.offlinetranslator.app.pair

import android.content.Context
import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** 对方浏览器打开的页面（assets/pair/guest.html，读一次留着）和二维码图 */
object PairPage {
    @Volatile private var cached: ByteArray? = null

    fun html(ctx: Context): ByteArray = cached ?: ctx.assets.open("pair/guest.html").use { it.readBytes() }.also { cached = it }

    /** 黑白二维码；四周留白按规范 2 格，屏幕扫更稳 */
    fun qr(text: String, size: Int = 640): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val w = m.width; val h = m.height
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) px[y * w + x] = if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
