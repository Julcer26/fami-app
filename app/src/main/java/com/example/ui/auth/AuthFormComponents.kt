package com.example.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.Tactile3DButton
import com.example.ui.theme.*

@Composable
fun OfficialGoogleLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.21f
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        val strokeStyle = Stroke(width = stroke, cap = StrokeCap.Butt)

        drawArc(
            color = Color(0xFFEA4335),
            startAngle = 212f,
            sweepAngle = 108f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = strokeStyle
        )
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 142f,
            sweepAngle = 72f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = strokeStyle
        )
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 40f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = strokeStyle
        )
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -6f,
            sweepAngle = 48f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = strokeStyle
        )
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.50f, size.height * 0.50f),
            end = Offset(size.width - inset * 0.35f, size.height * 0.50f),
            strokeWidth = stroke * 0.95f,
            cap = StrokeCap.Butt
        )
    }
}

@Composable
fun GoogleSignInPaperButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val paper = FamiTheme.paper
    Tactile3DButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        faceColor = paper.sheet,
        lipColor = paper.lipPaper,
        borderColor = paper.border,
        lipHeight = 3.5.dp,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (!enabled) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = FamiCoral
            )
        } else {
            Surface(
                shape = CircleShape,
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.size(26.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(4.dp)
                ) {
                    OfficialGoogleLogo(modifier = Modifier.fillMaxSize())
                }
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Black, color = paper.ink)
    }
}

@Composable
fun AuthPaperCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val paper = FamiTheme.paper
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = paper.sheet,
        border = BorderStroke(1.8.dp, paper.border),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            content = content
        )
    }
}

@Composable
fun AuthPaperTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    modifier: Modifier = Modifier.fillMaxWidth()
) {
    val paper = FamiTheme.paper
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotBlank()) {
            { Text(placeholder, color = paper.inkMuted) }
        } else null,
        leadingIcon = if (leadingIcon != null) {
            { Icon(leadingIcon, contentDescription = null, tint = if (isError) FamiAlertRed else FamiCoral) }
        } else null,
        trailingIcon = trailingIcon,
        isError = isError,
        supportingText = supportingText,
        visualTransformation = visualTransformation,
        singleLine = true,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = FamiCoral,
            unfocusedBorderColor = paper.border.copy(alpha = 0.55f),
            errorBorderColor = FamiAlertRed,
            focusedContainerColor = paper.sheetCream,
            unfocusedContainerColor = paper.sheetCream,
            errorContainerColor = paper.alertBg.copy(alpha = 0.45f),
            focusedTextColor = paper.ink,
            unfocusedTextColor = paper.ink,
            focusedLabelColor = FamiCoral,
            unfocusedLabelColor = paper.inkMuted
        ),
        modifier = modifier
    )
}

@Composable
fun PasswordStrengthBar(password: String, isEnglish: Boolean = false) {
    if (password.isEmpty()) return
    val paper = FamiTheme.paper
    val hasLetter = password.any { it.isLetter() }
    val hasDigit = password.any { it.isDigit() }
    val hasSymbol = password.any { !it.isLetterOrDigit() }
    val score = when {
        password.length < 6 -> 1
        password.length >= 10 && hasLetter && hasDigit && hasSymbol -> 3
        password.length >= 8 && hasLetter && hasDigit -> 3
        else -> 2
    }
    val (label, barColor, progress) = when (score) {
        1 -> Triple(
            if (isEnglish) "Too short (min. 6 characters)" else "Muy corta (mín. 6 caracteres)",
            FamiAlertRed,
            0.33f
        )
        2 -> Triple(
            if (isEnglish) "Fair (add digits to strengthen)" else "Aceptable (añade números para reforzar)",
            FamiGold,
            0.66f
        )
        else -> Triple(
            if (isEnglish) "Strong password ✓" else "Contraseña segura ✓",
            FamiEmerald,
            1f
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(99.dp)),
            color = barColor,
            trackColor = paper.ruleLine
        )
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (score == 1 && paper.isDark) FamiCoralLight else barColor
        )
    }
}

@Composable
fun LegalConsentRow(
    accepted: Boolean,
    showError: Boolean,
    isEnglish: Boolean = false,
    onToggle: (Boolean) -> Unit
) {
    val paper = FamiTheme.paper
    var legalTab by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (showError) paper.alertBg else paper.sheetCream,
            border = BorderStroke(
                width = if (showError) 1.6.dp else 1.2.dp,
                color = if (showError) FamiAlertRed else paper.border.copy(alpha = 0.45f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(!accepted) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = accepted,
                    onCheckedChange = onToggle,
                    colors = CheckboxDefaults.colors(
                        checkedColor = FamiCoral,
                        uncheckedColor = if (showError) FamiAlertRed else paper.inkMuted
                    )
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEnglish)
                            "I accept Fami's Terms of Use and Privacy Policy (0 ad SDKs)."
                        else
                            "Acepto los Términos de Uso y la Política de Privacidad de Fami (0 rastreadores publicitarios).",
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = paper.ink
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Text(
                            text = if (isEnglish) "View Terms" else "Ver Términos",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (paper.isDark) FamiCoralLight else FamiCoral,
                            modifier = Modifier
                                .clickable { legalTab = "terms" }
                                .padding(vertical = 4.dp)
                        )
                        Text(
                            text = "•",
                            fontSize = 11.sp,
                            color = paper.inkMuted,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        Text(
                            text = if (isEnglish) "View Privacy" else "Ver Privacidad",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (paper.isDark) FamiCoralLight else FamiCoral,
                            modifier = Modifier
                                .clickable { legalTab = "privacy" }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
        if (showError) {
            Text(
                text = if (isEnglish)
                    "Please accept the Terms and Privacy Policy to continue."
                else
                    "Debes aceptar los Términos y la Política de Privacidad para continuar.",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (paper.isDark) FamiCoralLight else FamiAlertRed,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp)
            )
        }
    }

    legalTab?.let { tab ->
        com.example.ui.LegalDocumentDialog(
            initialTab = tab,
            onDismiss = { legalTab = null }
        )
    }
}

@Composable
fun PasswordVisibilityToggle(
    visible: Boolean,
    isEnglish: Boolean = false,
    onToggle: () -> Unit
) {
    IconButton(onClick = onToggle) {
        Icon(
            imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            contentDescription = if (visible) {
                if (isEnglish) "Hide" else "Ocultar"
            } else {
                if (isEnglish) "Show" else "Mostrar"
            }
        )
    }
}
