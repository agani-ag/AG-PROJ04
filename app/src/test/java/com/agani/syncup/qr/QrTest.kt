package com.agani.syncup.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** QR codes: what's written reads back (same settings as Qr.bitmap), and links / scans give the kind and code. */
class QrTest {
    private fun roundTrip(text: String): String {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 400, 400,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
        val lum = object : LuminanceSource(m.width, m.height) {
            override fun getRow(y: Int, row: ByteArray?): ByteArray =
                ByteArray(width) { x -> if (m.get(x, y)) 0 else 255.toByte() }
            override fun getMatrix(): ByteArray = ByteArray(width * height) { i -> if (m.get(i % width, i / width)) 0 else 255.toByte() }
        }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(lum))).text
    }

    @Test
    fun writtenQrReadsBack() {
        val link = "https://microman2000.pythonanywhere.com/go/decide/ABC234/"
        assertEquals(link, roundTrip(link))
    }

    @Test
    fun aComputersShareCodeParses() {
        assertEquals("p2p" to "ABC234", Qr.parse("https://microman2000.pythonanywhere.com/share/ABC234/"))
        assertEquals("p2p" to "ABC234", Qr.parse("syncup://p2p/ABC234"))
        // /share/… on any other site is that site's own page.
        assertNull(Qr.parse("https://example.com/share/ABC234/"))
        assertNull(Qr.parse("https://microman2000.pythonanywhere.com/share/"))
    }

    @Test
    fun linksAndSchemesParse() {
        assertEquals("decide" to "ABC234", Qr.parse("https://microman2000.pythonanywhere.com/go/decide/ABC234/"))
        assertEquals("drop" to "ABCDEF", Qr.parse("syncup://drop/abcdef"))
        assertEquals("pesu" to "H3ST4MDU", Qr.parse("syncup://pesu/H3ST-4MDU"))
        assertNull(Qr.parse("https://example.com/hello"))
        assertNull(Qr.parse("syncup://other/ABCDEF"))
        assertNull(Qr.parse("just text"))
    }
}
