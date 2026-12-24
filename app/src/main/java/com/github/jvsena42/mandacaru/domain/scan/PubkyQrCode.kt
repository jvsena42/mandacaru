package com.github.jvsena42.mandacaru.domain.scan

private val PUBKY_SCHEMES = listOf("pubkyauth:", "pubkyring:", "pubky:")

const val PUBKY_QR_ERROR =
    "This is a Pubky QR code. This version of Mandacaru can't scan it: use Pubky Ring instead."

/** Whether a scanned text is a Pubky link, which none of the app's scanners can use. */
fun isPubkyQrCode(text: String): Boolean =
    PUBKY_SCHEMES.any { text.trimStart().startsWith(it, ignoreCase = true) }
