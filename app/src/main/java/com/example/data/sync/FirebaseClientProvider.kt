package com.example.data.sync

import android.annotation.SuppressLint
import android.content.Context
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

object FirebaseClientProvider {
    @Volatile
    private var cachedConfigured: Boolean? = null

    fun isConfigured(context: Context): Boolean {
        cachedConfigured?.let { return it }
        val configured = try {
            val dbId = context.getString(R.string.firestore_database_id)
            if (dbId.isBlank()) {
                false
            } else if (FirebaseApp.getApps(context).isNotEmpty()) {
                true
            } else {
                FirebaseApp.initializeApp(context) != null
            }
        } catch (_: Exception) {
            false
        }
        cachedConfigured = configured
        return configured
    }

    @SuppressLint("DiscouragedApi")
    fun getDefaultWebClientId(context: Context): String? {
        return try {
            val resId = context.resources.getIdentifier(
                "default_web_client_id",
                "string",
                context.packageName
            )
            if (resId != 0) context.getString(resId).takeIf { it.isNotBlank() } else null
        } catch (_: Exception) {
            null
        }
    }

    fun getAuthOrNull(context: Context): FirebaseAuth? {
        if (!isConfigured(context)) return null
        return try {
            FirebaseAuth.getInstance()
        } catch (_: Exception) {
            null
        }
    }

    fun getFirestoreOrNull(context: Context): FirebaseFirestore? {
        if (!isConfigured(context)) return null
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            if (dbId.isBlank()) null else FirebaseFirestore.getInstance(dbId)
        } catch (_: Exception) {
            null
        }
    }
}
