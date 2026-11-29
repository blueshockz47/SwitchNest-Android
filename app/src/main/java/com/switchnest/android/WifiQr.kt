package com.switchnest.android
import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

object WifiQr {
    private fun escape(value: String) = buildString {
        value.forEach { if (it in listOf('\\', ';', ',', ':', '"')) append('\\'); append(it) }
    }
    fun payload(ssid: String, password: String): String =
        "WIFI:T:" + (if (password.isEmpty()) "nopass" else "WPA") + ";S:" + escape(ssid) + ";P:" + escape(password) + ";;"
    fun bitmap(ssid: String, password: String): Bitmap {
        val matrix = QRCodeWriter().encode(payload(ssid, password), BarcodeFormat.QR_CODE, 512, 512)
        val pixels = IntArray(512 * 512) { i -> if (matrix[i % 512, i / 512]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
        return Bitmap.createBitmap(pixels, 512, 512, Bitmap.Config.ARGB_8888)
    }
}
