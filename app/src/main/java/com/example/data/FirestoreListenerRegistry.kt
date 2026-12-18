package com.example.data

import android.util.Log
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicReference

/**
 * Central registry for active Firestore ListenerRegistration instances across
 * ViewModels and background services (`shippers`, `orders`, `labos`).
 *
 * Ensures every listener is synchronously removed on sign-out or when auth.currentUser becomes null,
 * and tracks fresh ID token refreshes after sign-in to prevent stale-token PERMISSION_DENIED errors.
 */
object FirestoreListenerRegistry {

    private const val TAG = "FirestoreListeners"
    private const val FRESH_TOKEN_TTL_MS = 10_000L

    private val activeListeners = ConcurrentHashMap<String, CopyOnWriteArraySet<ListenerRegistration>>()
    private val lastFreshToken = AtomicReference<Pair<String, Long>?>(null)

    fun register(collectionTag: String, registration: ListenerRegistration): () -> Unit {
        val bucket = activeListeners.getOrPut(collectionTag) { CopyOnWriteArraySet() }
        bucket.add(registration)
        return {
            bucket.remove(registration)
            try {
                registration.remove()
            } catch (e: Exception) {
                Log.w(TAG, "Error removing listener [$collectionTag]: ${e.message}")
            }
        }
    }

    fun removeAll() {
        var removedCount = 0
        for ((tag, bucket) in activeListeners) {
            val snapshot = bucket.toList()
            bucket.clear()
            for (reg in snapshot) {
                try {
                    reg.remove()
                    removedCount++
                } catch (e: Exception) {
                    Log.w(TAG, "Error removing listener [$tag] during cleanup: ${e.message}")
                }
            }
        }
        lastFreshToken.set(null)
        if (removedCount > 0) {
            Log.d(TAG, "Removed $removedCount active Firestore listener(s) on sign-out/cleanup")
        }
    }

    /**
     * Forces a fresh Firebase ID token once per sign-in (or after TTL expires)
     * so Firestore always receives the newest auth token before attaching listeners.
     */
    suspend fun ensureFreshIdToken(user: FirebaseUser, forceAlways: Boolean = false) {
        val uid = user.uid
        val now = System.currentTimeMillis()
        val cached = lastFreshToken.get()
        if (!forceAlways && cached != null && cached.first == uid && (now - cached.second) < FRESH_TOKEN_TTL_MS) {
            return
        }
        user.getIdToken(true).await()
        lastFreshToken.set(uid to System.currentTimeMillis())
        Log.d(TAG, "Refreshed Firebase ID token for uid=$uid")
    }

    fun clearTokenCache() {
        lastFreshToken.set(null)
    }
}
