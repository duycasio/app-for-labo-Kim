package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await

class ShipperPermissionDeniedException(
    val stepDescription: String,
    val firestoreCode: String,
    val diagnostics: String,
    override val cause: Throwable,
) : Exception(
    "Bị chặn bởi Firestore Security Rules ($firestoreCode) khi $stepDescription: ${cause.message ?: "Missing or insufficient permissions."}\n\n$diagnostics",
    cause,
)

class ShipperRepository(
    private val db: FirebaseFirestore,
    private val appContext: Context? = null,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        db = getLaboFirestore(context.applicationContext),
        appContext = context.applicationContext,
    )

    private fun buildDiagnostics(uidOverride: String? = null, emailOverride: String? = null): String {
        val ctx = appContext
        return if (ctx != null) {
            buildFirestoreDiagnostics(ctx, uidOverride = uidOverride, emailOverride = emailOverride)
        } else {
            val app = try { com.google.firebase.FirebaseApp.getInstance() } catch (_: Exception) { null }
            val current = auth.currentUser
            "projectId: ${app?.options?.projectId ?: "(không xác định)"}\n" +
                "databaseId: $TARGET_FIRESTORE_DATABASE_ID\n" +
                "uid: ${uidOverride ?: current?.uid ?: "(null)"}\n" +
                "email: ${emailOverride ?: current?.email ?: "(trống)"}"
        }
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Shipper chưa đăng nhập.")
    }

    private fun cacheResolvedDocId(uid: String, docId: String) {
        resolvedDocIdCache[uid] = docId
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString("doc_$uid", docId)
            ?.apply()
    }

    private fun getTargetDocId(uid: String): String {
        resolvedDocIdCache[uid]?.let { return it }
        val cached = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.getString("doc_$uid", null)
        return if (!cached.isNullOrBlank()) {
            resolvedDocIdCache[uid] = cached
            cached
        } else {
            uid
        }
    }

    fun saveSelectedLaboId(laboId: String) {
        if (laboId.isBlank() || laboId == Labo.DEFAULT_ID) return
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_SELECTED_LABO_ID, laboId)
            ?.apply()
    }

    fun getSelectedLaboId(): String? {
        return appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.getString(KEY_SELECTED_LABO_ID, null)
            ?.takeIf { it.isNotBlank() && it != Labo.DEFAULT_ID }
    }

    suspend fun fetchLaboById(laboId: String): Labo? {
        val cleanId = laboId.trim()
        if (cleanId.isBlank() || cleanId == Labo.DEFAULT_ID) return null
        if (auth.currentUser == null) return null
        return try {
            val doc = db.collection("labos").document(cleanId).get().await()
            if (auth.currentUser == null) return null
            if (doc.exists()) doc.toLabo() else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (auth.currentUser != null) {
                handleFirestoreError(e, OperationType.GET, "labos/$cleanId")
            }
            null
        }
    }

    /**
     * 3-step Shipper profile lookup:
     * 1. Direct read: shippers/{uid}
     * 2. Query by field: whereEqualTo("uid", uid)
     * 3. Fallback query by email: whereEqualTo("email", email) (exact + lowercase)
     * Throws ShipperPermissionDeniedException explicitly on PERMISSION_DENIED with full diagnostics.
     */
    suspend fun findShipperDocument(uid: String, email: String?): Shipper? {
        if (uid.isBlank() || auth.currentUser?.uid != uid) return null

        // Step 1: Direct document shippers/{uid}
        val directDocRef = db.collection("shippers").document(uid)
        try {
            val directSnap = directDocRef.get().await()
            if (directSnap.exists()) {
                val shipper = directSnap.toObject(
                    Shipper::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                if (shipper != null) {
                    cacheResolvedDocId(uid, directSnap.id)
                    return shipper
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throwIfPermissionDeniedOrLog(
                e = e,
                operationType = OperationType.GET,
                path = directDocRef.path,
                stepDescription = "đọc trực tiếp shippers/$uid",
                uidOverride = uid,
                emailOverride = email,
            )
        }

        // Step 2: Query whereEqualTo("uid", uid)
        if (auth.currentUser?.uid != uid) return null
        try {
            val byUidSnap = db.collection("shippers")
                .whereEqualTo("uid", uid)
                .limit(1)
                .get()
                .await()
            if (!byUidSnap.isEmpty) {
                val doc = byUidSnap.documents.first()
                val shipper = doc.toObject(
                    Shipper::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                if (shipper != null) {
                    cacheResolvedDocId(uid, doc.id)
                    return shipper
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throwIfPermissionDeniedOrLog(
                e = e,
                operationType = OperationType.LIST,
                path = "shippers",
                stepDescription = "truy vấn shippers theo uid=$uid",
                uidOverride = uid,
                emailOverride = email,
            )
        }

        // Step 3: Fallback query whereEqualTo("email", ...) (exact and lowercase)
        if (auth.currentUser?.uid != uid) return null
        val trimmedEmail = email?.trim().orEmpty()
        if (trimmedEmail.isNotEmpty()) {
            val emailCandidates = listOf(trimmedEmail, trimmedEmail.lowercase()).distinct()
            for (candidate in emailCandidates) {
                try {
                    val byEmailSnap = db.collection("shippers")
                        .whereEqualTo("email", candidate)
                        .limit(1)
                        .get()
                        .await()
                    if (!byEmailSnap.isEmpty) {
                        val doc = byEmailSnap.documents.first()
                        val shipper = doc.toObject(
                            Shipper::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                        if (shipper != null) {
                            cacheResolvedDocId(uid, doc.id)
                            return shipper
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throwIfPermissionDeniedOrLog(
                        e = e,
                        operationType = OperationType.LIST,
                        path = "shippers",
                        stepDescription = "truy vấn dự phòng shippers theo email=$candidate",
                        uidOverride = uid,
                        emailOverride = email,
                    )
                }
            }
        }

        return null
    }

    private fun throwIfPermissionDeniedOrLog(
        e: Exception,
        operationType: OperationType,
        path: String,
        stepDescription: String,
        uidOverride: String? = null,
        emailOverride: String? = null,
    ) {
        // Suppress late errors caused by signing out mid-flight
        val activeUser = auth.currentUser
        if (activeUser == null || (uidOverride != null && activeUser.uid != uidOverride)) {
            Log.d(TAG, "Bỏ qua lỗi Firestore sau khi đăng xuất tại $path")
            return
        }
        val fsError = generateSequence<Throwable>(e) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        handleFirestoreError(fsError ?: e, operationType, path)
        if (fsError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            Log.e(TAG, "PERMISSION_DENIED khi $stepDescription tại $path", fsError)
            throw ShipperPermissionDeniedException(
                stepDescription = stepDescription,
                firestoreCode = fsError.code.name,
                diagnostics = buildDiagnostics(uidOverride = uidOverride, emailOverride = emailOverride),
                cause = fsError,
            )
        }
        throw e
    }

    fun observeShipper(uid: String, email: String? = null): Flow<Shipper?> = flow {
        val currentUser = auth.currentUser
        if (uid.isBlank() || currentUser == null || currentUser.uid != uid) {
            emit(null)
            return@flow
        }

        // Guarantee Firestore has the freshest ID token before issuing queries/listeners
        try {
            FirestoreListenerRegistry.ensureFreshIdToken(currentUser)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (auth.currentUser?.uid != uid) {
                emit(null)
                return@flow
            }
            Log.w(TAG, "Không thể làm mới ID token trước khi đọc shippers/$uid: ${e.message}")
        }

        if (auth.currentUser?.uid != uid) {
            emit(null)
            return@flow
        }

        val resolved = findShipperDocument(uid, email)
        if (resolved == null || auth.currentUser?.uid != uid) {
            emit(null)
            return@flow
        }

        val docId = resolved.id.ifBlank { uid }
        cacheResolvedDocId(uid, docId)
        val docRef = db.collection("shippers").document(docId)

        emitAll(
            callbackFlow {
                if (auth.currentUser?.uid != uid) {
                    close()
                    return@callbackFlow
                }

                var registrationRef: com.google.firebase.firestore.ListenerRegistration? = null
                var unregisterRef: (() -> Unit)? = null
                val registration = docRef.addSnapshotListener { snapshot, error ->
                    if (auth.currentUser?.uid != uid) {
                        unregisterRef?.invoke() ?: registrationRef?.remove()
                        close()
                        return@addSnapshotListener
                    }
                    if (error != null) {
                        handleFirestoreError(error, OperationType.GET, docRef.path)
                        if (error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                            close(
                                ShipperPermissionDeniedException(
                                    stepDescription = "lắng nghe realtime ${docRef.path}",
                                    firestoreCode = error.code.name,
                                    diagnostics = buildDiagnostics(uidOverride = uid, emailOverride = email),
                                    cause = error,
                                )
                            )
                        } else {
                            close(error)
                        }
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        trySend(
                            snapshot.toObject(
                                Shipper::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                            )
                        )
                    } else {
                        trySend(null)
                    }
                }
                registrationRef = registration
                unregisterRef = FirestoreListenerRegistry.register("shippers", registration)

                awaitClose { unregisterRef?.invoke() ?: registrationRef?.remove() }
            }
        )
    }

    fun observeOrders(
        shipperIdentifiers: Set<String>,
        expectedLaboId: String? = null,
    ): Flow<OrdersFeedData> = callbackFlow {
        val cleanIds = shipperIdentifiers
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
        val sessionUid = auth.currentUser?.uid
        if (cleanIds.isEmpty() || sessionUid.isNullOrBlank()) {
            trySend(OrdersFeedData())
            awaitClose {}
            return@callbackFlow
        }

        var registrationRef: com.google.firebase.firestore.ListenerRegistration? = null
        var unregisterRef: (() -> Unit)? = null
        val registration = db.collection("orders").addSnapshotListener { snapshot, error ->
            if (auth.currentUser?.uid != sessionUid) {
                unregisterRef?.invoke() ?: registrationRef?.remove()
                close()
                return@addSnapshotListener
            }
            if (error != null) {
                handleFirestoreError(error, OperationType.LIST, "orders")
                val totalDocs = snapshot?.documents?.size ?: 0
                val errorDesc = "${error.code.name}: ${error.localizedMessage ?: error.message ?: "Lỗi Firestore"}"
                trySend(
                    OrdersFeedData(
                        orders = emptyList(),
                        totalDocsInOrders = totalDocs,
                        matchedShipperDocs = 0,
                        firestoreError = errorDesc,
                    )
                )
                return@addSnapshotListener
            }

            val docs = snapshot?.documents.orEmpty()
            val matchedOrders = docs.mapNotNull { doc ->
                doc.toFlexibleOrderIfMatches(cleanIds, expectedLaboId = expectedLaboId)
            }.sortedByDescending { (it.createdAt ?: it.updatedAt)?.seconds ?: 0L }

            trySend(
                OrdersFeedData(
                    orders = matchedOrders,
                    totalDocsInOrders = docs.size,
                    matchedShipperDocs = matchedOrders.size,
                    firestoreError = null,
                )
            )
        }
        registrationRef = registration
        unregisterRef = FirestoreListenerRegistry.register("orders", registration)

        awaitClose { unregisterRef?.invoke() ?: registrationRef?.remove() }
    }

    suspend fun updateFcmToken(uid: String, token: String, docIdOverride: String? = null): Result<Unit> {
        val targetDocId = docIdOverride?.takeIf { it.isNotBlank() } ?: getTargetDocId(uid)
        val docPath = "shippers/$targetDocId"
        return try {
            val currentUid = requireUserId()
            if (currentUid != uid || token.isBlank()) return Result.success(Unit)
            db.collection("shippers").document(targetDocId)
                .update(
                    mapOf(
                        "fcmToken" to token.take(512),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateShiftStatus(
        uid: String,
        online: Boolean,
        lat: Double? = null,
        lng: Double? = null,
        docIdOverride: String? = null,
    ): Result<Unit> {
        val targetDocId = docIdOverride?.takeIf { it.isNotBlank() } ?: getTargetDocId(uid)
        val docPath = "shippers/$targetDocId"
        return try {
            val currentUid = requireUserId()
            check(currentUid == uid) { "Không khớp tài khoản shipper." }
            val updates = mutableMapOf<String, Any>(
                "isOnline" to online,
                "lastUpdated" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
                updates["lat"] = lat
                updates["lng"] = lng
            }
            db.collection("shippers").document(targetDocId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateLocation(uid: String, lat: Double, lng: Double): Result<Unit> {
        val targetDocId = getTargetDocId(uid)
        val docPath = "shippers/$targetDocId"
        return try {
            val currentUid = requireUserId()
            if (currentUid != uid) return Result.success(Unit)
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return Result.success(Unit)
            db.collection("shippers").document(targetDocId)
                .update(
                    mapOf(
                        "isOnline" to true,
                        "lat" to lat,
                        "lng" to lng,
                        "lastUpdated" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun acceptOrder(orderId: String): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Mã đơn không hợp lệ" }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to OrderStatus.ACCEPTED,
                        "acceptedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markPickedUp(orderId: String): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Mã đơn không hợp lệ" }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to OrderStatus.PICKED_UP,
                        "pickedUpAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markDelivered(orderId: String): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Mã đơn không hợp lệ" }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to OrderStatus.DELIVERED,
                        "deliveredAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun completeOrder(orderId: String): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Mã đơn không hợp lệ" }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to OrderStatus.COMPLETED,
                        "completedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun rejectOrder(orderId: String, reason: String): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Mã đơn không hợp lệ" }
            val cleanReason = reason.trim().ifBlank { "Không thể nhận đơn lúc này" }.take(300)
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to OrderStatus.REJECTED,
                        "rejectReason" to cleanReason,
                        "rejectedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "ShipperRepository"
        private const val PREFS_NAME = "shipper_doc_cache"
        private const val KEY_SELECTED_LABO_ID = "selected_labo_id"
        private val resolvedDocIdCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    }
}
