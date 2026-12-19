package com.example.navbridge

import android.security.NetworkSecurityPolicy
import java.util.UUID

internal fun checkFlavor() {
    check(!NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("api.tomtom.com"))
    val vault = TrafficKeyStore("navbridge.test." + UUID.randomUUID())
    val secret = UUID.randomUUID().toString()
    try {
        val sealed = vault.seal(secret)
        check(!sealed.contains(secret))
        check(vault.seal(secret) != sealed)
        check(vault.open(sealed) == secret)
        vault.delete()
        check(runCatching { vault.open(sealed) }.isFailure)
    } finally {
        vault.delete()
    }
}
