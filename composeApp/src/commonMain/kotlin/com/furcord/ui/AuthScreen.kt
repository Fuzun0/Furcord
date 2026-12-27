package com.furcord.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.auth.AuthResult
import com.furcord.auth.AuthUser
import com.furcord.auth.FirebaseAuth
import kotlinx.coroutines.launch

@Composable
private fun GoogleLetter() {
    Text(
        text = "G",
        color = Color(0xFF4285F4),
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun AuthScreen(onAuthenticated: (AuthUser) -> Unit) {
    val scope   = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var googleLoading by remember { mutableStateOf(false) }
    var googleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var error   by remember { mutableStateOf("") }
    val mobile  = LocalIsMobile.current
    // Android: Google girişi için istemci kimliği/sırrı derlemede yoksa seçenek "kullanılamıyor" gösterilir
    val googleAvailable = !mobile || (com.furcord.platform.PlatformConfig.get("google.clientId") != null &&
        com.furcord.platform.PlatformConfig.get("google.clientSecret") != null)
    var email    by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var registerMode by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier.fillMaxSize()
            .then(if (mobile) Modifier.background(AppColors.BgDeepest).windowInsetsPadding(WindowInsets.safeDrawing) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier  = if (mobile) Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(16.dp)
                            .verticalScroll(androidx.compose.foundation.rememberScrollState())
                        else Modifier.width(380.dp),
            shape     = RoundedCornerShape(16.dp),
            colors    = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            Column(
                modifier            = Modifier.padding(horizontal = if (mobile) 20.dp else 32.dp, vertical = if (mobile) 28.dp else 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FurcordLogoIcon(size = 64.dp)
                Text(
                    text       = "Furcord'a Hoş Geldin",
                    style      = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color      = MaterialTheme.colorScheme.onSurface,
                    textAlign  = TextAlign.Center,
                )
                Text(
                    text      = if (mobile) "Devam etmek için giriş yap." else "Devam etmek için Google hesabınla giriş yap.",
                    style     = MaterialTheme.typography.bodyMedium,
                    color     = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(8.dp))

                if (mobile) {
                    OutlinedTextField(
                        value = email, onValueChange = { email = it },
                        label = { Text("E-posta") }, singleLine = true, enabled = !loading,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Email,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text("Şifre") }, singleLine = true, enabled = !loading,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            if (loading) return@Button
                            if (email.isBlank() || password.isBlank()) { error = "E-posta ve şifre gerekli."; return@Button }
                            error = ""; loading = true
                            scope.launch {
                                val r = if (registerMode) FirebaseAuth.register(email.trim(), password)
                                        else FirebaseAuth.signIn(email.trim(), password)
                                loading = false
                                when (r) {
                                    is AuthResult.Success -> onAuthenticated(r.user)
                                    is AuthResult.Failure -> error = r.message
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text(if (registerMode) "Kayıt Ol" else "Giriş Yap", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { registerMode = !registerMode; error = "" }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (registerMode) "Zaten hesabın var mı? Giriş yap" else "Hesabın yok mu? Kayıt ol", fontSize = 14.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HorizontalDivider(Modifier.weight(1f))
                        Text("veya", fontSize = 13.sp, color = MaterialTheme.colorScheme.outline)
                        HorizontalDivider(Modifier.weight(1f))
                    }
                }

                OutlinedButton(
                    onClick  = {
                        if (!loading && googleAvailable) {
                            error = ""
                            loading = true
                            googleLoading = true
                            googleJob = scope.launch {
                                try {
                                    val result = FirebaseAuth.signInWithGoogle()
                                    when (result) {
                                        is AuthResult.Success -> onAuthenticated(result.user)
                                        is AuthResult.Failure -> error = result.message
                                    }
                                } finally {
                                    loading = false
                                    googleLoading = false
                                    googleJob = null
                                }
                            }
                        }
                    },
                    enabled  = !loading && googleAvailable,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape    = RoundedCornerShape(10.dp),
                    colors   = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    if (googleLoading) {
                        CircularProgressIndicator(
                            modifier    = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Tarayıcıda giriş yapılıyor…")
                    } else {
                        GoogleLetter()
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text       = if (googleAvailable) "Google ile Giriş Yap" else "Google ile giriş bu derlemede kullanılamıyor",
                            fontWeight = FontWeight.SemiBold,
                            fontSize   = if (googleAvailable) 15.sp else 13.sp,
                            textAlign  = TextAlign.Center,
                        )
                    }
                }
                if (googleLoading) {
                    TextButton(
                        onClick = {
                            googleJob?.cancel()
                            googleJob = null
                            googleLoading = false
                            loading = false
                        },
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text("İptal", fontSize = 13.sp)
                    }
                }
                if (!googleAvailable) {
                    Text(
                        "Bu APK Google OAuth bilgileri olmadan derlendi; e-posta ve şifre ile giriş yapabilirsin.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.Center,
                    )
                }

                AnimatedVisibility(
                    visible = error.isNotEmpty(),
                    enter   = fadeIn(),
                    exit    = fadeOut(),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape    = RoundedCornerShape(8.dp),
                        color    = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text      = error,
                            color     = MaterialTheme.colorScheme.onErrorContainer,
                            style     = MaterialTheme.typography.bodySmall,
                            modifier  = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Text(
                    text      = "Giriş yaparak kullanım koşullarını kabul etmiş olursunuz.",
                    style     = MaterialTheme.typography.labelSmall,
                    color     = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}