package tv.clairbox.core.adb.protocol

import org.bouncycastle.asn1.x509.Certificate as X509Structure
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.tls.AlertDescription
import org.bouncycastle.tls.Certificate
import org.bouncycastle.tls.CertificateEntry
import org.bouncycastle.tls.CertificateRequest
import org.bouncycastle.tls.DefaultTlsServer
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.SignatureAndHashAlgorithm
import org.bouncycastle.tls.SignatureScheme
import org.bouncycastle.tls.TlsCredentials
import org.bouncycastle.tls.TlsFatalAlert
import org.bouncycastle.tls.TlsServerProtocol
import org.bouncycastle.tls.crypto.TlsCryptoParameters
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCertificate
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Vector

/**
 * The device side of adb's TLS, for tests: TLS 1.3 only, a self-signed certificate from a random key (adbd makes one
 * per boot), and a client certificate required (`SSL_VERIFY_PEER | SSL_VERIFY_FAIL_IF_NO_PEER_CERT`). [accept] decides
 * whether the client's certificate is trusted, like adbd's `adbd_tls_verify_cert`; a refusal sends a
 * certificate_unknown alert.
 */
class TestTlsServer private constructor(
    private val bcCrypto: BcTlsCrypto,
    private val serverKey: AdbKeyPair,
    private val accept: (X509Structure) -> Boolean,
) : DefaultTlsServer(bcCrypto) {
    @Volatile
    var clientCertificate: X509Structure? = null
        private set

    @Volatile
    var offeredVersions: List<ProtocolVersion> = emptyList()
        private set

    override fun getSupportedVersions(): Array<ProtocolVersion> = ProtocolVersion.TLSv13.only()

    override fun notifyClientVersion(clientVersion: ProtocolVersion) {
        super.notifyClientVersion(clientVersion)
        offeredVersions = context.clientSupportedVersions?.toList().orEmpty()
    }

    /** BoringSSL's default verification preferences. */
    override fun getCertificateRequest(): CertificateRequest {
        val algorithms = Vector(
            listOf(
                SignatureScheme.ecdsa_secp256r1_sha256,
                SignatureScheme.rsa_pss_rsae_sha256,
                SignatureScheme.rsa_pkcs1_sha256,
                SignatureScheme.ecdsa_secp384r1_sha384,
                SignatureScheme.rsa_pss_rsae_sha384,
                SignatureScheme.rsa_pkcs1_sha384,
                SignatureScheme.rsa_pss_rsae_sha512,
                SignatureScheme.rsa_pkcs1_sha512,
            ).map(SignatureScheme::getSignatureAndHashAlgorithm),
        )
        return CertificateRequest(ByteArray(0), algorithms, null, null)
    }

    override fun notifyClientCertificate(clientCertificate: Certificate) {
        if (clientCertificate.isEmpty) throw TlsFatalAlert(AlertDescription.certificate_required)
        val structure = X509Structure.getInstance(clientCertificate.getCertificateAt(0).encoded)
        this.clientCertificate = structure
        if (!accept(structure)) throw TlsFatalAlert(AlertDescription.certificate_unknown)
    }

    override fun getCredentials(): TlsCredentials {
        val chain = Certificate(
            ByteArray(0),
            arrayOf(CertificateEntry(BcTlsCertificate(bcCrypto, AdbTls.certificate(serverKey)), null)),
        )
        return BcDefaultTlsCredentialedSigner(
            TlsCryptoParameters(context),
            bcCrypto,
            PrivateKeyFactory.createKey(serverKey.privateKeyPkcs8()),
            chain,
            SignatureAndHashAlgorithm.rsa_pss_rsae_sha256,
        )
    }

    /** adb's exported keying material of the session (label `adb-label\0`, 64 bytes), set when the handshake ends. */
    @Volatile
    var adbExportedKey: ByteArray? = null
        private set

    override fun notifyHandshakeComplete() {
        super.notifyHandshakeComplete()
        adbExportedKey = context.exportKeyingMaterial("adb-label\u0000", null, 64)
    }

    /** An accepted session. */
    class Session(val server: TestTlsServer, val protocol: TlsServerProtocol) {
        val input: InputStream get() = protocol.inputStream
        val output: OutputStream get() = protocol.outputStream
    }

    companion object {
        /** A random server key, made once: generating RSA keys is slow. */
        val serverKey: AdbKeyPair by lazy { AdbKeyPair.generate() }

        /** Runs the server handshake on [input]/[output] (blocking). Throws when it fails or [accept] says no. */
        fun accept(input: InputStream, output: OutputStream, accept: (X509Structure) -> Boolean = { true }): Session {
            val server = TestTlsServer(BcTlsCrypto(SecureRandom()), serverKey, accept)
            val protocol = TlsServerProtocol(input, output)
            protocol.accept(server)
            return Session(server, protocol)
        }

        /** The modulus of the RSA key in [certificate]. */
        fun modulusOf(certificate: X509Structure): java.math.BigInteger =
            org.bouncycastle.asn1.pkcs.RSAPublicKey.getInstance(
                certificate.subjectPublicKeyInfo.parsePublicKey(),
            ).modulus
    }
}
