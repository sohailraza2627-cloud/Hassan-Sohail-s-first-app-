package com.example.util

/**
 * Prevents the immediate background auto-lock when the user intentionally leaves the app
 * for a system picker (Photo Picker, Backup/Restore SAF picker) or share/WhatsApp/dial intent.
 */
object AppLockSuppressor {
    @Volatile
    private var skipNextBackgroundLock: Boolean = false

    fun suppressNextLock() {
        skipNextBackgroundLock = true
    }

    fun consumeSuppression(): Boolean {
        val wasSuppressed = skipNextBackgroundLock
        skipNextBackgroundLock = false
        return wasSuppressed
    }

    fun clear() {
        skipNextBackgroundLock = false
    }
}
