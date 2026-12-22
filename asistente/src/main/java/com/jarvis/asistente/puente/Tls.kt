package com.jarvis.asistente.puente

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.security.auth.x500.X500Principal

/**
 * Certificado propio del teléfono para la página segura (https). La clave se crea una vez dentro del
 * Android Keystore y nunca sale del teléfono. El navegador avisa «conexión no privada» la primera vez
 * porque ninguna empresa lo firma: es lo esperado.
 */
object Tls {
    private const val ALIAS = "jarvis_puente_tls"

    private fun asegurarClave() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(ALIAS)) return
        val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        g.initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512, KeyProperties.DIGEST_NONE)
            .setCertificateSubject(X500Principal("CN=JARVIS"))
            .setCertificateSerialNumber(BigInteger.valueOf(System.currentTimeMillis()))
            .setCertificateNotBefore(Date(System.currentTimeMillis() - 86_400_000L))
            .setCertificateNotAfter(Date(System.currentTimeMillis() + 10L * 365 * 86_400_000L))
            .build())
        g.generateKeyPair()
    }

    fun servidor(ctx: Context, puerto: Int): ServerSocket {
        asegurarClave()
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, null) }
        val ssl = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        return ssl.serverSocketFactory.createServerSocket(puerto, 16, InetAddress.getByName("0.0.0.0")).apply { reuseAddress = true }
    }
}
