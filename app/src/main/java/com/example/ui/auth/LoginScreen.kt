package com.example.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.BrandLogoAvatar
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel

private enum class AuthMode { LOGIN, REGISTER, RECOVER }

@Composable
fun LoginScreen(viewModel: MainViewModel) {
    val hasAccounts by viewModel.hasAccounts.collectAsState()
    var mode by remember { mutableStateOf(AuthMode.LOGIN) }
    var autoSwitchedForFreshInstall by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var fullName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var recoveryPin by remember { mutableStateOf("") }

    val authError by viewModel.authError.collectAsState()
    val banner by viewModel.statusBanner.collectAsState()

    LaunchedEffect(hasAccounts) {
        if (hasAccounts == false && !autoSwitchedForFreshInstall) {
            mode = AuthMode.REGISTER
            autoSwitchedForFreshInstall = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(BrandNavy, BrandBlueDark, CanvasLight, CanvasLight)
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp),
            shape = RoundedCornerShape(24.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
            colors = CardDefaults.cardColors(containerColor = CardSurface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BrandLogoAvatar(size = 86.dp)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "MG TRAVELS",
                    style = MaterialTheme.typography.headlineMedium,
                    color = BrandNavy,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Car Booking Management System",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Mode Switch Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MutedSurface, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        AuthMode.LOGIN to "Login",
                        AuthMode.REGISTER to "Register",
                        AuthMode.RECOVER to "Recover"
                    ).forEach { (itemMode, label) ->
                        val selected = mode == itemMode
                        Surface(
                            onClick = {
                                mode = itemMode
                                viewModel.clearAuthError()
                                if (itemMode != AuthMode.LOGIN) {
                                    username = ""
                                    password = ""
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            shape = RoundedCornerShape(9.dp),
                            color = if (selected) CardSurface else Color.Transparent,
                            shadowElevation = if (selected) 2.dp else 0.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) BrandBlue else TextMuted
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (authError != null) {
                    Surface(
                        color = CrimsonSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = authError!!,
                            color = CrimsonRed,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (banner != null) {
                    Surface(
                        color = EmeraldSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = banner!!,
                            color = EmeraldGreen,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (mode == AuthMode.REGISTER) {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Full Name") },
                        leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Phone Number") },
                        leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("username_input"),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))

                if (mode == AuthMode.REGISTER || mode == AuthMode.RECOVER) {
                    OutlinedTextField(
                        value = recoveryPin,
                        onValueChange = { recoveryPin = it },
                        label = { Text(if (mode == AuthMode.REGISTER) "4-Digit Recovery PIN" else "Verified Recovery PIN") },
                        leadingIcon = { Icon(Icons.Default.Pin, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(if (mode == AuthMode.RECOVER) "New Password" else "Password") },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle password"
                            )
                        }
                    },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("password_input"),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        when (mode) {
                            AuthMode.LOGIN -> viewModel.login(username, password)
                            AuthMode.REGISTER -> viewModel.register(username, password, fullName, phone, email, recoveryPin)
                            AuthMode.RECOVER -> {
                                viewModel.recoverPassword(username, recoveryPin, password)
                                mode = AuthMode.LOGIN
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("login_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) {
                    Text(
                        text = when (mode) {
                            AuthMode.LOGIN -> "Sign In to MG Travels"
                            AuthMode.REGISTER -> "Create Account"
                            AuthMode.RECOVER -> "Reset Password"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (hasAccounts == false && mode == AuthMode.LOGIN) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No account created yet. Switch to Register to create your admin account.",
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                }
            }
        }
    }
}
