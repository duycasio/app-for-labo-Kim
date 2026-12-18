package com.example.ui.auth

import android.content.Context
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ShipperPermissionDeniedException
import com.example.data.ShipperRepository
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.example.data.FirestoreListenerRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

fun signOut(
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {},
) {
    FirestoreListenerRegistry.removeAll()
    scope.launch {
        withContext(NonCancellable) {
            FirestoreListenerRegistry.removeAll()
            Firebase.auth.signOut()
            onSignOutComplete()
        }
    }
}

private fun mapAuthExceptionToVietnamese(
    context: Context,
    e: Exception,
    uidOverride: String? = null,
    emailOverride: String? = null,
): String {
    if (e is ShipperPermissionDeniedException) {
        return e.message ?: "Lỗi phân quyền Firestore (PERMISSION_DENIED).\n\n${
            com.example.data.buildFirestoreDiagnostics(context, uidOverride, emailOverride)
        }"
    }
    val firestoreError = generateSequence<Throwable>(e) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
    if (firestoreError != null) {
        val diag = com.example.data.buildFirestoreDiagnostics(context, uidOverride, emailOverride)
        return if (firestoreError.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            "Lỗi phân quyền Firestore (PERMISSION_DENIED): ${firestoreError.message ?: "Bị chặn bởi Security Rules"}\n\n$diag"
        } else {
            "Lỗi đọc dữ liệu Firestore (${firestoreError.code.name}): ${firestoreError.message ?: "Vui lòng thử lại"}\n\n$diag"
        }
    }

    return when (e) {
        is FirebaseNetworkException ->
            "Mất kết nối mạng. Vui lòng kiểm tra Wi-Fi hoặc 4G rồi thử lại."
        is FirebaseTooManyRequestsException ->
            "Thử đăng nhập quá nhiều lần. Vui lòng đợi ít phút rồi thử lại."
        is FirebaseAuthInvalidUserException ->
            "Email không tồn tại hoặc tài khoản đã bị vô hiệu hóa."
        is FirebaseAuthInvalidCredentialsException ->
            "Email hoặc mật khẩu không đúng. Vui lòng kiểm tra lại."
        is FirebaseAuthException -> when (e.errorCode) {
            "ERROR_INVALID_EMAIL" -> "Định dạng Email không hợp lệ."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" ->
                "Email hoặc mật khẩu không đúng. Vui lòng kiểm tra lại."
            "ERROR_USER_NOT_FOUND" -> "Tài khoản không tồn tại trên hệ thống."
            "ERROR_USER_DISABLED" -> "Tài khoản đã bị khóa, vui lòng liên hệ văn phòng."
            "ERROR_NETWORK_REQUEST_FAILED" ->
                "Mất kết nối mạng. Vui lòng kiểm tra Wi-Fi hoặc 4G rồi thử lại."
            else -> "Đăng nhập thất bại (${e.errorCode}). Vui lòng thử lại."
        }
        else -> {
            val msg = e.localizedMessage.orEmpty()
            if (msg.contains("network", ignoreCase = true) || msg.contains("unavailable", ignoreCase = true)) {
                "Mất kết nối mạng. Vui lòng kiểm tra Wi-Fi hoặc 4G rồi thử lại."
            } else {
                "Không thể đăng nhập: ${msg.ifBlank { "Vui lòng kiểm tra lại thông tin và thử lại." }}"
            }
        }
    }
}

@Composable
fun AuthScreen(
    externalError: String? = null,
    onClearExternalError: () -> Unit = {},
    onVerifyingLoginChange: (Boolean) -> Unit = {},
    onAuthSuccess: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val repo = remember(context) { ShipperRepository(context.applicationContext) }

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val displayedError = localError ?: externalError

    fun submitLogin() {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isEmpty()) {
            localError = "Vui lòng nhập Email tài khoản shipper."
            return
        }
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            localError = "Địa chỉ Email chưa đúng định dạng."
            return
        }
        if (password.isEmpty()) {
            localError = "Vui lòng nhập Mật khẩu."
            return
        }

        localError = null
        onClearExternalError()
        isLoading = true
        onVerifyingLoginChange(true)

        scope.launch {
            var signedInUid: String? = null
            var signedInEmail: String? = null
            try {
                val result = Firebase.auth
                    .signInWithEmailAndPassword(trimmedEmail, password)
                    .await()
                val user = result.user
                val uid = user?.uid
                signedInUid = uid
                signedInEmail = user?.email ?: trimmedEmail
                if (uid.isNullOrBlank()) {
                    onVerifyingLoginChange(false)
                    localError = "Không xác định được tài khoản đăng nhập."
                    isLoading = false
                    return@launch
                }

                // Force a fresh ID token so Firestore Security Rules see the newly signed-in user immediately
                FirestoreListenerRegistry.ensureFreshIdToken(user, forceAlways = true)

                // Read shippers/{uid} (with fallback lookup) and validate Shipper role & accountStatus
                val shipper = repo.findShipperDocument(uid, signedInEmail)
                val rejectReason = when {
                    shipper == null ->
                        "Không tìm thấy hồ sơ Shipper trong hệ thống. Chỉ tài khoản Shipper mới được phép đăng nhập."
                    shipper.isAdmin ->
                        "Tài khoản Admin không được phép đăng nhập ứng dụng Shipper."
                    shipper.isLocked ->
                        context.getString(R.string.login_locked_message)
                    else -> null
                }

                if (rejectReason != null) {
                    withContext(NonCancellable) {
                        FirestoreListenerRegistry.removeAll()
                        Firebase.auth.signOut()
                    }
                    onVerifyingLoginChange(false)
                    localError = rejectReason
                    isLoading = false
                    return@launch
                }

                val activeLaboId = shipper?.laboId?.trim().orEmpty()
                if (activeLaboId.isNotBlank()) {
                    repo.saveSelectedLaboId(activeLaboId)
                }

                isLoading = false
                onVerifyingLoginChange(false)
                onAuthSuccess()
            } catch (e: CancellationException) {
                onVerifyingLoginChange(false)
                throw e
            } catch (e: Exception) {
                Log.w("Auth", "Email/password sign-in or shipper lookup failed", e)
                val capturedUid = signedInUid ?: Firebase.auth.currentUser?.uid
                val capturedEmail = signedInEmail ?: Firebase.auth.currentUser?.email ?: trimmedEmail
                withContext(NonCancellable) {
                    FirestoreListenerRegistry.removeAll()
                    if (Firebase.auth.currentUser != null) {
                        Firebase.auth.signOut()
                    }
                }
                onVerifyingLoginChange(false)
                localError = mapAuthExceptionToVietnamese(
                    context = context,
                    e = e,
                    uidOverride = capturedUid,
                    emailOverride = capturedEmail,
                )
                isLoading = false
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_labo_dispatch),
                    contentDescription = "Minh họa giao nhận Labo nha khoa",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(24.dp)),
                )

                Text(
                    text = stringResource(R.string.login_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = stringResource(R.string.login_subtitle),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        OutlinedTextField(
                            value = email,
                            onValueChange = {
                                email = it
                                localError = null
                                onClearExternalError()
                            },
                            label = { Text(stringResource(R.string.login_email_label), fontSize = 16.sp) },
                            placeholder = { Text(stringResource(R.string.login_email_placeholder)) },
                            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                            singleLine = true,
                            enabled = !isLoading,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next,
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                            textStyle = MaterialTheme.typography.bodyLarge,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("email_input"),
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                localError = null
                                onClearExternalError()
                            },
                            label = { Text(stringResource(R.string.login_password_label), fontSize = 16.sp) },
                            placeholder = { Text(stringResource(R.string.login_password_placeholder)) },
                            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.testTag("toggle_password_visibility"),
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) {
                                            Icons.Default.VisibilityOff
                                        } else {
                                            Icons.Default.Visibility
                                        },
                                        contentDescription = if (passwordVisible) "Ẩn mật khẩu" else "Hiện mật khẩu",
                                    )
                                }
                            },
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            singleLine = true,
                            enabled = !isLoading,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    submitLogin()
                                }
                            ),
                            textStyle = MaterialTheme.typography.bodyLarge,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("password_input"),
                        )

                        if (displayedError != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("login_error_banner"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                    Text(
                                        text = displayedError,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                focusManager.clearFocus()
                                submitLogin()
                            },
                            enabled = !isLoading,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(62.dp)
                                .testTag("login_submit_button"),
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 3.dp,
                                )
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
                                Spacer(Modifier.size(10.dp))
                                Text(
                                    text = stringResource(R.string.login_submit_cta),
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MissingShipperProfileScreen(
    uid: String,
    email: String?,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val diag = remember(uid, email) {
        com.example.data.buildFirestoreDiagnostics(context, uidOverride = uid, emailOverride = email)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PersonOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = stringResource(R.string.login_not_registered_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.login_not_registered_message),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = diag,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("missing_profile_sign_out_button"),
                ) {
                    Text(
                        text = stringResource(R.string.login_sign_out),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
