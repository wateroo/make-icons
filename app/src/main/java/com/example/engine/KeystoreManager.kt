package com.example.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SigningCredentials(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val sha256Fingerprint: String
)

/**
 * Generates and persists an RSA-2048 X.509 v3 self-signed certificate inside a PKCS12 keystore
 * using pure ASN.1 DER encoding + standard JCA APIs (no sun.security private dependencies).
 */
object KeystoreManager {

    private const val STORE_FILE = "iconcraft_signing.p12"
    private const val STORE_PASS = "iconcraft_studio_2026"

    fun getOrCreateSigningCredentials(keystoreDir: File, alias: String = "iconcraft_release"): SigningCredentials {
        keystoreDir.mkdirs()
        val file = File(keystoreDir, STORE_FILE)
        val ks = KeyStore.getInstance("PKCS12")
        val passChars = STORE_PASS.toCharArray()

        if (file.exists()) {
            val loaded = runCatching {
                FileInputStream(file).use { ks.load(it, passChars) }
                val key = ks.getKey(alias, passChars) as? PrivateKey
                val cert = ks.getCertificate(alias) as? X509Certificate
                if (key != null && cert != null) {
                    SigningCredentials(key, cert, sha256Fingerprint(cert))
                } else null
            }.getOrNull()
            if (loaded != null) return loaded
        }

        ks.load(null, null)
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.generateKeyPair()

        val cert = generateSelfSignedX509(keyPair)
        ks.setKeyEntry(alias, keyPair.private, passChars, arrayOf(cert))
        FileOutputStream(file).use { ks.store(it, passChars) }

        return SigningCredentials(keyPair.private, cert, sha256Fingerprint(cert))
    }

    private fun sha256Fingerprint(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.take(8).joinToString(":") { "%02X".format(it) }
    }

    private fun generateSelfSignedX509(keyPair: KeyPair): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24 * 3600_000L)
        val notAfter = Date(now + 25L * 365 * 24 * 3600_000L)
        val serial = BigInteger(64, SecureRandom()).abs().max(BigInteger.ONE)

        val sigAlgId = derSequence(
            derOid(intArrayOf(1, 2, 840, 113549, 1, 1, 11)), // sha256WithRSAEncryption
            byteArrayOf(0x05, 0x00) // NULL
        )

        val dnName = derSequence(
            derSet(derSequence(derOid(intArrayOf(2, 5, 4, 3)), derUtf8String("IconCraft Studio"))),
            derSet(derSequence(derOid(intArrayOf(2, 5, 4, 10)), derUtf8String("IconCraft"))),
            derSet(derSequence(derOid(intArrayOf(2, 5, 4, 6)), derPrintableString("CN")))
        )

        val versionTag = derContextTag(0, derInteger(BigInteger.valueOf(2))) // X.509 v3
        val serialDer = derInteger(serial)
        val validityDer = derSequence(derGeneralizedTime(notBefore), derGeneralizedTime(notAfter))
        val spkiDer = keyPair.public.encoded

        val tbsCert = derSequence(
            versionTag,
            serialDer,
            sigAlgId,
            dnName,
            validityDer,
            dnName,
            spkiDer
        )

        val signatureBytes = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyPair.private)
            update(tbsCert)
        }.sign()

        val certDer = derSequence(
            tbsCert,
            sigAlgId,
            derBitString(signatureBytes)
        )

        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
    }

    private fun derWrap(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len < 256 -> {
                out.write(0x81)
                out.write(len)
            }
            len < 65536 -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xFF)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun derSequence(vararg items: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        items.forEach { body.write(it) }
        return derWrap(0x30, body.toByteArray())
    }

    private fun derSet(vararg items: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        items.forEach { body.write(it) }
        return derWrap(0x31, body.toByteArray())
    }

    private fun derContextTag(tagNumber: Int, content: ByteArray): ByteArray =
        derWrap(0xA0 or (tagNumber and 0x1F), content)

    private fun derInteger(value: BigInteger): ByteArray =
        derWrap(0x02, value.toByteArray())

    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0x00
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        return derWrap(0x03, content)
    }

    private fun derUtf8String(text: String): ByteArray =
        derWrap(0x0C, text.toByteArray(Charsets.UTF_8))

    private fun derPrintableString(text: String): ByteArray =
        derWrap(0x13, text.toByteArray(Charsets.US_ASCII))

    private fun derGeneralizedTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derWrap(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun derOid(nodes: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(nodes[0] * 40 + nodes[1])
        for (i in 2 until nodes.size) {
            var v = nodes[i]
            val stack = ArrayDeque<Int>()
            stack.addFirst(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack.addFirst((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            while (stack.isNotEmpty()) out.write(stack.removeFirst())
        }
        return derWrap(0x06, out.toByteArray())
    }
}
