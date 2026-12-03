package com.example

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.GoogleCredentialHelper
import com.example.auth.GoogleSignInOutcome
import com.example.ui.LocalFamiStrings
import com.example.ui.Tactile3DButton
import com.example.ui.auth.AuthPaperCard
import com.example.ui.auth.AuthPaperTextField
import com.example.ui.auth.GoogleSignInPaperButton
import com.example.ui.auth.LegalConsentRow
import com.example.ui.auth.PasswordStrengthBar
import com.example.ui.auth.PasswordVisibilityToggle
import com.example.ui.theme.*
import com.example.viewmodel.FamilyViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(viewModel: FamilyViewModel) {
    val familyId by viewModel.familyId.collectAsStateWithLifecycle()
    val hasCompletedOnboarding by viewModel.hasCompletedOnboarding.collectAsStateWithLifecycle()
    val familyAction by viewModel.familyAction.collectAsStateWithLifecycle()
    val pendingFamilyName by viewModel.pendingFamilyName.collectAsStateWithLifecycle()
    val managementMode by viewModel.managementMode.collectAsStateWithLifecycle()
    val userAvatarId by viewModel.userAvatarId.collectAsStateWithLifecycle()
    val familyRole by viewModel.familyRole.collectAsStateWithLifecycle()
    val unlockMethod by viewModel.unlockMethod.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val isAuthLoading by viewModel.isAuthLoading.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val pendingEmailVerification by viewModel.pendingEmailVerification.collectAsStateWithLifecycle()
    val pendingVerificationEmail by viewModel.pendingVerificationEmail.collectAsStateWithLifecycle()
    val needsUnlockMethodChoice by viewModel.needsUnlockMethodChoice.collectAsStateWithLifecycle()
    val startInExistingLogin by viewModel.startInExistingLogin.collectAsStateWithLifecycle()

    val isEn = appLanguage.trim().lowercase().startsWith("en")
    val selectedAvatar = remember(userAvatarId) { com.example.ui.AvatarCatalog.getById(userAvatarId) }
    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val paper = FamiTheme.paper

    var currentMode by rememberSaveable {
        mutableStateOf(
            when {
                pendingEmailVerification -> "verify_email"
                needsUnlockMethodChoice -> "choose_unlock"
                familyId != null && (unlockMethod == "pin" || unlockMethod == "biometric") -> "login"
                startInExistingLogin -> "login_existing"
                hasCompletedOnboarding && familyAction == "join" && managementMode == "familiar" -> "join_family"
                hasCompletedOnboarding -> "create_family"
                else -> "select"
            }
        )
    }
    var forgotPrefillEmail by rememberSaveable { mutableStateOf("") }
    var forgotEmailAlreadySent by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(pendingEmailVerification, needsUnlockMethodChoice, familyId, unlockMethod) {
        when {
            pendingEmailVerification -> currentMode = "verify_email"
            needsUnlockMethodChoice -> currentMode = "choose_unlock"
            familyId != null && (unlockMethod == "pin" || unlockMethod == "biometric") &&
                currentMode in setOf("select", "verify_email", "choose_unlock") -> {
                currentMode = "login"
            }
            familyId == null && currentMode == "login" -> {
                currentMode = "select"
            }
        }
    }

    LaunchedEffect(startInExistingLogin) {
        if (startInExistingLogin) {
            currentMode = "login_existing"
            viewModel.consumeStartInExistingLogin()
        }
    }

    var googleErrorLocal by remember { mutableStateOf<String?>(null) }
    var isGoogleLaunching by remember { mutableStateOf(false) }

    fun launchGoogleAuth(
        joinCode: String = "",
        customFamilyName: String = "",
        customUserAlias: String = ""
    ) {
        if (isGoogleLaunching) return
        googleErrorLocal = null
        viewModel.clearAuthError()
        isGoogleLaunching = true
        scope.launch {
            when (val outcome = GoogleCredentialHelper.requestGoogleIdToken(context, isEnglish = isEn)) {
                is GoogleSignInOutcome.Success -> {
                    val credential = GoogleAuthProvider.getCredential(outcome.idToken, null)
                    FirebaseAuth.getInstance().signInWithCredential(credential)
                        .addOnSuccessListener { authRes ->
                            isGoogleLaunching = false
                            authRes.user?.let { user ->
                                viewModel.handleGoogleFirebaseUser(
                                    firebaseUser = user,
                                    joinFamilyCode = joinCode,
                                    customFamilyName = customFamilyName.ifBlank { pendingFamilyName },
                                    customUserAlias = customUserAlias
                                )
                            } ?: run {
                                googleErrorLocal = if (isEn) "Could not sign in with Google." else "No se pudo completar el acceso con Google."
                            }
                        }
                        .addOnFailureListener { err ->
                            isGoogleLaunching = false
                            googleErrorLocal = err.localizedMessage ?: if (isEn) "Google authentication failed." else "Error al autenticar con Google."
                        }
                }
                is GoogleSignInOutcome.Cancelled -> {
                    isGoogleLaunching = false
                }
                is GoogleSignInOutcome.Error -> {
                    isGoogleLaunching = false
                    googleErrorLocal = outcome.message
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(paper.deskBg)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = paper.sheet,
                    border = BorderStroke(1.8.dp, paper.border)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_fami_mascot),
                            contentDescription = "Fami",
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Image(
                            painter = painterResource(
                                id = if (paper.isDark) R.drawable.ic_fami_logo_white else R.drawable.ic_fami_logo_wide
                            ),
                            contentDescription = "Fami",
                            modifier = Modifier.height(30.dp)
                        )
                    }
                }

                val canReopenOnboardingFromAuth = familyId == null && !pendingEmailVerification && !needsUnlockMethodChoice
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = paper.stickyYellow,
                    border = BorderStroke(1.3.dp, paper.border),
                    modifier = if (canReopenOnboardingFromAuth) {
                        Modifier.clickable {
                            viewModel.clearAuthError()
                            viewModel.reopenInitialConfig()
                        }
                    } else {
                        Modifier
                    }
                ) {
                    val pendingAliasHeader by viewModel.pendingUserAlias.collectAsStateWithLifecycle()
                    val currentAliasHeader by viewModel.currentUser.collectAsStateWithLifecycle()
                    val displayHeaderAlias = pendingAliasHeader.takeIf { it.isNotBlank() && !it.contains("@") }
                        ?: currentAliasHeader.takeIf { it.isNotBlank() && !it.contains("@") }
                        ?: ""
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        com.example.ui.MemberAvatarBadge(
                            memberName = displayHeaderAlias.ifBlank { "Fami" },
                            explicitAvatarId = selectedAvatar.id,
                            size = 26.dp,
                            showAliasBelow = false
                        )
                        Text(
                            text = when {
                                managementMode == "individual" && isEn -> "👤 Personal Mode"
                                managementMode == "individual" -> "👤 Modo Individual"
                                isEn -> "🏡 Family"
                                else -> "🏡 Familiar"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black,
                            color = paper.ink
                        )
                        if (canReopenOnboardingFromAuth) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = if (isEn) "Edit region or mode" else "Cambiar región o modo",
                                tint = if (paper.isDark) FamiCoralLight else FamiCoral,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            val displayedError = authError ?: googleErrorLocal
            if (!displayedError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = paper.alertBg,
                    border = BorderStroke(1.4.dp, FamiAlertRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = FamiAlertRed, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = displayedError,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = paper.ink,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            viewModel.clearAuthError()
                            googleErrorLocal = null
                        }) {
                            Icon(Icons.Default.Close, contentDescription = if (isEn) "Close error" else "Cerrar error", tint = paper.ink)
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = currentMode,
                transitionSpec = {
                    (fadeIn(animationSpec = tween(200)) + slideInVertically(animationSpec = tween(200)) { it / 8 })
                        .togetherWith(fadeOut(animationSpec = tween(160)))
                },
                label = "auth_screen_flow"
            ) { mode ->
                when (mode) {
                    "select" -> SelectModeContent(
                        managementMode = managementMode,
                        isEnglish = isEn,
                        isLoading = isAuthLoading || isGoogleLaunching,
                        onCreateFamily = {
                            viewModel.clearAuthError()
                            currentMode = "create_family"
                        },
                        onJoinFamily = {
                            viewModel.clearAuthError()
                            viewModel.updateManagementMode("familiar")
                            currentMode = "join_family"
                        },
                        onLoginExisting = {
                            viewModel.clearAuthError()
                            currentMode = "login_existing"
                        },
                        onReopenSetup = {
                            viewModel.clearAuthError()
                            viewModel.reopenInitialConfig()
                        },
                        onContinueWithGoogle = { launchGoogleAuth() }
                    )
                    "login" -> LoginContent(
                        viewModel = viewModel,
                        unlockMethod = unlockMethod,
                        isEnglish = isEn,
                        isLoading = isAuthLoading,
                        onReset = {
                            viewModel.clearAuthError()
                            currentMode = "select"
                        },
                        onLogout = {
                            viewModel.clearAuthError()
                            viewModel.logout()
                            currentMode = "select"
                        }
                    )
                    "create_family" -> CreateFamilyContent(
                        viewModel = viewModel,
                        initialFamilyName = pendingFamilyName,
                        managementMode = managementMode,
                        isEnglish = isEn,
                        isLoading = isAuthLoading || isGoogleLaunching,
                        onBack = {
                            viewModel.clearAuthError()
                            currentMode = "select"
                        },
                        onSwitchToLogin = {
                            viewModel.clearAuthError()
                            currentMode = "login_existing"
                        },
                        onForgotPassword = { typedEmail ->
                            viewModel.clearAuthError()
                            forgotPrefillEmail = typedEmail
                            forgotEmailAlreadySent = false
                            currentMode = "forgot_password"
                        },
                        onContinueWithGoogle = { customFamName, customAlias ->
                            launchGoogleAuth(customFamilyName = customFamName, customUserAlias = customAlias)
                        }
                    )
                    "join_family" -> JoinFamilyContent(
                        viewModel = viewModel,
                        isEnglish = isEn,
                        isLoading = isAuthLoading || isGoogleLaunching,
                        onBack = {
                            viewModel.clearAuthError()
                            currentMode = "select"
                        },
                        onForgotPassword = { typedEmail ->
                            viewModel.clearAuthError()
                            forgotPrefillEmail = typedEmail
                            forgotEmailAlreadySent = false
                            currentMode = "forgot_password"
                        },
                        onContinueWithGoogle = { code, customAlias ->
                            launchGoogleAuth(joinCode = code, customUserAlias = customAlias)
                        }
                    )
                    "login_existing" -> LoginExistingFamilyContent(
                        viewModel = viewModel,
                        isEnglish = isEn,
                        isLoading = isAuthLoading || isGoogleLaunching,
                        onBack = {
                            viewModel.clearAuthError()
                            currentMode = "select"
                        },
                        onSwitchToRegister = {
                            viewModel.clearAuthError()
                            currentMode = "create_family"
                        },
                        onForgotPassword = { typedEmail ->
                            viewModel.clearAuthError()
                            forgotPrefillEmail = typedEmail
                            forgotEmailAlreadySent = false
                            currentMode = "forgot_password"
                        },
                        onContinueWithGoogle = { launchGoogleAuth() }
                    )
                    "verify_email" -> VerifyEmailContent(
                        email = pendingVerificationEmail,
                        isEnglish = isEn,
                        isLoading = isAuthLoading,
                        onCheckVerified = { viewModel.checkEmailVerified() },
                        onResendEmail = { viewModel.resendVerificationEmail() },
                        onCancel = {
                            viewModel.cancelPendingVerification()
                            currentMode = "select"
                        }
                    )
                    "forgot_password" -> ForgotPasswordContent(
                        viewModel = viewModel,
                        initialEmail = forgotPrefillEmail,
                        initialEmailSent = forgotEmailAlreadySent,
                        isEnglish = isEn,
                        isLoading = isAuthLoading,
                        onBackToLogin = {
                            viewModel.clearAuthError()
                            forgotEmailAlreadySent = false
                            currentMode = "login_existing"
                        }
                    )
                    "choose_unlock" -> ChooseUnlockMethodContent(
                        viewModel = viewModel,
                        isEnglish = isEn,
                        isLoading = isAuthLoading
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectModeContent(
    managementMode: String,
    isEnglish: Boolean,
    isLoading: Boolean,
    onCreateFamily: () -> Unit,
    onJoinFamily: () -> Unit,
    onLoginExisting: () -> Unit,
    onReopenSetup: () -> Unit,
    onContinueWithGoogle: () -> Unit
) {
    val s = LocalFamiStrings.current
    val paper = FamiTheme.paper
    val context = LocalContext.current
    var acceptedLegalGoogle by rememberSaveable { mutableStateOf(false) }
    var attemptedGoogle by remember { mutableStateOf(false) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = s.authWelcomeTitle,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            color = paper.ink
        )
        Text(
            text = s.authWelcomeSubtitle,
            fontSize = 13.5.sp,
            color = paper.inkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
        )

        FeatureHighlightPill(Icons.Outlined.AutoAwesome, s.authFeature1Title, s.authFeature1Sub)
        Spacer(modifier = Modifier.height(8.dp))
        FeatureHighlightPill(Icons.Outlined.PeopleAlt, s.authFeature2Title, s.authFeature2Sub)
        Spacer(modifier = Modifier.height(8.dp))
        FeatureHighlightPill(Icons.Outlined.CurrencyExchange, s.authFeature3Title, s.authFeature3Sub)

        Spacer(modifier = Modifier.height(14.dp))

        LegalConsentRow(
            accepted = acceptedLegalGoogle,
            showError = attemptedGoogle && !acceptedLegalGoogle,
            isEnglish = isEnglish,
            onToggle = { acceptedLegalGoogle = it }
        )

        Spacer(modifier = Modifier.height(10.dp))

        GoogleSignInPaperButton(
            text = s.authGoogleBtn,
            enabled = !isLoading,
            onClick = {
                if (!acceptedLegalGoogle) {
                    attemptedGoogle = true
                    Toast.makeText(
                        context,
                        if (isEnglish) "Please accept Terms and Privacy first"
                        else "Acepta Términos y Privacidad primero",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    onContinueWithGoogle()
                }
            }
        )

        Spacer(modifier = Modifier.height(10.dp))

        Tactile3DButton(
            onClick = onCreateFamily,
            modifier = Modifier.fillMaxWidth(),
            faceColor = FamiCoral,
            lipColor = Lip3DCoral,
            lipHeight = 4.dp,
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(vertical = 13.dp, horizontal = 16.dp)
        ) {
            Icon(Icons.Default.Email, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(s.authEmailBtn, fontSize = 14.5.sp, fontWeight = FontWeight.Black, color = Color.White)
        }

        if (managementMode != "individual") {
            Spacer(modifier = Modifier.height(10.dp))
            Tactile3DButton(
                onClick = onJoinFamily,
                modifier = Modifier.fillMaxWidth(),
                faceColor = paper.stickyMint,
                lipColor = Lip3DMint,
                lipHeight = 3.5.dp,
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(vertical = 12.dp, horizontal = 16.dp)
            ) {
                Icon(Icons.Default.GroupAdd, contentDescription = null, tint = paper.ink, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(s.authJoinCodeBtn, fontSize = 14.sp, color = paper.ink, fontWeight = FontWeight.Black)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onReopenSetup) {
                Text(
                    text = if (isEnglish) "⚙️ Region / Language" else "⚙️ Región / Idioma",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = paper.inkMuted
                )
            }
            TextButton(onClick = onLoginExisting) {
                Text(
                    text = s.authExistingAccountBtn,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (paper.isDark) FamiCoralLight else FamiCoral
                )
            }
        }

        Text(
            text = "somosfami.app • @hola.fami",
            fontSize = 11.sp,
            color = paper.inkMuted,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun FeatureHighlightPill(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val paper = FamiTheme.paper
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = paper.sheet,
        border = BorderStroke(1.2.dp, paper.border.copy(alpha = 0.5f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .background(paper.stickyPeach, CircleShape)
            ) {
                Icon(icon, contentDescription = null, tint = if (paper.isDark) FamiCoralLight else FamiCoral, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = paper.ink)
                Text(subtitle, fontSize = 11.sp, color = paper.inkMuted, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun LoginContent(
    viewModel: FamilyViewModel,
    unlockMethod: String,
    isEnglish: Boolean,
    isLoading: Boolean,
    onReset: () -> Unit,
    onLogout: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val displayAlias = currentUser.takeIf { it.isNotBlank() && !it.contains("@") }
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val activity = remember(context) { context.findFragmentActivity() }
    val biometricAvailable = remember(context) { canAuthenticateBiometric(context) }
    val biometricEnabled = unlockMethod == "biometric" && biometricAvailable
    val s = LocalFamiStrings.current
    val paper = FamiTheme.paper

    LaunchedEffect(biometricEnabled, activity) {
        if (biometricEnabled && activity != null) {
            showBiometricPrompt(activity, isEnglish = isEnglish, onSuccess = {
                viewModel.loginBiometric()
            })
        }
    }

    val submitPin: (String) -> Unit = { candidate ->
        if (candidate.length == 5 && !isLoading) {
            keyboardController?.hide()
            viewModel.loginWithPin(candidate) { ok ->
                if (!ok) pin = ""
            }
        }
    }

    AuthPaperCard {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .background(paper.stickyYellow, CircleShape)
            ) {
                Icon(
                    imageVector = if (biometricEnabled) Icons.Default.Fingerprint else Icons.Default.Lock,
                    contentDescription = null,
                    tint = FamiCoral,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = if (displayAlias != null) {
                    if (isEnglish) "Hi, $displayAlias!" else "¡Hola, $displayAlias!"
                } else s.authUnlockTitle,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                color = paper.ink,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (biometricEnabled) s.authUnlockSubBiometric else s.authUnlockSubPin,
                fontSize = 13.sp,
                color = paper.inkMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                repeat(5) { idx ->
                    val filled = idx < pin.length
                    Surface(
                        modifier = Modifier.size(if (filled) 14.dp else 12.dp),
                        shape = CircleShape,
                        color = if (filled) FamiCoral else paper.sheetCream,
                        border = BorderStroke(1.5.dp, if (filled) FamiCoral else paper.border.copy(alpha = 0.5f))
                    ) {}
                }
            }

            AuthPaperTextField(
                value = pin,
                onValueChange = { raw ->
                    val digits = raw.filter { ch -> ch.isDigit() }.take(5)
                    pin = digits
                    if (digits.length == 5) submitPin(digits)
                },
                label = s.authPinLabel,
                leadingIcon = Icons.Default.VpnKey,
                trailingIcon = {
                    PasswordVisibilityToggle(visible = showPin, isEnglish = isEnglish) { showPin = !showPin }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submitPin(pin) }),
                visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation()
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (biometricEnabled && activity != null) {
                    IconButton(
                        onClick = {
                            showBiometricPrompt(activity, isEnglish = isEnglish, onSuccess = {
                                viewModel.loginBiometric()
                            })
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .background(paper.stickyMint, RoundedCornerShape(14.dp))
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = "Biometric", tint = paper.ink, modifier = Modifier.size(28.dp))
                    }
                }

                Tactile3DButton(
                    onClick = {
                        if (pin.length == 5) submitPin(pin)
                        else Toast.makeText(context, s.authUnlockSubPin, Toast.LENGTH_SHORT).show()
                    },
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f),
                    faceColor = FamiCoral,
                    lipColor = Lip3DCoral,
                    lipHeight = 4.dp,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(vertical = 13.dp)
                ) {
                    Text(s.authEnterBtn, fontSize = 15.sp, fontWeight = FontWeight.Black, color = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onReset) {
                    Text(s.authSwitchMethodBtn, fontSize = 12.sp, color = paper.inkMuted)
                }
                TextButton(onClick = onLogout) {
                    Text(
                        s.settingsLogoutBtn,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (paper.isDark) FamiCoralLight else FamiCoralDeep
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateFamilyContent(
    viewModel: FamilyViewModel,
    initialFamilyName: String,
    managementMode: String,
    isEnglish: Boolean,
    isLoading: Boolean,
    onBack: () -> Unit,
    onSwitchToLogin: () -> Unit,
    onForgotPassword: (String) -> Unit,
    onContinueWithGoogle: (String, String) -> Unit
) {
    val context = LocalContext.current
    val paper = FamiTheme.paper
    val keyboardController = LocalSoftwareKeyboardController.current
    val pendingAlias by viewModel.pendingUserAlias.collectAsStateWithLifecycle()
    var familyNameInput by remember(initialFamilyName) { mutableStateOf(initialFamilyName) }
    var userNameInput by remember(pendingAlias) {
        mutableStateOf(pendingAlias.takeIf { it.isNotBlank() && !it.contains("@") }.orEmpty())
    }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var acceptedLegal by rememberSaveable { mutableStateOf(false) }
    var attemptedSubmit by remember { mutableStateOf(false) }
    var attemptedGoogleSubmit by remember { mutableStateOf(false) }

    val aliasError = attemptedSubmit && !viewModel.isValidAlias(userNameInput)
    val emailError = (attemptedSubmit || email.contains("@")) && email.isNotBlank() && !viewModel.isValidEmailFormat(email)
    val emailMissingError = attemptedSubmit && email.isBlank()
    val passwordError = attemptedSubmit && password.length < 6
    val legalError = (attemptedSubmit || attemptedGoogleSubmit) && !acceptedLegal

    val submitCreate: () -> Unit = {
        attemptedSubmit = true
        val cleanAlias = userNameInput.trim()
        if (!acceptedLegal) {
            Toast.makeText(
                context,
                if (isEnglish) "Please accept Terms and Privacy to continue" else "Acepta los Términos y la Política de Privacidad",
                Toast.LENGTH_SHORT
            ).show()
        } else if (!viewModel.isValidAlias(cleanAlias)) {
            Toast.makeText(
                context,
                if (isEnglish) "Enter an alias (min 2 letters, not an email)" else "Escribe tu Alias (mín. 2 letras, sin correo)",
                Toast.LENGTH_SHORT
            ).show()
        } else if (!viewModel.isValidEmailFormat(email)) {
            Toast.makeText(
                context,
                if (isEnglish) "Enter a valid email address" else "Ingresa un correo electrónico válido",
                Toast.LENGTH_SHORT
            ).show()
        } else if (password.length < 6) {
            Toast.makeText(
                context,
                if (isEnglish) "Password must be at least 6 characters" else "La contraseña debe tener al menos 6 caracteres",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            keyboardController?.hide()
            viewModel.createFamily(
                email = email.trim(),
                pin = "",
                password = password,
                customFamilyName = familyNameInput.trim(),
                customUserName = cleanAlias
            )
        }
    }

    AuthPaperCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isEnglish) "Back" else "Volver", tint = paper.ink)
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column {
                Text(
                    text = when {
                        managementMode == "individual" && isEnglish -> "Create Personal Space"
                        managementMode == "individual" -> "Crea tu Espacio Personal"
                        isEnglish -> "Create Your Fami Home"
                        else -> "Crea tu Hogar Fami"
                    },
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Black,
                    color = paper.ink
                )
                Text(
                    text = when {
                        managementMode == "individual" && isEnglish -> "Private multi-currency cloud notebook"
                        managementMode == "individual" -> "Tu cuenta privada multi-moneda en la nube"
                        isEnglish -> "Shared real-time finances for your household"
                        else -> "Serás el administrador de este hogar"
                    },
                    fontSize = 12.sp,
                    color = paper.inkMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LegalConsentRow(
            accepted = acceptedLegal,
            showError = legalError,
            isEnglish = isEnglish,
            onToggle = { acceptedLegal = it }
        )

        Spacer(modifier = Modifier.height(12.dp))

        GoogleSignInPaperButton(
            text = if (isEnglish) "Quick Sign Up with Google" else "Crear rápido con Google",
            enabled = !isLoading,
            onClick = {
                if (!acceptedLegal) {
                    attemptedGoogleSubmit = true
                    Toast.makeText(
                        context,
                        if (isEnglish) "Please accept Terms and Privacy first" else "Acepta Términos y Privacidad para continuar",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    onContinueWithGoogle(familyNameInput.trim(), userNameInput.trim())
                }
            }
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 12.dp)
        ) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = paper.ruleLine)
            Text(
                text = if (isEnglish) "  or with email  " else "  o con correo  ",
                fontSize = 11.sp,
                color = paper.inkMuted
            )
            HorizontalDivider(modifier = Modifier.weight(1f), color = paper.ruleLine)
        }

        AuthPaperTextField(
            value = userNameInput,
            onValueChange = { userNameInput = it },
            label = if (isEnglish) "Your Name or Alias *" else "Tu Nombre o Alias *",
            placeholder = if (isEnglish) "e.g., Alex, Mom, Sofia..." else "Ej: Carlos, Mamá, Sofía...",
            leadingIcon = Icons.Default.Person,
            isError = aliasError,
            supportingText = if (aliasError) {
                { Text(if (isEnglish) "Min 2 letters (no @)" else "Mín. 2 letras (sin correo)") }
            } else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)
        )

        Spacer(modifier = Modifier.height(8.dp))

        AuthPaperTextField(
            value = email,
            onValueChange = { email = it },
            label = if (isEnglish) "Valid Email Address *" else "Correo Electrónico Válido *",
            placeholder = "name@gmail.com",
            leadingIcon = Icons.Default.Email,
            isError = emailError || emailMissingError,
            supportingText = if (emailError || emailMissingError) {
                { Text(if (isEnglish) "Enter a real email address" else "Ingresa un correo electrónico válido") }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
        )

        Spacer(modifier = Modifier.height(8.dp))

        AuthPaperTextField(
            value = password,
            onValueChange = { password = it },
            label = if (isEnglish) "Password (min 6 chars) *" else "Contraseña (mín. 6 caracteres) *",
            leadingIcon = Icons.Default.Lock,
            isError = passwordError,
            supportingText = {
                if (password.isNotEmpty()) PasswordStrengthBar(password, isEnglish = isEnglish)
                else if (passwordError) Text(if (isEnglish) "Minimum 6 characters" else "Mínimo 6 caracteres")
            },
            trailingIcon = {
                PasswordVisibilityToggle(visible = showPassword, isEnglish = isEnglish) { showPassword = !showPassword }
            },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submitCreate() })
        )

        Spacer(modifier = Modifier.height(14.dp))

        Tactile3DButton(
            onClick = submitCreate,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth(),
            faceColor = FamiCoral,
            lipColor = Lip3DCoral,
            lipHeight = 4.dp,
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(vertical = 13.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                if (isEnglish) "Create Account & Enter" else "Crear Cuenta y Verificar",
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { onForgotPassword(email.trim()) }) {
                Text(
                    if (isEnglish) "Forgot password?" else "¿Olvidaste tu clave?",
                    fontSize = 12.sp,
                    color = if (paper.isDark) FamiCoralLight else FamiCoral
                )
            }
            TextButton(onClick = onSwitchToLogin) {
                Text(
                    if (isEnglish) "Sign In" else "Iniciar Sesión",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (paper.isDark) FamiCoralLight else FamiCoral
                )
            }
        }
    }
}

@Composable
private fun JoinFamilyContent(
    viewModel: FamilyViewModel,
    isEnglish: Boolean,
    isLoading: Boolean,
    onBack: () -> Unit,
    onForgotPassword: (String) -> Unit,
    onContinueWithGoogle: (String, String) -> Unit
) {
    val context = LocalContext.current
    val paper = FamiTheme.paper
    val keyboardController = LocalSoftwareKeyboardController.current
    val pendingAlias by viewModel.pendingUserAlias.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    var name by remember(pendingAlias) {
        mutableStateOf(pendingAlias.takeIf { it.isNotBlank() && !it.contains("@") }.orEmpty())
    }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var acceptedLegal by rememberSaveable { mutableStateOf(false) }
    var attemptedSubmit by remember { mutableStateOf(false) }
    var attemptedGoogleSubmit by remember { mutableStateOf(false) }

    val codeError = attemptedSubmit && code.length < 4
    val nameError = attemptedSubmit && !viewModel.isValidAlias(name)
    val emailError = attemptedSubmit && !viewModel.isValidEmailFormat(email)
    val passError = attemptedSubmit && password.length < 6
    val legalError = (attemptedSubmit || attemptedGoogleSubmit) && !acceptedLegal

    val submitJoin: () -> Unit = {
        attemptedSubmit = true
        val normalizedCode = viewModel.normalizeFamilyCode(code)
        val cleanName = name.trim()
        if (!acceptedLegal) {
            Toast.makeText(
                context,
                if (isEnglish) "Please accept Terms and Privacy first" else "Acepta Términos y Privacidad para continuar",
                Toast.LENGTH_SHORT
            ).show()
        } else if (normalizedCode.length < 4) {
            Toast.makeText(
                context,
                if (isEnglish) "Enter a valid family code (min 4 chars)" else "Ingresa el código familiar (mín. 4 caracteres)",
                Toast.LENGTH_SHORT
            ).show()
        } else if (!viewModel.isValidAlias(cleanName)) {
            Toast.makeText(
                context,
                if (isEnglish) "Enter your alias (no email)" else "Escribe tu nombre o alias (sin correo)",
                Toast.LENGTH_SHORT
            ).show()
        } else if (!viewModel.isValidEmailFormat(email)) {
            Toast.makeText(
                context,
                if (isEnglish) "Enter a valid email address" else "Ingresa un correo electrónico válido",
                Toast.LENGTH_SHORT
            ).show()
        } else if (password.length < 6) {
            Toast.makeText(
                context,
                if (isEnglish) "Password must be at least 6 characters" else "La contraseña debe tener al menos 6 caracteres",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            keyboardController?.hide()
            viewModel.joinFamily(normalizedCode, cleanName, "", email.trim(), password)
        }
    }

    AuthPaperCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isEnglish) "Back" else "Volver", tint = paper.ink)
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column {
                Text(
                    text = if (isEnglish) "Join a Fami Home" else "Unirse a un Hogar Fami",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Black,
                    color = paper.ink
                )
                Text(
                    text = if (isEnglish) "Enter the invite code shared by your family" else "Ingresa el código que te compartió tu familia",
                    fontSize = 12.sp,
                    color = paper.inkMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        AuthPaperTextField(
            value = code,
            onValueChange = { code = viewModel.normalizeFamilyCode(it).take(16) },
            label = if (isEnglish) "Family Code (e.g. A1B2C3D4)" else "Código Familiar (Ej: A1B2C3D4)",
            leadingIcon = Icons.Default.Group,
            isError = codeError,
            supportingText = if (codeError) {
                { Text(if (isEnglish) "Ask your household admin for the 8-character code" else "Pídele el código de 8 caracteres al administrador") }
            } else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Next)
        )

        Spacer(modifier = Modifier.height(10.dp))

        LegalConsentRow(
            accepted = acceptedLegal,
            showError = legalError,
            isEnglish = isEnglish,
            onToggle = { acceptedLegal = it }
        )

        Spacer(modifier = Modifier.height(10.dp))

        GoogleSignInPaperButton(
            text = if (isEnglish) "Join with Google" else "Unirme con Google",
            enabled = !isLoading,
            onClick = {
                val normalizedCode = viewModel.normalizeFamilyCode(code)
                if (!acceptedLegal) {
                    attemptedGoogleSubmit = true
                    Toast.makeText(
                        context,
                        if (isEnglish) "Accept Terms and Privacy to continue" else "Acepta Términos y Privacidad para continuar",
                        Toast.LENGTH_SHORT
                    ).show()
                } else if (normalizedCode.length < 4) {
                    attemptedSubmit = true
                    Toast.makeText(
                        context,
                        if (isEnglish) "Enter the family code above first" else "Primero ingresa el código familiar arriba",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    onContinueWithGoogle(normalizedCode, name.trim())
                }
            }
        )

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = paper.ruleLine)
            Text(if (isEnglish) "  or with email  " else "  o con correo  ", fontSize = 11.sp, color = paper.inkMuted)
            HorizontalDivider(modifier = Modifier.weight(1f), color = paper.ruleLine)
        }

        AuthPaperTextField(
            value = name,
            onValueChange = { name = it },
            label = if (isEnglish) "Your Name or Alias *" else "Tu Nombre o Alias *",
            leadingIcon = Icons.Default.Person,
            isError = nameError,
            supportingText = if (nameError) {
                { Text(if (isEnglish) "Min 2 letters (no email)" else "Mín. 2 letras (sin correo)") }
            } else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)
        )

        Spacer(modifier = Modifier.height(8.dp))

        AuthPaperTextField(
            value = email,
            onValueChange = { email = it },
            label = if (isEnglish) "Valid Email Address *" else "Correo Electrónico Válido *",
            leadingIcon = Icons.Default.Email,
            isError = emailError,
            supportingText = if (emailError) {
                { Text(if (isEnglish) "Enter a valid email address" else "Ingresa un correo electrónico válido") }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
        )

        Spacer(modifier = Modifier.height(8.dp))

        AuthPaperTextField(
            value = password,
            onValueChange = { password = it },
            label = if (isEnglish) "Password (min 6 chars) *" else "Contraseña (mín. 6 caracteres) *",
            leadingIcon = Icons.Default.Lock,
            isError = passError,
            supportingText = if (password.isNotEmpty()) {
                { PasswordStrengthBar(password, isEnglish = isEnglish) }
            } else if (passError) {
                { Text(if (isEnglish) "Minimum 6 characters" else "Mínimo 6 caracteres") }
            } else null,
            trailingIcon = {
                PasswordVisibilityToggle(visible = showPassword, isEnglish = isEnglish) { showPassword = !showPassword }
            },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submitJoin() })
        )

        Spacer(modifier = Modifier.height(14.dp))

        Tactile3DButton(
            onClick = submitJoin,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth(),
            faceColor = FamiCoral,
            lipColor = Lip3DCoral,
            lipHeight = 4.dp,
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(vertical = 13.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                if (isEnglish) "Join Household" else "Unirse al Hogar",
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
        }

        TextButton(
            onClick = { onForgotPassword(email.trim()) },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text(
                if (isEnglish) "Forgot your password? Recover it here" else "¿Olvidaste tu contraseña? Recupérala aquí",
                color = if (paper.isDark) FamiCoralLight else FamiCoral,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun LoginExistingFamilyContent(
    viewModel: FamilyViewModel,
    isEnglish: Boolean,
    isLoading: Boolean,
    onBack: () -> Unit,
    onSwitchToRegister: () -> Unit,
    onForgotPassword: (String) -> Unit,
    onContinueWithGoogle: () -> Unit
) {
    val context = LocalContext.current
    val paper = FamiTheme.paper
    val keyboardController = LocalSoftwareKeyboardController.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var attemptedSubmit by remember { mutableStateOf(false) }

    val emailError = attemptedSubmit && !viewModel.isValidEmailFormat(email)
    val passError = attemptedSubmit && password.length < 6

    val submitLogin: () -> Unit = {
        attemptedSubmit = true
        if (viewModel.isValidEmailFormat(email) && password.length >= 6) {
            keyboardController?.hide()
            viewModel.loginExisting(email.trim(), password, pin = "")
        } else {
            Toast.makeText(
                context,
                if (isEnglish) "Enter a valid email and password (min 6 chars)" else "Ingresa correo válido y contraseña (mín. 6 caracteres)",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    AuthPaperCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isEnglish) "Back" else "Volver", tint = paper.ink)
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column {
                Text(
                    text = if (isEnglish) "Sign In" else "Iniciar Sesión",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    color = paper.ink
                )
                Text(
                    text = if (isEnglish) "Access your account with Google or email" else "Accede con tu cuenta de Google o correo",
                    fontSize = 12.sp,
                    color = paper.inkMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        GoogleSignInPaperButton(
            text = if (isEnglish) "Sign In with Google" else "Iniciar Sesión con Google",
            enabled = !isLoading,
            onClick = onContinueWithGoogle
        )

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = paper.ruleLine)
            Text(if (isEnglish) "  or with email  " else "  o con correo  ", fontSize = 11.sp, color = paper.inkMuted)
            HorizontalDivider(modifier = Modifier.weight(1f), color = paper.ruleLine)
        }

        AuthPaperTextField(
            value = email,
            onValueChange = { email = it },
            label = if (isEnglish) "Email Address" else "Correo Electrónico",
            leadingIcon = Icons.Default.Email,
            isError = emailError,
            supportingText = if (emailError) {
                { Text(if (isEnglish) "Enter a valid email address" else "Ingresa un correo electrónico válido") }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
        )

        Spacer(modifier = Modifier.height(10.dp))

        AuthPaperTextField(
            value = password,
            onValueChange = { password = it },
            label = if (isEnglish) "Password" else "Contraseña",
            leadingIcon = Icons.Default.Lock,
            isError = passError,
            supportingText = if (passError) {
                { Text(if (isEnglish) "Minimum 6 characters" else "Mínimo 6 caracteres") }
            } else null,
            trailingIcon = {
                PasswordVisibilityToggle(visible = showPassword, isEnglish = isEnglish) { showPassword = !showPassword }
            },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submitLogin() })
        )

        Spacer(modifier = Modifier.height(16.dp))

        Tactile3DButton(
            onClick = submitLogin,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth(),
            faceColor = FamiCoral,
            lipColor = Lip3DCoral,
            lipHeight = 4.dp,
            cornerRadius = 14.dp,
            contentPadding = PaddingValues(vertical = 13.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                if (isEnglish) "Enter Fami" else "Entrar a Fami",
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { onForgotPassword(email.trim()) }) {
                Text(
                    if (isEnglish) "Forgot password?" else "¿Olvidaste tu clave?",
                    fontSize = 12.sp,
                    color = if (paper.isDark) FamiCoralLight else FamiCoral
                )
            }
            TextButton(onClick = onSwitchToRegister) {
                Text(
                    if (isEnglish) "Sign Up" else "Registrarse",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (paper.isDark) FamiCoralLight else FamiCoral
                )
            }
        }
    }
}

@Composable
private fun VerifyEmailContent(
    email: String,
    isEnglish: Boolean,
    isLoading: Boolean,
    onCheckVerified: () -> Unit,
    onResendEmail: () -> Unit,
    onCancel: () -> Unit
) {
    val paper = FamiTheme.paper
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resendCooldown by remember { mutableIntStateOf(45) }
    var hasLeftForMailApp by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && hasLeftForMailApp && !isLoading) {
                hasLeftForMailApp = false
                onCheckVerified()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resendCooldown) {
        if (resendCooldown > 0) {
            delay(1000)
            resendCooldown--
        }
    }

    AuthPaperCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .background(paper.stickyYellow, CircleShape)
            ) {
                Icon(Icons.Default.MarkEmailRead, contentDescription = null, tint = FamiCoral, modifier = Modifier.size(34.dp))
            }

            Text(
                text = if (isEnglish) "Verify Your Email" else "Verifica tu Correo",
                fontSize = 21.sp,
                fontWeight = FontWeight.Black,
                color = paper.ink
            )

            Text(
                text = if (isEnglish)
                    "We sent a verification link to:\n$email\n\nOpen it from your inbox (or Spam). When you return to Fami we will verify automatically."
                else
                    "Enviamos un enlace de verificación a:\n$email\n\nÁbrelo en tu bandeja (o Spam). Al volver a Fami verificaremos tu cuenta automáticamente.",
                fontSize = 13.sp,
                color = paper.inkMuted,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp
            )

            Tactile3DButton(
                onClick = {
                    val mailIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_APP_EMAIL)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        hasLeftForMailApp = true
                        context.startActivity(mailIntent)
                    } catch (_: Exception) {
                        hasLeftForMailApp = false
                        Toast.makeText(
                            context,
                            if (isEnglish) "Open your email app and tap the link sent to $email"
                            else "Abre tu app de correo y toca el enlace enviado a $email",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                faceColor = paper.stickyPeach,
                lipColor = Lip3DCoral,
                lipHeight = 3.5.dp,
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Icon(Icons.Default.Email, contentDescription = null, tint = paper.ink, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (isEnglish) "Open Email App" else "Abrir app de correo",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    color = paper.ink
                )
            }

            Tactile3DButton(
                onClick = onCheckVerified,
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
                faceColor = FamiEmerald,
                lipColor = Color(0xFF15803D),
                lipHeight = 4.dp,
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(vertical = 13.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    if (isEnglish) "I Verified My Email" else "Ya verifiqué mi correo",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }

            OutlinedButton(
                onClick = {
                    onResendEmail()
                    resendCooldown = 60
                },
                enabled = resendCooldown == 0 && !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = if (resendCooldown > 0) {
                        if (isEnglish) "Resend email (${resendCooldown}s)" else "Reenviar correo (${resendCooldown}s)"
                    } else {
                        if (isEnglish) "Resend verification email" else "Reenviar correo de verificación"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            TextButton(onClick = onCancel) {
                Text(
                    if (isEnglish) "Change email or go back" else "Cambiar correo o volver",
                    fontSize = 12.sp,
                    color = paper.inkMuted
                )
            }
        }
    }
}

@Composable
private fun ForgotPasswordContent(
    viewModel: FamilyViewModel,
    initialEmail: String,
    initialEmailSent: Boolean,
    isEnglish: Boolean,
    isLoading: Boolean,
    onBackToLogin: () -> Unit
) {
    val paper = FamiTheme.paper
    var email by remember(initialEmail) { mutableStateOf(initialEmail) }
    var emailSent by remember(initialEmailSent) { mutableStateOf(initialEmailSent) }
    var codeOrLinkInput by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var showNewPassword by remember { mutableStateOf(false) }

    AuthPaperCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackToLogin) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isEnglish) "Back" else "Volver", tint = paper.ink)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = if (isEnglish) "Recover Account" else "Recuperar Cuenta",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Black,
                        color = paper.ink
                    )
                    Text(
                        text = if (isEnglish) "We'll send a reset link to your email" else "Te enviaremos un enlace de recuperación",
                        fontSize = 11.5.sp,
                        color = paper.inkMuted
                    )
                }
            }

            if (!emailSent) {
                AuthPaperTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = if (isEnglish) "Your Registered Email" else "Tu Correo Registrado",
                    placeholder = "name@gmail.com",
                    leadingIcon = Icons.Default.Email,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done)
                )

                Tactile3DButton(
                    onClick = { viewModel.sendPasswordReset(email) { emailSent = true } },
                    enabled = !isLoading && email.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    faceColor = FamiCoral,
                    lipColor = Lip3DCoral,
                    lipHeight = 4.dp,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(vertical = 13.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        if (isEnglish) "Send Reset Link" else "Enviar Enlace de Recuperación",
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = paper.stickyMint,
                    border = BorderStroke(1.2.dp, paper.border)
                ) {
                    Text(
                        text = if (isEnglish)
                            "📩 Reset link sent to $email.\n\nReset your password via the link in your email or paste the code (oobCode) below:"
                        else
                            "📩 Enviamos el enlace a $email.\n\nCambia tu clave desde el correo o pega aquí el código (oobCode) del enlace:",
                        fontSize = 12.sp,
                        color = paper.ink,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                AuthPaperTextField(
                    value = codeOrLinkInput,
                    onValueChange = { codeOrLinkInput = it },
                    label = if (isEnglish) "Email code or link (Optional)" else "Código o enlace del correo (Opcional)"
                )

                AuthPaperTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = if (isEnglish) "New password (min 6 chars)" else "Nueva contraseña (mín. 6 caracteres)",
                    trailingIcon = {
                        PasswordVisibilityToggle(visible = showNewPassword, isEnglish = isEnglish) { showNewPassword = !showNewPassword }
                    },
                    visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation()
                )

                if (codeOrLinkInput.isNotBlank()) {
                    Tactile3DButton(
                        onClick = {
                            viewModel.confirmPasswordResetWithCode(codeOrLinkInput, newPassword) { onBackToLogin() }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth(),
                        faceColor = FamiCoral,
                        lipColor = Lip3DCoral,
                        lipHeight = 4.dp,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(vertical = 13.dp)
                    ) {
                        Text(
                            if (isEnglish) "Confirm New Password" else "Confirmar Nueva Contraseña",
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        )
                    }
                }

                OutlinedButton(
                    onClick = onBackToLogin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        if (isEnglish) "Done • Back to Sign In" else "Ya cambié mi clave • Ir a Iniciar Sesión",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun ChooseUnlockMethodContent(
    viewModel: FamilyViewModel,
    isEnglish: Boolean,
    isLoading: Boolean
) {
    val paper = FamiTheme.paper
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val pendingAlias by viewModel.pendingUserAlias.collectAsStateWithLifecycle()
    val initialAlias = remember(currentUser, pendingAlias) {
        pendingAlias.takeIf { it.isNotBlank() && !it.contains("@") }
            ?: currentUser.takeIf { it.isNotBlank() && !it.contains("@") }.orEmpty()
    }
    var aliasInput by remember(initialAlias) { mutableStateOf(initialAlias) }
    val biometricSupported = remember(context) { canAuthenticateBiometric(context) }

    AuthPaperCard {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isEnglish) "🔐 Security Setup (Optional)" else "🔐 Seguridad de Acceso (Opcional)",
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                color = paper.ink,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (isEnglish)
                    "Confirm your alias and choose instant access or biometric lock:"
                else
                    "Confirma tu alias y elige entrar directo o con huella digital:",
                fontSize = 12.5.sp,
                color = paper.inkMuted,
                textAlign = TextAlign.Center
            )

            AuthPaperTextField(
                value = aliasInput,
                onValueChange = { aliasInput = it },
                label = if (isEnglish) "Your Alias in Fami" else "Tu Alias en Fami",
                leadingIcon = Icons.Default.Person,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done)
            )

            Tactile3DButton(
                onClick = {
                    val cleanAlias = aliasInput.trim().ifBlank { initialAlias }
                    viewModel.setUnlockMethodAndEnter("none", customAlias = cleanAlias)
                },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
                faceColor = FamiCoral,
                lipColor = Lip3DCoral,
                lipHeight = 4.dp,
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(vertical = 13.dp)
            ) {
                Text(
                    if (isEnglish) "Enter Fami Directly ⚡" else "Entrar a Fami Directo ⚡",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }

            if (biometricSupported && activity != null) {
                OutlinedButton(
                    onClick = {
                        val cleanAlias = aliasInput.trim().ifBlank { initialAlias }
                        showBiometricPrompt(activity, isEnglish = isEnglish, onSuccess = {
                            viewModel.setUnlockMethodAndEnter("biometric", customAlias = cleanAlias)
                        })
                    },
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, tint = FamiCoral)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (isEnglish) "Enable Biometric Lock" else "Activar Bloqueo con Huella",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

internal tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

internal fun canAuthenticateBiometric(context: Context): Boolean {
    val bm = BiometricManager.from(context)
    val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
        BiometricManager.Authenticators.BIOMETRIC_WEAK
    }
    return bm.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
}

internal fun showBiometricPrompt(activity: FragmentActivity, isEnglish: Boolean = false, onSuccess: () -> Unit) {
    if (!canAuthenticateBiometric(activity)) return

    val executor = ContextCompat.getMainExecutor(activity)
    val biometricPrompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }
        }
    )

    val builder = BiometricPrompt.PromptInfo.Builder()
        .setTitle(if (isEnglish) "Unlock Fami" else "Desbloquear Fami")
        .setSubtitle(if (isEnglish) "Verify your identity to continue" else "Usa tu huella para acceder")

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        builder.setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
    } else {
        builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setNegativeButtonText(if (isEnglish) "Cancel" else "Cancelar")
    }

    runCatching { biometricPrompt.authenticate(builder.build()) }
}
