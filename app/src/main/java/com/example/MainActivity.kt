package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.alarm.AppVisibilityTracker
import com.example.alarm.IncomingOrderCoordinator
import com.example.alarm.OrderAlarmService
import com.example.data.FirestoreListenerRegistry
import com.example.data.ShipperRepository
import com.example.data.UiState
import com.example.data.buildFirestoreDiagnostics
import com.example.data.getLaboFirestore
import com.example.location.LocationTrackingService
import com.example.ui.ShipperDashboardScreen
import com.example.ui.ShipperViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.MissingShipperProfileScreen
import com.example.ui.auth.signOut
import com.example.ui.theme.LaboShipperTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        AppVisibilityTracker.onMainStarted()
    }

    override fun onStop() {
        AppVisibilityTracker.onMainStopped()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LaboShipperTheme {
                AppNavigation()
            }
        }
    }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var authErrorBanner by remember { mutableStateOf<String?>(null) }
    var isVerifyingLogin by remember { mutableStateOf(false) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val updatedUser = firebaseAuth.currentUser
            if (updatedUser == null) {
                FirestoreListenerRegistry.removeAll()
                IncomingOrderCoordinator.reset(null)
                isVerifyingLogin = false
            }
            currentUser = updatedUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null || isVerifyingLogin) {
        AuthScreen(
            externalError = authErrorBanner,
            onClearExternalError = { authErrorBanner = null },
            onVerifyingLoginChange = { verifying -> isVerifyingLogin = verifying },
            onAuthSuccess = {
                isVerifyingLogin = false
                currentUser = auth.currentUser
            },
        )
    } else {
        key(user.uid) {
            AuthenticatedShipperHost(
                currentUserId = user.uid,
                displayName = user.displayName,
                email = user.email,
                onAccountLocked = { lockedMessage ->
                    authErrorBanner = lockedMessage
                },
            )
        }
    }
}

@Composable
private fun AuthenticatedShipperHost(
    currentUserId: String,
    displayName: String?,
    email: String?,
    onAccountLocked: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val viewModel: ShipperViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = getLaboFirestore(app.applicationContext)
                ShipperViewModel(
                    repository = ShipperRepository(db = db, appContext = app.applicationContext),
                    currentUserId = currentUserId,
                    userDisplayName = displayName,
                    userEmail = email,
                    appContext = app.applicationContext,
                )
            }
        },
    )

    val shipperUiState by viewModel.shipperState.collectAsStateWithLifecycle()

    val performSignOut: () -> Unit = {
        FirestoreListenerRegistry.removeAll()
        IncomingOrderCoordinator.reset(context.applicationContext)
        LocationTrackingService.stop(context.applicationContext)
        signOut(scope)
    }

    when (val state = shipperUiState) {
        is UiState.Loading -> {
            Scaffold { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.login_checking),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }

        is UiState.Error -> {
            val diag = remember(currentUserId, email) {
                buildFirestoreDiagnostics(context, uidOverride = currentUserId, emailOverride = email)
            }
            Scaffold { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    androidx.compose.material3.Card(
                        colors = androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Không thể đọc hồ sơ Shipper",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = state.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (!state.message.contains("projectId:")) {
                                Text(
                                    text = diag,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = performSignOut) {
                        Text(stringResource(R.string.login_sign_out))
                    }
                }
            }
        }

        is UiState.Success -> {
            val shipper = state.data
            when {
                shipper == null -> {
                    MissingShipperProfileScreen(
                        uid = currentUserId,
                        email = email,
                        onSignOut = performSignOut,
                    )
                }

                shipper.isAdmin -> {
                    val adminBlockedMsg = "Tài khoản Admin không được phép đăng nhập ứng dụng Shipper."
                    LaunchedEffect(shipper.uid) {
                        FirestoreListenerRegistry.removeAll()
                        IncomingOrderCoordinator.reset(context.applicationContext)
                        LocationTrackingService.stop(context.applicationContext)
                        onAccountLocked(adminBlockedMsg)
                        signOut(scope)
                    }
                    Scaffold { padding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(padding),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text(adminBlockedMsg, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }

                shipper.isLocked -> {
                    val lockedMsg = stringResource(R.string.login_locked_message)
                    LaunchedEffect(shipper.uid) {
                        FirestoreListenerRegistry.removeAll()
                        IncomingOrderCoordinator.reset(context.applicationContext)
                        LocationTrackingService.stop(context.applicationContext)
                        onAccountLocked(lockedMsg)
                        signOut(scope)
                    }
                    Scaffold { padding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(padding),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text(lockedMsg, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }

                else -> {
                    ShipperDashboardScreen(
                        viewModel = viewModel,
                        shipper = shipper,
                        onSignOut = performSignOut,
                    )
                }
            }
        }
    }
}
