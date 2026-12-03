package com.kiku.player

import com.sun.jna.platform.win32.Crypt32Util
import java.security.SecureRandom
import java.util.Base64

// dpapi password
internal object Secrets {
    fun encrypt(plain: String): String = Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(plain.toByteArray()))

    // null = cant decrypt, pick a new name
    fun decrypt(stored: String): String? = runCatching { String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(stored))) }.getOrNull()

    // random pw, network sends it in plain text (yes really) so never reuse
    fun newPassword(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(18).also { SecureRandom().nextBytes(it) })
}
