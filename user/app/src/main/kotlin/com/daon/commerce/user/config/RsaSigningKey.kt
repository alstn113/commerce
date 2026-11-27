package com.daon.commerce.user.config

import com.nimbusds.jose.jwk.RSAKey
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

private const val RSA = "RSA"
private const val GENERATED_KEY_BITS = 2048

fun rsaSigningKey(privateKeyPem: String?): RSAKey {
    if (privateKeyPem.isNullOrBlank()) {
        return generatedSigningKey()
    }
    val keyFactory = KeyFactory.getInstance(RSA)
    val encoded = Base64.getMimeDecoder().decode(
        privateKeyPem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .trim(),
    )
    val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(encoded)) as RSAPrivateCrtKey
    val publicKey = keyFactory.generatePublic(
        RSAPublicKeySpec(privateKey.modulus, privateKey.publicExponent),
    ) as RSAPublicKey
    return RSAKey
        .Builder(publicKey)
        .privateKey(privateKey)
        .keyIDFromThumbprint()
        .build()
}

private fun generatedSigningKey(): RSAKey {
    val generator = KeyPairGenerator.getInstance(RSA)
    generator.initialize(GENERATED_KEY_BITS)
    val keyPair = generator.generateKeyPair()
    return RSAKey
        .Builder(keyPair.public as RSAPublicKey)
        .privateKey(keyPair.private)
        .keyIDFromThumbprint()
        .build()
}
