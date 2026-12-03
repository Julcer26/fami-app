package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.analytics.FamiUsageTracker
import com.example.api.BcvExchangeRateService
import com.example.currency.CountryCurrencyConfig
import com.example.currency.CountryInfo
import com.example.currency.LanguageOption
import com.example.database.Wallet
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    initialCountryCode: String = "VE",
    initialPrimaryCurrency: String = "",
    initialSecondaryCurrency: String = "USD",
    initialLanguage: String = CountryCurrencyConfig.detectSystemLanguageCode(),
    initialFamilyRole: String = "",
    initialManagementMode: String = "familiar",
    initialFamilyAction: String = "create",
    initialFamilyName: String = "",
    initialUserAlias: String = "",
    initialAvatarId: String = "woman_1",
    onLoginExisting: () -> Unit = {},
    onComplete: (
        selectedCountry: CountryInfo,
        primaryCurrency: String,
        secondaryCurrency: String,
        languageCode: String,
        familyRole: String,
        managementMode: String,
        familyAction: String,
        familyName: String,
        avatarId: String,
        monthlyIncome: Double,
        monthlyIncomeCurrency: String,
        initialWallets: List<Wallet>,
        userAlias: String
    ) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val paper = FamiTheme.paper

    var selectedLanguage by remember {
        mutableStateOf(if (initialLanguage.trim().lowercase().startsWith("en")) "en" else "es")
    }
    val initialLocaleCountry = remember {
        Locale.getDefault().country.takeIf { it.length == 2 }?.uppercase()
    }
    var selectedCountry by remember {
        val codeToUse = initialCountryCode.takeIf { it.isNotBlank() }
            ?: initialLocaleCountry
            ?: "VE"
        mutableStateOf(CountryCurrencyConfig.getCountryByCode(codeToUse))
    }
    var userManuallyPickedCountry by remember { mutableStateOf(false) }
    var selectedPrimaryCurrency by remember {
        mutableStateOf(initialPrimaryCurrency.ifBlank { selectedCountry.localCurrency })
    }
    var selectedSecondaryCurrency by remember {
        mutableStateOf(
            if (initialSecondaryCurrency.equals(selectedPrimaryCurrency, ignoreCase = true)) {
                if (selectedPrimaryCurrency == "USD") "EUR" else "USD"
            } else {
                initialSecondaryCurrency.ifBlank { "USD" }
            }
        )
    }

    var managementMode by remember { mutableStateOf(initialManagementMode.ifBlank { "familiar" }) }
    var familyAction by remember { mutableStateOf(initialFamilyAction.ifBlank { "create" }) }
    var familyNameInput by remember { mutableStateOf(initialFamilyName) }
    var userAliasInput by remember { mutableStateOf(initialUserAlias) }
    var selectedRole by remember { mutableStateOf(initialFamilyRole.ifBlank { "Administrador" }) }

    var showCountryDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showPrimaryCurrencyDialog by remember { mutableStateOf(false) }
    var showSecondaryCurrencyDialog by remember { mutableStateOf(false) }

    val syncCurrencies: (String, String) -> Unit = { rawPrimary, rawSecondary ->
        val cleanPrimary = CountryCurrencyConfig.normalizeCurrencyCode(rawPrimary)
        val resolvedSecondary = when {
            rawSecondary.equals("NONE", ignoreCase = true) -> "NONE"
            rawSecondary.equals(cleanPrimary, ignoreCase = true) ->
                if (cleanPrimary == "USD") "EUR" else "USD"
            else -> CountryCurrencyConfig.normalizeCurrencyCode(rawSecondary)
        }
        selectedPrimaryCurrency = cleanPrimary
        selectedSecondaryCurrency = resolvedSecondary
    }

    // Track onboarding funnel + non-blocking IP refinement only if locale didn't match cleanly
    LaunchedEffect(Unit) {
        FamiUsageTracker.track(context, FamiUsageTracker.FEATURE_ONBOARDING_STARTED)
        val detectedCode = initialLocaleCountry
            ?.takeIf { code -> CountryCurrencyConfig.SUPPORTED_COUNTRIES.any { it.code.equals(code, ignoreCase = true) } }
            ?: BcvExchangeRateService.detectCountryCodeByIp()
        if (!userManuallyPickedCountry && !detectedCode.isNullOrBlank()) {
            val found = CountryCurrencyConfig.SUPPORTED_COUNTRIES.find {
                it.code.equals(detectedCode, ignoreCase = true)
            }
            if (found != null) {
                selectedCountry = found
                syncCurrencies(found.localCurrency, selectedSecondaryCurrency)
            }
        }
    }

    val strings = remember(selectedLanguage) { FamiStrings.get(selectedLanguage) }
    val isEn = selectedLanguage.lowercase().startsWith("en")
    val accentCoralText = if (paper.isDark) FamiCoralLight else FamiCoralDeep
    val totalPages = 2
    val pagerState = rememberPagerState(pageCount = { totalPages })
    val finalRole = when {
        managementMode == "individual" -> "Administrador"
        familyAction == "join" -> if (selectedRole == "Administrador") "Miembro familiar" else selectedRole
        else -> selectedRole.ifBlank { "Administrador" }
    }

    val finishOnboarding: () -> Unit = {
        FamiUsageTracker.track(context, FamiUsageTracker.FEATURE_ONBOARDING_COMPLETED)
        val defaultWallet = Wallet(
            id = UUID.randomUUID().toString().take(8),
            name = if (isEn) "Main Wallet" else "Billetera Principal",
            currency = selectedPrimaryCurrency,
            balance = 0.0,
            isLocal = true
        )
        onComplete(
            selectedCountry,
            selectedPrimaryCurrency,
            selectedSecondaryCurrency,
            selectedLanguage,
            finalRole,
            managementMode,
            if (managementMode == "individual") "create" else familyAction,
            familyNameInput.trim(),
            initialAvatarId.ifBlank { "woman_1" },
            0.0,
            selectedPrimaryCurrency,
            listOf(defaultWallet),
            userAliasInput.trim()
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(paper.deskBg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Cabecera con Logo Oficial + Progreso (2 pasos) + Omitir
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(
                            id = if (paper.isDark) R.drawable.ic_fami_logo_white else R.drawable.ic_fami_logo_wide
                        ),
                        contentDescription = "Fami",
                        modifier = Modifier.height(26.dp),
                        contentScale = ContentScale.FillHeight
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = paper.stickyYellow,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.2.dp, paper.border)
                    ) {
                        Text(
                            text = if (isEn) "STEP ${pagerState.currentPage + 1}/$totalPages" else "PASO ${pagerState.currentPage + 1}/$totalPages",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = paper.ink,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (pagerState.currentPage == 0) {
                    Tactile3DButton(
                        onClick = finishOnboarding,
                        faceColor = paper.sheet,
                        lipColor = paper.lipPaper,
                        lipHeight = 3.dp,
                        cornerRadius = 10.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(strings.skipBtn, color = paper.ink, fontSize = 12.sp, fontWeight = FontWeight.Black)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                NotebookPaperSheet(
                    modifier = Modifier.fillMaxSize(),
                    paperColor = paper.sheet,
                    showSpiralTop = true,
                    showRuledLines = false,
                    showMarginLine = true,
                    cornerRadius = 18.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 26.dp, end = 16.dp, top = 8.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        when (page) {
                            // ==============================================================
                            // PASO 1: BIENVENIDA RÁPIDA + IDIOMA (ES/EN) + PAÍS & MONEDAS
                            // ==============================================================
                            0 -> {
                                Surface(
                                    color = paper.stickyPeach,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.2.dp, paper.border)
                                ) {
                                    Text(
                                        text = if (isEn) "✨ STEP 1 • READY IN SECONDS" else "✨ PASO 1 • LISTO EN SEGUNDOS",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        color = accentCoralText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(86.dp)
                                            .clip(CircleShape)
                                            .background(paper.stickyYellow.copy(alpha = 0.45f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.fami_onboarding_1),
                                            contentDescription = "Fami",
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(4.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isEn) "Hi! I'm Fami 🐾" else "¡Hola! Soy Fami 🐾",
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Black,
                                            color = paper.ink
                                        )
                                        Text(
                                            text = if (isEn)
                                                "Log expenses in 1 tap by voice or receipt photo, synced in your currency."
                                            else
                                                "Anota gastos en 1 toque por voz o foto de factura, adaptado a tu moneda.",
                                            fontSize = 12.sp,
                                            color = paper.inkMuted,
                                            fontWeight = FontWeight.SemiBold,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }

                                Tactile3DButton(
                                    onClick = onLoginExisting,
                                    modifier = Modifier.fillMaxWidth(),
                                    faceColor = paper.stickyYellow,
                                    lipColor = Lip3DGold,
                                    lipHeight = 3.dp,
                                    cornerRadius = 12.dp,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                                ) {
                                    Text(
                                        text = if (isEn) "🔑 Already have an account? Sign In"
                                        else "🔑 ¿Ya tienes cuenta? Iniciar Sesión",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Black,
                                        color = paper.ink
                                    )
                                }

                                val langOption = remember(selectedLanguage) {
                                    CountryCurrencyConfig.getLanguageOption(selectedLanguage)
                                }
                                NotebookDropdownField(
                                    label = "🗣️ ${strings.languageLabel}",
                                    value = "${langOption.flag} ${langOption.nativeName}",
                                    subtitle = if (isEn) "English or Español (100% translated)"
                                    else "Español o English (100% traducido)",
                                    onClick = { showLanguageDialog = true }
                                )

                                NotebookDropdownField(
                                    label = "🌍 ${strings.countryLabel}",
                                    value = "${selectedCountry.flag} ${selectedCountry.name} (${selectedCountry.code})",
                                    subtitle = "${selectedCountry.rateProvider} • ${CountryCurrencyConfig.SUPPORTED_COUNTRIES.size} ${if (isEn) "countries" else "países"}",
                                    onClick = { showCountryDialog = true }
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        val primSym = CountryCurrencyConfig.getCurrencySymbol(selectedPrimaryCurrency)
                                        NotebookDropdownField(
                                            label = if (isEn) "💵 Local Currency" else "💵 Moneda Local",
                                            value = "$selectedPrimaryCurrency ($primSym)",
                                            subtitle = if (isEn) "Tap to change" else "Toca para cambiar",
                                            onClick = { showPrimaryCurrencyDialog = true }
                                        )
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        val secVal = if (selectedSecondaryCurrency == "NONE") {
                                            if (isEn) "🚫 None" else "🚫 Ninguna"
                                        } else {
                                            "$selectedSecondaryCurrency (${CountryCurrencyConfig.getCurrencySymbol(selectedSecondaryCurrency)})"
                                        }
                                        NotebookDropdownField(
                                            label = if (isEn) "⇄ Extra Currency" else "⇄ Moneda Extra",
                                            value = secVal,
                                            subtitle = if (isEn) "Live conversion" else "Conversión en vivo",
                                            onClick = { showSecondaryCurrencyDialog = true }
                                        )
                                    }
                                }

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(
                                        "USD" to "🇺🇸 USD ($)",
                                        "EUR" to "🇪🇺 EUR (€)",
                                        "USDT" to "🪙 USDT",
                                        "NONE" to (if (isEn) "🚫 Local Only" else "🚫 Solo Local")
                                    ).forEach { (code, label) ->
                                        val isSameAsPrimary = code != "NONE" && code.equals(selectedPrimaryCurrency, ignoreCase = true)
                                        if (!isSameAsPrimary) {
                                            val active = selectedSecondaryCurrency.equals(code, ignoreCase = true)
                                            Tactile3DButton(
                                                onClick = { syncCurrencies(selectedPrimaryCurrency, code) },
                                                faceColor = if (active) FamiCoral else paper.sheetCream,
                                                lipColor = if (active) Lip3DCoral else paper.lipPaper,
                                                lipHeight = 2.5.dp,
                                                cornerRadius = 10.dp,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Black,
                                                    color = if (active) Color.White else paper.ink
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // ==============================================================
                            // PASO 2: ESPACIO PERSONAL O FAMILIAR + ALIAS Y ARRANQUE DIRECTO
                            // ==============================================================
                            1 -> {
                                Surface(
                                    color = paper.stickyMint,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.2.dp, paper.border)
                                ) {
                                    Text(
                                        text = if (isEn) "🏡 STEP 2 • YOUR SPACE" else "🏡 PASO 2 • TU ESPACIO",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        color = paper.ink,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }

                                Text(
                                    text = if (isEn) "How will you use Fami?" else "¿Cómo usarás Fami?",
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Black,
                                    color = paper.ink
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val isFam = managementMode == "familiar"
                                    Tactile3DButton(
                                        onClick = { managementMode = "familiar" },
                                        modifier = Modifier.weight(1f),
                                        faceColor = if (isFam) FamiCoral else paper.sheetCream,
                                        lipColor = if (isFam) Lip3DCoral else paper.lipPaper,
                                        lipHeight = 3.5.dp,
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                if (isEn) "👨‍👩‍👧‍👦 Family" else "👨‍👩‍👧‍👦 Familiar",
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Black,
                                                color = if (isFam) Color.White else paper.ink
                                            )
                                            Text(
                                                if (isEn) "Shared home" else "Compartido en casa",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isFam) Color.White.copy(alpha = 0.9f) else paper.inkMuted
                                            )
                                        }
                                    }

                                    val isInd = managementMode == "individual"
                                    Tactile3DButton(
                                        onClick = {
                                            managementMode = "individual"
                                            familyAction = "create"
                                            selectedRole = "Administrador"
                                        },
                                        modifier = Modifier.weight(1f),
                                        faceColor = if (isInd) (if (paper.isDark) Color(0xFF33333D) else FamiMidnight) else paper.sheetCream,
                                        lipColor = if (isInd) paper.lipNavy else paper.lipPaper,
                                        lipHeight = 3.5.dp,
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                if (isEn) "👤 Personal" else "👤 Individual",
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Black,
                                                color = if (isInd) Color.White else paper.ink
                                            )
                                            Text(
                                                if (isEn) "Just my finances" else "Solo mis finanzas",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isInd) Color.White.copy(alpha = 0.9f) else paper.inkMuted
                                            )
                                        }
                                    }
                                }

                                if (managementMode == "familiar") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val isCreate = familyAction == "create"
                                        Tactile3DButton(
                                            onClick = {
                                                familyAction = "create"
                                                selectedRole = "Administrador"
                                            },
                                            modifier = Modifier.weight(1f),
                                            faceColor = if (isCreate) paper.stickyMint else paper.sheetCream,
                                            lipColor = if (isCreate) Lip3DMint else paper.lipPaper,
                                            lipHeight = 3.dp,
                                            cornerRadius = 10.dp,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                if (isEn) "✨ Create Home" else "✨ Crear Hogar",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Black,
                                                color = paper.ink
                                            )
                                        }

                                        val isJoin = familyAction == "join"
                                        Tactile3DButton(
                                            onClick = {
                                                familyAction = "join"
                                                if (selectedRole == "Administrador") selectedRole = "Miembro familiar"
                                            },
                                            modifier = Modifier.weight(1f),
                                            faceColor = if (isJoin) paper.stickyPeach else paper.sheetCream,
                                            lipColor = if (isJoin) Lip3DCoral else paper.lipPaper,
                                            lipHeight = 3.dp,
                                            cornerRadius = 10.dp,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                if (isEn) "🔑 Join with Code" else "🔑 Unirme con Código",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Black,
                                                color = paper.ink
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = userAliasInput,
                                    onValueChange = { userAliasInput = it },
                                    label = {
                                        Text(
                                            if (isEn) "Your Name or Alias" else "Tu Nombre o Alias",
                                            fontSize = 12.sp
                                        )
                                    },
                                    placeholder = {
                                        Text(
                                            if (isEn) "e.g., Alex, Mom, Sofia..." else "Ej: Carlos, Mamá, Sofía...",
                                            fontSize = 12.sp,
                                            color = paper.inkMuted
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = FamiCoral,
                                        unfocusedBorderColor = paper.border.copy(alpha = 0.5f),
                                        focusedContainerColor = paper.sheetCream,
                                        unfocusedContainerColor = paper.sheetCream,
                                        focusedTextColor = paper.ink,
                                        unfocusedTextColor = paper.ink
                                    )
                                )

                                if (managementMode == "individual" || familyAction == "create") {
                                    OutlinedTextField(
                                        value = familyNameInput,
                                        onValueChange = { familyNameInput = it },
                                        label = {
                                            Text(
                                                if (managementMode == "individual") {
                                                    if (isEn) "Space Name (Optional)" else "Nombre de tu Espacio (Opcional)"
                                                } else {
                                                    if (isEn) "Home / Family Name (Optional)" else "Nombre de la Familia (Opcional)"
                                                },
                                                fontSize = 12.sp
                                            )
                                        },
                                        placeholder = {
                                            Text(
                                                if (managementMode == "individual") {
                                                    if (isEn) "e.g., My Finances" else "Ej: Mis Finanzas"
                                                } else {
                                                    if (isEn) "e.g., Garcia Family" else "Ej: Familia Pérez"
                                                },
                                                fontSize = 12.sp,
                                                color = paper.inkMuted
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = FamiCoral,
                                            unfocusedBorderColor = paper.border.copy(alpha = 0.5f),
                                            focusedContainerColor = paper.sheetCream,
                                            unfocusedContainerColor = paper.sheetCream,
                                            focusedTextColor = paper.ink,
                                            unfocusedTextColor = paper.ink
                                        )
                                    )
                                }

                                StickyNoteSheet(
                                    modifier = Modifier.fillMaxWidth(),
                                    noteColor = paper.stickyYellow
                                ) {
                                    RuledNotebookText(
                                        text = if (isEn)
                                            "We'll auto-create your main wallet in $selectedPrimaryCurrency. You can add extra banks, monthly budget, avatar & optional PIN lock anytime in Settings."
                                        else
                                            "Crearemos tu billetera principal en $selectedPrimaryCurrency automáticamente. Podrás añadir bancos, presupuesto, avatar y PIN opcional luego en Ajustes.",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = paper.ink,
                                        lineHeight = 20.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Indicador de Páginas (2 puntos)
            Row(
                modifier = Modifier.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                repeat(totalPages) { index ->
                    val isSelected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .height(10.dp)
                            .width(if (isSelected) 28.dp else 10.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) FamiCoral else paper.sheet)
                            .border(1.5.dp, paper.border, CircleShape)
                            .clickable {
                                coroutineScope.launch { pagerState.animateScrollToPage(index) }
                            }
                    )
                }
            }

            // Botones inferiores 3D
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pagerState.currentPage > 0) {
                    Tactile3DButton(
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            }
                        },
                        faceColor = paper.sheet,
                        lipColor = paper.lipPaper,
                        lipHeight = 5.dp,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(vertical = 14.dp, horizontal = 16.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (isEn) "Back" else "Anterior",
                            tint = paper.ink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Tactile3DButton(
                    onClick = {
                        if (pagerState.currentPage < totalPages - 1) {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        } else {
                            finishOnboarding()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    faceColor = FamiCoral,
                    lipColor = Lip3DCoral,
                    lipHeight = 5.dp,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp)
                ) {
                    val btnLabel = if (pagerState.currentPage == totalPages - 1) strings.openNotebook else strings.nextSheet
                    Text(
                        text = btnLabel,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = if (pagerState.currentPage == totalPages - 1) Icons.Default.Check else Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (showCountryDialog) {
            GooglePlayCountryPickerDialog(
                selectedCountryCode = selectedCountry.code,
                searchHint = strings.countrySearchHint,
                isEnglish = isEn,
                onDismiss = { showCountryDialog = false },
                onSelectCountry = { country ->
                    userManuallyPickedCountry = true
                    selectedCountry = country
                    syncCurrencies(country.localCurrency, selectedSecondaryCurrency)
                    showCountryDialog = false
                }
            )
        }

        if (showLanguageDialog) {
            LanguagePickerDialog(
                selectedLanguageCode = selectedLanguage,
                isEnglish = isEn,
                onDismiss = { showLanguageDialog = false },
                onSelectLanguage = { lang ->
                    selectedLanguage = lang.code
                    showLanguageDialog = false
                }
            )
        }

        if (showPrimaryCurrencyDialog) {
            CurrencyPickerDialog(
                title = "💵 ${strings.primaryCurrencyLabel}",
                selectedCurrencyCode = selectedPrimaryCurrency,
                allowNone = false,
                noneLabel = strings.hideSecondaryOption,
                isEnglish = isEn,
                onDismiss = { showPrimaryCurrencyDialog = false },
                onSelectCurrency = { code ->
                    syncCurrencies(code, selectedSecondaryCurrency)
                    showPrimaryCurrencyDialog = false
                }
            )
        }

        if (showSecondaryCurrencyDialog) {
            CurrencyPickerDialog(
                title = "⇄ ${strings.secondaryCurrencyLabel}",
                selectedCurrencyCode = selectedSecondaryCurrency,
                allowNone = true,
                noneLabel = strings.hideSecondaryOption,
                isEnglish = isEn,
                onDismiss = { showSecondaryCurrencyDialog = false },
                onSelectCurrency = { code ->
                    syncCurrencies(selectedPrimaryCurrency, code)
                    showSecondaryCurrencyDialog = false
                }
            )
        }
    }
}

@Composable
fun NotebookDropdownField(
    label: String,
    value: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val paper = FamiTheme.paper
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
            color = paper.ink
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(paper.sheetCream)
                .border(1.6.dp, paper.border, RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = value,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = paper.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = paper.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = FamiCoral,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun GooglePlayCountryPickerDialog(
    selectedCountryCode: String,
    searchHint: String = "Buscar país o moneda...",
    isEnglish: Boolean = false,
    onDismiss: () -> Unit,
    onSelectCountry: (CountryInfo) -> Unit
) {
    val paper = FamiTheme.paper
    var query by remember { mutableStateOf("") }
    val filteredCountries = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) CountryCurrencyConfig.SUPPORTED_COUNTRIES
        else CountryCurrencyConfig.SUPPORTED_COUNTRIES.filter {
            it.name.lowercase().contains(q) ||
                it.code.lowercase().contains(q) ||
                it.localCurrency.lowercase().contains(q)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        NotebookPaperSheet(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f),
            paperColor = paper.sheet,
            showSpiralTop = true,
            showRuledLines = false,
            showMarginLine = false
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEnglish) "🌍 Google Play Countries (${CountryCurrencyConfig.SUPPORTED_COUNTRIES.size})"
                        else "🌍 Países de Google Play (${CountryCurrencyConfig.SUPPORTED_COUNTRIES.size})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        color = paper.ink
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = if (isEnglish) "Close" else "Cerrar", tint = paper.ink)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = FamiCoral) },
                    placeholder = { Text(searchHint, fontSize = 12.sp, color = paper.inkMuted) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FamiCoral,
                        unfocusedBorderColor = paper.border,
                        focusedContainerColor = paper.sheetCream,
                        unfocusedContainerColor = paper.sheetCream,
                        focusedTextColor = paper.ink,
                        unfocusedTextColor = paper.ink
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredCountries, key = { it.code }) { country ->
                        val isChosen = country.code.equals(selectedCountryCode, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isChosen) paper.stickyPeach else paper.sheetCream)
                                .border(
                                    width = if (isChosen) 2.dp else 1.2.dp,
                                    color = if (isChosen) FamiCoral else paper.border.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectCountry(country) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(country.flag, fontSize = 20.sp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "${country.name} (${country.code})",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = paper.ink
                                    )
                                    Text(
                                        text = "${country.localCurrency} (${country.symbol}) • ${country.rateProvider}",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = paper.inkMuted
                                    )
                                }
                            }
                            if (isChosen) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = FamiCoral, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LanguagePickerDialog(
    selectedLanguageCode: String,
    isEnglish: Boolean = false,
    onDismiss: () -> Unit,
    onSelectLanguage: (LanguageOption) -> Unit
) {
    val paper = FamiTheme.paper
    Dialog(onDismissRequest = onDismiss) {
        NotebookPaperSheet(
            modifier = Modifier.fillMaxWidth(),
            paperColor = paper.sheet,
            showSpiralTop = true,
            showRuledLines = false,
            showMarginLine = false
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEnglish) "🗣️ Select Language" else "🗣️ Selecciona el Idioma",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        color = paper.ink
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = if (isEnglish) "Close" else "Cerrar", tint = paper.ink)
                    }
                }

                CountryCurrencyConfig.SUPPORTED_LANGUAGES.forEach { lang ->
                    val isChosen = lang.code.equals(selectedLanguageCode, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isChosen) paper.stickyPeach else paper.sheetCream)
                            .border(
                                width = if (isChosen) 2.dp else 1.2.dp,
                                color = if (isChosen) FamiCoral else paper.border.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectLanguage(lang) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(lang.flag, fontSize = 20.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(lang.nativeName, fontSize = 13.5.sp, fontWeight = FontWeight.Black, color = paper.ink)
                                Text(lang.name, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = paper.inkMuted)
                            }
                        }
                        if (isChosen) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = FamiCoral, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CurrencyPickerDialog(
    title: String,
    selectedCurrencyCode: String,
    allowNone: Boolean,
    noneLabel: String,
    isEnglish: Boolean = false,
    onDismiss: () -> Unit,
    onSelectCurrency: (String) -> Unit
) {
    val paper = FamiTheme.paper
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) CountryCurrencyConfig.AVAILABLE_CURRENCIES
        else CountryCurrencyConfig.AVAILABLE_CURRENCIES.filter {
            it.code.lowercase().contains(q) || it.name.lowercase().contains(q)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        NotebookPaperSheet(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f),
            paperColor = paper.sheet,
            showSpiralTop = true,
            showRuledLines = false,
            showMarginLine = false
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Black, color = paper.ink)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = if (isEnglish) "Close" else "Cerrar", tint = paper.ink)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = FamiCoral) },
                    placeholder = {
                        Text(
                            if (isEnglish) "Search currency (USD, EUR, USDT, VES...)" else "Buscar moneda (USD, EUR, USDT, VES...)",
                            fontSize = 12.sp,
                            color = paper.inkMuted
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FamiCoral,
                        unfocusedBorderColor = paper.border,
                        focusedContainerColor = paper.sheetCream,
                        unfocusedContainerColor = paper.sheetCream,
                        focusedTextColor = paper.ink,
                        unfocusedTextColor = paper.ink
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (allowNone) {
                        item(key = "NONE") {
                            val isChosen = selectedCurrencyCode == "NONE"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isChosen) paper.stickyYellow else paper.stickyPeach)
                                    .border(
                                        width = if (isChosen) 2.dp else 1.4.dp,
                                        color = if (isChosen) FamiCoral else paper.border,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectCurrency("NONE") }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "🚫 $noneLabel",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = paper.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isChosen) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = FamiCoral, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    items(filtered, key = { it.code }) { curr ->
                        val isChosen = curr.code.equals(selectedCurrencyCode, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isChosen) paper.stickyMint else paper.sheetCream)
                                .border(
                                    width = if (isChosen) 2.dp else 1.2.dp,
                                    color = if (isChosen) FamiCoral else paper.border.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectCurrency(curr.code) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${curr.code} (${curr.symbol})",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                    color = paper.ink
                                )
                                Text(
                                    text = curr.name,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = paper.inkMuted
                                )
                            }
                            if (isChosen) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = FamiCoral, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
