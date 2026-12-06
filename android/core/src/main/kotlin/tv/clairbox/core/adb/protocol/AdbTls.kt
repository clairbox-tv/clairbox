package tv.clairbox.core.adb.protocol

import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.bc.BcX509ExtensionUtils
import org.bouncycastle.crypto.params.AsymmetricKeyParameter
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.operator.DefaultDigestAlgorithmIdentifierFinder
import org.bouncycastle.operator.DefaultSignatureAlgorithmIdentifierFinder
import org.bouncycastle.operator.bc.BcRSAContentSignerBuilder
import org.bouncycastle.tls.AlertDescription
import org.bouncycastle.tls.Certificate
import org.bouncycastle.tls.CertificateEntry
import org.bouncycastle.tls.CertificateRequest
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.DefaultTlsClient
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.SignatureAndHashAlgorithm
import org.bouncycastle.tls.TlsAuthentication
import org.bouncycastle.tls.TlsClientProtocol
import org.bouncycastle.tls.TlsCredentials
import org.bouncycastle.tls.TlsFatalAlert
import org.bouncycastle.tls.TlsFatalAlertReceived
import org.bouncycastle.tls.TlsServerCertificate
import org.bouncycastle.tls.TlsUtils
import org.bouncycastle.tls.crypto.TlsCryptoParameters
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCertificate
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * TLS 1.3 as adb speaks it, on BouncyCastle's own TLS stack (low-level API, no JSSE provider): Android 8 and 9 have no
 * TLS 1.3 in their system TLS.
 *
 * Used twice: on the pairing port (`adb pair`), and on the connection port after the box answered A_STLS. In both cases
 * the phone presents a self-signed certificate made from its ADB key ([certificate]) and, like adb, accepts any server
 * certificate: the box is authenticated by the pairing code (SPAKE2), not by a certificate authority.
 */
internal object AdbTls {
    /** Lifetime of the self-signed certificate, as AOSP's `GenerateX509Certificate`: 10 × 365 days. */
    private val CERTIFICATE_LIFETIME_MS: Long = TimeUnit.DAYS.toMillis(10L * 365)

    /** TLS 1.3 cipher suites offered (BoringSSL supports all three). */
    private val CIPHER_SUITES = intArrayOf(
        CipherSuite.TLS_AES_128_GCM_SHA256,
        CipherSuite.TLS_AES_256_GCM_SHA384,
        CipherSuite.TLS_CHACHA20_POLY1305_SHA256,
    )

    /** RSA signature schemes usable for our certificate in TLS 1.3 (PKCS#1 v1.5 is not allowed there). */
    private val CLIENT_SIGNATURE_ALGORITHMS = listOf(
        SignatureAndHashAlgorithm.rsa_pss_rsae_sha256,
        SignatureAndHashAlgorithm.rsa_pss_rsae_sha384,
        SignatureAndHashAlgorithm.rsa_pss_rsae_sha512,
    )

    /**
     * The self-signed X.509 certificate of [keyPair], DER encoded, shaped like AOSP's `GenerateX509Certificate`:
     * version 3, serial 1, subject and issuer `C=US, O=Android, CN=Adb`, valid from [now] for 10 years, extensions
     * basicConstraints (critical, CA), keyUsage (critical, keyCertSign, cRLSign, digitalSignature) and
     * subjectKeyIdentifier, signed with SHA-256 and RSA.
     */
    fun certificate(keyPair: AdbKeyPair, now: Date = Date()): ByteArray {
        val name = X500NameBuilder(BCStyle.INSTANCE)
            .addRDN(BCStyle.C, "US")
            .addRDN(BCStyle.O, "Android")
            .addRDN(BCStyle.CN, "Adb")
            .build()
        val publicKeyInfo = SubjectPublicKeyInfo.getInstance(keyPair.publicKeyX509())
        val builder = X509v3CertificateBuilder(
            name,
            BigInteger.ONE,
            now,
            Date(now.time + CERTIFICATE_LIFETIME_MS),
            name,
            publicKeyInfo,
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
        builder.addExtension(
            Extension.keyUsage,
            true,
            KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign or KeyUsage.digitalSignature),
        )
        builder.addExtension(
            Extension.subjectKeyIdentifier,
            false,
            BcX509ExtensionUtils().createSubjectKeyIdentifier(publicKeyInfo),
        )
        val signatureAlgorithm = DefaultSignatureAlgorithmIdentifierFinder().find("SHA256withRSA")
        val digestAlgorithm = DefaultDigestAlgorithmIdentifierFinder().find(signatureAlgorithm)
        val signer = BcRSAContentSignerBuilder(signatureAlgorithm, digestAlgorithm).build(privateKey(keyPair))
        return builder.build(signer).encoded
    }

    /** [keyPair]'s private key as a BouncyCastle lightweight key. */
    private fun privateKey(keyPair: AdbKeyPair): AsymmetricKeyParameter =
        PrivateKeyFactory.createKey(keyPair.privateKeyPkcs8())

    /**
     * Runs a TLS 1.3 client handshake over [input] and [output] (blocking; set a socket timeout first) and returns the
     * secured channel.
     *
     * @param exporterLabel when given, [TlsChannel.exportedKeyingMaterial] holds [exporterLength] bytes exported with
     *   this label (RFC 8446 exporter, no context). BouncyCastle only exports at the end of the handshake.
     * @throws IOException when the handshake fails; [isCertificateRejection] tells whether the box refused our key.
     */
    fun connect(
        input: InputStream,
        output: OutputStream,
        keyPair: AdbKeyPair,
        exporterLabel: String? = null,
        exporterLength: Int = 0,
    ): TlsChannel {
        val crypto = BcTlsCrypto(SecureRandom())
        val client = Client(crypto, privateKey(keyPair), certificate(keyPair), exporterLabel, exporterLength)
        val protocol = TlsClientProtocol(input, output)
        protocol.connect(client)
        return TlsChannel(protocol, client)
    }

    /**
     * True when [error] (or one of its causes) is a TLS alert by which the box refused our certificate: the box does
     * not know this phone's key (never paired, or the pairing was removed on the TV).
     */
    fun isCertificateRejection(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is TlsFatalAlertReceived && current.alertDescription in REJECTION_ALERTS) return true
            current = current.cause
        }
        return false
    }

    private val REJECTION_ALERTS = setOf(
        AlertDescription.bad_certificate,
        AlertDescription.unsupported_certificate,
        AlertDescription.certificate_revoked,
        AlertDescription.certificate_expired,
        AlertDescription.certificate_unknown,
        AlertDescription.unknown_ca,
        AlertDescription.access_denied,
        AlertDescription.certificate_required,
    )

    /** An open TLS 1.3 session. */
    class TlsChannel internal constructor(private val protocol: TlsClientProtocol, private val client: Client) {
        /** Decrypted data from the box. */
        val input: InputStream get() = protocol.inputStream

        /** Data to the box, encrypted on write. */
        val output: OutputStream get() = protocol.outputStream

        /** The box's certificate (DER), as received; never verified, like adb. */
        val serverCertificate: ByteArray? get() = client.serverCertificate

        /** The keying material asked for in [connect], or null when none was asked. */
        val exportedKeyingMaterial: ByteArray? get() = client.exported

        /** Sends close_notify and closes the underlying streams. Never throws. */
        fun close() {
            runCatching { protocol.close() }
        }
    }

    /** BouncyCastle client: TLS 1.3 only, our certificate on request, any server certificate accepted. */
    class Client internal constructor(
        private val bcCrypto: BcTlsCrypto,
        private val privateKey: AsymmetricKeyParameter,
        private val certificateDer: ByteArray,
        private val exporterLabel: String?,
        private val exporterLength: Int,
    ) : DefaultTlsClient(bcCrypto) {
        @Volatile
        var serverCertificate: ByteArray? = null
            private set

        @Volatile
        var exported: ByteArray? = null
            private set

        override fun getSupportedVersions(): Array<ProtocolVersion> = ProtocolVersion.TLSv13.only()

        override fun getSupportedCipherSuites(): IntArray = TlsUtils.getSupportedCipherSuites(bcCrypto, CIPHER_SUITES)

        override fun notifyHandshakeComplete() {
            super.notifyHandshakeComplete()
            // The label's chars are taken as bytes (ASCII, NUL included); no context, as adb's `use_context = false`.
            if (exporterLabel != null) exported = context.exportKeyingMaterial(exporterLabel, null, exporterLength)
        }

        override fun getAuthentication(): TlsAuthentication = object : TlsAuthentication {
            override fun notifyServerCertificate(serverCertificate: TlsServerCertificate) {
                // Like adb: any certificate is accepted. The pairing code authenticates the box.
                val chain = serverCertificate.certificate
                this@Client.serverCertificate = if (chain.isEmpty) null else chain.getCertificateAt(0).encoded
            }

            override fun getClientCredentials(certificateRequest: CertificateRequest): TlsCredentials {
                val offered: java.util.Vector<*>? = certificateRequest.supportedSignatureAlgorithms
                val algorithm = CLIENT_SIGNATURE_ALGORITHMS.firstOrNull { offered?.contains(it) == true }
                    ?: throw TlsFatalAlert(AlertDescription.handshake_failure, "The box accepts no RSA-PSS signature.")
                val chain = Certificate(
                    certificateRequest.certificateRequestContext,
                    arrayOf(CertificateEntry(BcTlsCertificate(bcCrypto, certificateDer), null)),
                )
                return BcDefaultTlsCredentialedSigner(TlsCryptoParameters(context), bcCrypto, privateKey, chain, algorithm)
            }
        }
    }
}
