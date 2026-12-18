package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

const val TARGET_FIRESTORE_DATABASE_ID = "ai-studio-209bed94-e0f8-4136-b516-f981f79cf29d"

fun getLaboFirestore(context: Context): FirebaseFirestore {
    val app = FirebaseApp.getInstance()
    val configuredDbId = context.applicationContext.getString(R.string.firestore_database_id)
        .ifBlank { TARGET_FIRESTORE_DATABASE_ID }
    return FirebaseFirestore.getInstance(app, configuredDbId)
}

fun buildFirestoreDiagnostics(
    context: Context,
    uidOverride: String? = null,
    emailOverride: String? = null,
): String {
    val app = try {
        FirebaseApp.getInstance()
    } catch (_: Exception) {
        null
    }
    val projectId = app?.options?.projectId ?: "(không xác định)"
    val databaseId = try {
        context.applicationContext.getString(R.string.firestore_database_id)
    } catch (_: Exception) {
        TARGET_FIRESTORE_DATABASE_ID
    }
    val currentUser = try {
        FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }
    val uid = uidOverride ?: currentUser?.uid ?: "(null - chưa đăng nhập)"
    val email = emailOverride ?: currentUser?.email ?: "(trống)"
    return "projectId: $projectId\ndatabaseId: $databaseId\nuid: $uid\nemail: $email"
}

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val app = try {
        FirebaseApp.getInstance()
    } catch (_: Exception) {
        null
    }
    val currentUser = try {
        FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("projectId", app?.options?.projectId)
        put("databaseId", TARGET_FIRESTORE_DATABASE_ID)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}
