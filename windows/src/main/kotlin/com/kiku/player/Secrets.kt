package com.kiku.player

import com.sun.jna.platform.win32.Crypt32Util
import java.security.SecureRandom
import java.util.Base64

/**
 * Keeps the network password encrypted by Windows itself (DPAPI), tied to this Windows account, so a copy of Kiku's
 * settings file alone doesn't reveal it.
 */
internal object Secrets {
    fun encrypt(plain: String): String = Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(plain.toByteArray()))

    /** Null if it can't be read, for example on another Windows account. The person then simply picks a new name. */
    fun decrypt(stored: String): String? = runCatching { String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(stored))) }.getOrNull()

    /** Nobody has to think of it or type it, and because the network sends it unencrypted, it can't be a reused password. */
    fun newPassword(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(18).also { SecureRandom().nextBytes(it) })
}
