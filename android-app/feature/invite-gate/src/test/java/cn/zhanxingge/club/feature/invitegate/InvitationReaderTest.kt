package cn.zhanxingge.club.feature.invitegate

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class InvitationReaderTest {
    private fun roundTrip(value: String): String? {
        val qr = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 320, 320,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        val image = IntArray(qr.width * qr.height) {
            if (qr[it % qr.width, it / qr.width]) 0xff000000.toInt() else -1
        }
        return decodeInvite(qr.width, qr.height, image)
    }

    @Test fun merchantCustomerQrOnly() {
        assertEquals("潮汐aB8", roundTrip("/s/潮汐aB8"))
        assertNull(roundTrip("招募123"))
        assertNull(roundTrip("/s/a/b"))
        assertNull(roundTrip("file:///s/ABC"))
    }

    @Test fun rejectOversizeOrTruncatedRaster() {
        assertThrows(IllegalArgumentException::class.java) { decodeInvite(9999, 9999, intArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) { decodeInvite(64, 64, IntArray(63 * 64)) }
    }
}
