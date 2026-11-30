package com.example.data.signer

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import java.util.Date
import javax.security.auth.x500.X500Principal

data class SigningMaterial(
    val certificate: X509Certificate,
    val signData: (ByteArray) -> ByteArray
)

interface SigningKeyProvider {
    fun hasSigningKey(): Boolean
    fun getCertificateFingerprintShort(): String?
    fun createSigningKey(): Result<Unit>
    fun loadSigningMaterial(): SigningMaterial?
}

/**
 * Local signing key manager backed by Android KeyStore.
 * Generates an RSA-2048 signing keypair + self-signed X.509 certificate locally on device.
 * Private key material never leaves Android KeyStore and is never written to logs or files.
 */
class AndroidKeyStoreSigningKeyManager : SigningKeyProvider {

    override fun hasSigningKey(): Boolean {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
            val hasAlias = keyStore.containsAlias(SIGNING_KEY_ALIAS)
            val cert = if (hasAlias) keyStore.getCertificate(SIGNING_KEY_ALIAS) as? X509Certificate else null
            cert != null
        }.getOrDefault(false)
    }

    override fun getCertificateFingerprintShort(): String? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
            val cert = keyStore.getCertificate(SIGNING_KEY_ALIAS) as? X509Certificate ?: return null
            val digest = ApkV2SignerEngine.sha256(cert.encoded)
            ApkV2SignerEngine.formatShortFingerprint(digest)
        }.getOrNull()
    }

    override fun createSigningKey(): Result<Unit> {
        return runCatching {
            if (hasSigningKey()) return@runCatching

            val nowMs = System.currentTimeMillis()
            val notBefore = Date(nowMs - ONE_DAY_MS)
            val notAfter = Date(nowMs + TWENTY_FIVE_YEARS_MS)
            val serial = BigInteger.valueOf(nowMs.coerceAtLeast(1L))

            val spec = KeyGenParameterSpec.Builder(
                SIGNING_KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setKeySize(2048)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .setCertificateSubject(X500Principal("CN=APK Icon Changer Local Key, O=User Device Key"))
                .setCertificateSerialNumber(serial)
                .setCertificateNotBefore(notBefore)
                .setCertificateNotAfter(notAfter)
                .build()

            val generator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_RSA,
                ANDROID_KEYSTORE_PROVIDER
            )
            generator.initialize(spec)
            generator.generateKeyPair()
            Unit
        }
    }

    override fun loadSigningMaterial(): SigningMaterial? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
            val privateKey = keyStore.getKey(SIGNING_KEY_ALIAS, null) as? PrivateKey ?: return null
            val certificate = keyStore.getCertificate(SIGNING_KEY_ALIAS) as? X509Certificate ?: return null

            SigningMaterial(
                certificate = certificate,
                signData = { payload ->
                    val signature = Signature.getInstance("SHA256withRSA")
                    signature.initSign(privateKey)
                    signature.update(payload)
                    signature.sign()
                }
            )
        }.getOrNull()
    }

    companion object {
        private const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val SIGNING_KEY_ALIAS = "apk_icon_changer_local_signing_v1"
        private const val ONE_DAY_MS = 86_400_000L
        private const val TWENTY_FIVE_YEARS_MS = 25L * 365L * ONE_DAY_MS
    }
}
