package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.credentials.CredentialManager
import com.example.auth.AuthManager
import com.example.data.GraffitiRepository
import com.example.data.UserProfile
import com.example.model.UserWalletState
import com.google.firebase.auth.FirebaseUser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class EmailAuthMode {
    SIGN_IN,
    CREATE_ACCOUNT
}

@Composable
fun CloudSyncDialog(
    currentUser: FirebaseUser?,
    isSyncing: Boolean,
    lastSyncTime: Long,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onDismiss: () -> Unit,
    enforceSecureFlag: Boolean = true,
    userProfile: UserProfile? = null,
    wallet: UserWalletState = UserWalletState(),
    isAuthenticating: Boolean = false,
    authErrorMessage: String? = null,
    authStatusMessage: String? = null,
    onSignUpWithEmail: (displayName: String, email: String, password: String) -> Unit = { _, _, _ -> },
    onSignInWithEmail: (email: String, password: String) -> Unit = { _, _ -> },
    onSendPasswordReset: (email: String) -> Unit = {},
    onUpdateDisplayName: (String) -> Unit = {},
    onOpenSubscriptionStore: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }
    var deleteSuccessMessage by remember { mutableStateOf<String?>(null) }

    // Email/Password + Artist Name form state
    var emailAuthMode by remember { mutableStateOf(EmailAuthMode.SIGN_IN) }
    var artistNameInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var localValidationError by remember { mutableStateOf<String?>(null) }

    // Signed-in profile name editor state
    val resolvedArtistName = userProfile?.displayName
        ?.takeIf { it.isNotBlank() }
        ?: currentUser?.displayName?.takeIf { it.isNotBlank() }
        ?: currentUser?.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
        ?: "Street Artist"
    var isEditingName by remember(currentUser?.uid) { mutableStateOf(false) }
    var editNameInput by remember(resolvedArtistName) { mutableStateOf(resolvedArtistName) }

    val activeError = deleteErrorMessage ?: localValidationError ?: authErrorMessage
    val activeStatus = deleteSuccessMessage ?: authStatusMessage
    val busy = isDeleting || isAuthenticating

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0xFF00DCFF),
        unfocusedBorderColor = Color(0xFF2E354B),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedLabelColor = Color(0xFF00DCFF),
        unfocusedLabelColor = Color(0xFF8E95AA),
        focusedContainerColor = Color(0xFF10131E),
        unfocusedContainerColor = Color(0xFF10131E)
    )

    Dialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        properties = DialogProperties(
            securePolicy = if (enforceSecureFlag) SecureFlagPolicy.SecureOn else SecureFlagPolicy.SecureOff,
            dismissOnBackPress = !isDeleting,
            dismissOnClickOutside = !isDeleting
        )
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF141724)),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.5.dp, Color(0xFF00DCFF), RoundedCornerShape(20.dp))
                .testTag("dialog_cloud_sync")
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                // Header Row
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF00DCFF).copy(alpha = 0.2f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "ARTIST ACCOUNT & FIREBASE SYNC",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.9.sp,
                            color = Color(0xFF00DCFF)
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        enabled = !isDeleting,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("btn_close_cloud_sync")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color(0xFF8E95AA)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Cloud / Profile Icon Badge
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1F2438))
                        .border(1.5.dp, Color(0xFF00DCFF), CircleShape)
                ) {
                    Icon(
                        imageVector = if (currentUser != null) Icons.Default.CloudDone else Icons.Default.CloudSync,
                        contentDescription = null,
                        tint = Color(0xFF00DCFF),
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = if (currentUser != null) "Artist Profile Active" else "Sign In or Create Profile",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )

                Text(
                    text = if (currentUser != null)
                        "Your artist profile, subscription, AI spray cans & Blackbook are synced to Firebase"
                    else
                        "Keep your Artist Name, subscription plan, AI spray cans & Blackbook saved across logins and devices",
                    fontSize = 11.sp,
                    color = Color(0xFF8E95AA),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                if (currentUser != null) {
                    // ---- Signed-In Profile Card ----
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F30)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFF2C3247), RoundedCornerShape(12.dp))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF00DCFF).copy(alpha = 0.2f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = null,
                                        tint = Color(0xFF00DCFF),
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = resolvedArtistName,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp,
                                        color = Color.White,
                                        modifier = Modifier.testTag("text_profile_display_name")
                                    )
                                    Text(
                                        text = currentUser.email ?: "Firebase Account Connected",
                                        fontSize = 10.5.sp,
                                        color = Color(0xFF8E95AA)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editNameInput = resolvedArtistName
                                        isEditingName = !isEditingName
                                    },
                                    enabled = !busy,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .testTag("btn_edit_profile_name")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Edit Artist Name",
                                        tint = Color(0xFF00DCFF),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Connected",
                                    tint = Color(0xFF8CFF50),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            if (isEditingName) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedTextField(
                                        value = editNameInput,
                                        onValueChange = {
                                            editNameInput = it.take(AuthManager.MAX_DISPLAY_NAME_LENGTH)
                                            localValidationError = null
                                        },
                                        label = { Text("Artist Name / Tag") },
                                        singleLine = true,
                                        colors = textFieldColors,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("input_profile_display_name")
                                    )
                                    Button(
                                        onClick = {
                                            val trimmed = editNameInput.trim()
                                            if (trimmed.isEmpty()) {
                                                localValidationError = "Enter an artist name."
                                            } else {
                                                localValidationError = null
                                                isEditingName = false
                                                onUpdateDisplayName(trimmed)
                                            }
                                        },
                                        enabled = !busy,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF00DCFF),
                                            contentColor = Color.Black
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                                        modifier = Modifier.testTag("btn_save_display_name")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Save Name",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalDivider(color = Color(0xFF2B3146))
                            Spacer(modifier = Modifier.height(10.dp))

                            // ---- Account Subscription & Token Balance Summary ----
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF131726))
                                    .border(1.dp, Color(0xFF27304A), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                                    .testTag("card_account_wallet_summary")
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "PLAN & TOKENS",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.8.sp,
                                        color = Color(0xFFFFDC00)
                                    )
                                    if (onOpenSubscriptionStore != null) {
                                        Text(
                                            text = if (wallet.isProUnlocked) "Manage / Refill" else "Upgrade / Buy",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF00DCFF),
                                            textDecoration = TextDecoration.Underline,
                                            modifier = Modifier
                                                .clickable {
                                                    onDismiss()
                                                    onOpenSubscriptionStore()
                                                }
                                                .testTag("btn_account_open_store")
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column {
                                        Text(
                                            text = "Subscription",
                                            fontSize = 9.5.sp,
                                            color = Color(0xFF8E95AA)
                                        )
                                        Text(
                                            text = wallet.tier.displayName,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Black,
                                            color = if (wallet.isProUnlocked) Color(0xFFFFDC00) else Color.White,
                                            modifier = Modifier.testTag("text_account_tier")
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "AI Spray Cans",
                                            fontSize = 9.5.sp,
                                            color = Color(0xFF8E95AA)
                                        )
                                        Text(
                                            text = if (wallet.canUseByok) {
                                                "∞ (BYOK) • ${wallet.aiCredits}"
                                            } else {
                                                "${wallet.aiCredits} tokens"
                                            },
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color(0xFF00DCFF),
                                            modifier = Modifier.testTag("text_account_tokens")
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = buildString {
                                        append("Paid refills: ${wallet.paidTopUpCredits}")
                                        append(" • Free tokens: ${wallet.freeTokens}")
                                        if (wallet.isAdFree) append(" • Ad-Free ✔")
                                    },
                                    fontSize = 9.5.sp,
                                    color = Color(0xFF8E95AA)
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            val lastSyncStr = if (lastSyncTime > 0) {
                                SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(lastSyncTime))
                            } else {
                                "Ready to sync"
                            }

                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Last synced: $lastSyncStr",
                                    fontSize = 10.sp,
                                    color = Color(0xFF6E758C)
                                )

                                TextButton(
                                    onClick = onSignOut,
                                    enabled = !isSyncing && !busy,
                                    modifier = Modifier.testTag("btn_sign_out")
                                ) {
                                    Text(
                                        text = "Sign Out",
                                        fontSize = 11.sp,
                                        color = Color(0xFFFF50B4),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = onSyncNow,
                        enabled = !isSyncing && !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00DCFF),
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("btn_sync_now")
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.Black,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Syncing with Firebase...",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "SYNC NOW",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            deleteErrorMessage = null
                            deleteSuccessMessage = null
                            showDeleteConfirm = true
                        },
                        enabled = !isSyncing && !busy,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = Color(0xFFFF6B8A)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .testTag("btn_delete_cloud_account")
                    ) {
                        if (isDeleting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                color = Color(0xFFFF6B8A),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Deleting Cloud Data & Account...",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.DeleteForever,
                                contentDescription = null,
                                tint = Color(0xFFFF6B8A),
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Delete Cloud Data & Account",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    // ---- Signed-Out: Google Sign-In + Email/Password Profile Form ----
                    Button(
                        onClick = {
                            deleteErrorMessage = null
                            deleteSuccessMessage = null
                            localValidationError = null
                            onSignIn()
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("btn_google_sign_in")
                    ) {
                        if (isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color(0xFF4285F4),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Signing in...",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = Color(0xFF4285F4),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sign In with Google",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFF2B3146))
                        Text(
                            text = "  OR ARTIST EMAIL PROFILE  ",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF8E95AA)
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFF2B3146))
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Mode Toggle: Sign In vs Create Account
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val isSignInMode = emailAuthMode == EmailAuthMode.SIGN_IN
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSignInMode) Color(0xFF1F2937) else Color(0xFF10131E))
                                .border(
                                    1.dp,
                                    if (isSignInMode) Color(0xFF00DCFF) else Color(0xFF262B3D),
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable(enabled = !busy) {
                                    emailAuthMode = EmailAuthMode.SIGN_IN
                                    localValidationError = null
                                }
                                .padding(vertical = 8.dp)
                                .testTag("tab_auth_sign_in")
                        ) {
                            Text(
                                text = "SIGN IN",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = if (isSignInMode) Color(0xFF00DCFF) else Color(0xFF8E95AA)
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (!isSignInMode) Color(0xFF1F2937) else Color(0xFF10131E))
                                .border(
                                    1.dp,
                                    if (!isSignInMode) Color(0xFFFF50B4) else Color(0xFF262B3D),
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable(enabled = !busy) {
                                    emailAuthMode = EmailAuthMode.CREATE_ACCOUNT
                                    localValidationError = null
                                }
                                .padding(vertical = 8.dp)
                                .testTag("tab_auth_create_account")
                        ) {
                            Text(
                                text = "CREATE ACCOUNT",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = if (!isSignInMode) Color(0xFFFF50B4) else Color(0xFF8E95AA)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (emailAuthMode == EmailAuthMode.CREATE_ACCOUNT) {
                        OutlinedTextField(
                            value = artistNameInput,
                            onValueChange = {
                                artistNameInput = it.take(AuthManager.MAX_DISPLAY_NAME_LENGTH)
                                localValidationError = null
                            },
                            label = { Text("Artist Name / Tag") },
                            placeholder = { Text("e.g. KINGZ, AERO ONE") },
                            singleLine = true,
                            enabled = !busy,
                            colors = textFieldColors,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_artist_name")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = {
                            emailInput = it
                            localValidationError = null
                        },
                        label = { Text("Email Address") },
                        placeholder = { Text("artist@example.com") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = textFieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_auth_email")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            localValidationError = null
                        },
                        label = { Text("Password") },
                        placeholder = { Text("At least 6 characters") },
                        singleLine = true,
                        enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = textFieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_auth_password")
                    )

                    if (emailAuthMode == EmailAuthMode.SIGN_IN) {
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(
                                onClick = {
                                    val emailErr = AuthManager.validateEmail(emailInput)
                                    if (emailErr != null) {
                                        localValidationError = "Enter your email first to receive a password reset link."
                                    } else {
                                        localValidationError = null
                                        onSendPasswordReset(emailInput.trim())
                                    }
                                },
                                enabled = !busy,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("btn_forgot_password")
                            ) {
                                Text(
                                    text = "Forgot Password?",
                                    fontSize = 10.5.sp,
                                    color = Color(0xFF00DCFF)
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Button(
                        onClick = {
                            deleteErrorMessage = null
                            deleteSuccessMessage = null
                            val emailErr = AuthManager.validateEmail(emailInput)
                            if (emailErr != null) {
                                localValidationError = emailErr
                                return@Button
                            }
                            if (emailAuthMode == EmailAuthMode.CREATE_ACCOUNT) {
                                val passErr = AuthManager.validatePassword(passwordInput)
                                if (passErr != null) {
                                    localValidationError = passErr
                                    return@Button
                                }
                                if (artistNameInput.trim().isEmpty()) {
                                    localValidationError = "Enter an Artist Name or Tag for your profile."
                                    return@Button
                                }
                                localValidationError = null
                                onSignUpWithEmail(artistNameInput.trim(), emailInput.trim(), passwordInput)
                            } else {
                                if (passwordInput.isEmpty()) {
                                    localValidationError = "Please enter your password."
                                    return@Button
                                }
                                localValidationError = null
                                onSignInWithEmail(emailInput.trim(), passwordInput)
                            }
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (emailAuthMode == EmailAuthMode.CREATE_ACCOUNT) Color(0xFFFF50B4) else Color(0xFF00DCFF),
                            contentColor = if (emailAuthMode == EmailAuthMode.CREATE_ACCOUNT) Color.White else Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("btn_email_auth_submit")
                    ) {
                        if (isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (emailAuthMode == EmailAuthMode.CREATE_ACCOUNT) "Creating Profile..." else "Signing In...",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (emailAuthMode == EmailAuthMode.CREATE_ACCOUNT) "CREATE ARTIST PROFILE" else "SIGN IN WITH EMAIL",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.4.sp
                            )
                        }
                    }
                }

                activeError?.let { errorMsg ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1520)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFFFF6B8A), RoundedCornerShape(10.dp))
                            .testTag("cloud_sync_error_banner")
                    ) {
                        Text(
                            text = errorMsg,
                            fontSize = 11.sp,
                            color = Color(0xFFFFB3C4),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                activeStatus?.let { successMsg ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF13261E)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFF8CFF50), RoundedCornerShape(10.dp))
                            .testTag("cloud_sync_status_banner")
                    ) {
                        Text(
                            text = successMsg,
                            fontSize = 11.sp,
                            color = Color(0xFFC8FFAD),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Legal links (Mandatory Google Play Compliance & User requested)
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Terms of Service",
                        fontSize = 10.sp,
                        color = Color(0xFF8E95AA),
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clickable(enabled = !isDeleting) { onOpenTerms() }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                            .testTag("link_terms_from_cloud")
                    )
                    Text(
                        text = "•",
                        fontSize = 10.sp,
                        color = Color(0xFF5E6578),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                    Text(
                        text = "Privacy Policy",
                        fontSize = 10.sp,
                        color = Color(0xFF8E95AA),
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clickable(enabled = !isDeleting) { onOpenPrivacy() }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                            .testTag("link_privacy_from_cloud")
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && currentUser != null) {
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteConfirm = false },
            properties = DialogProperties(
                securePolicy = if (enforceSecureFlag) SecureFlagPolicy.SecureOn else SecureFlagPolicy.SecureOff,
                dismissOnBackPress = !isDeleting,
                dismissOnClickOutside = !isDeleting
            ),
            containerColor = Color(0xFF1B1F30),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD0D6E6),
            title = {
                Text(
                    text = "Delete Cloud Data & Account?",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black
                )
            },
            text = {
                Text(
                    text = "This permanently deletes your artist profile and all synced creations in Firebase Cloud Firestore for ${currentUser.email ?: resolvedArtistName} and deletes your Firebase Authentication account. Local artwork saved on this device will be kept.",
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.testTag("btn_cancel_delete_account")
                ) {
                    Text("Cancel", color = Color(0xFF8E95AA))
                }
            },
            confirmButton = {
                Button(
                    enabled = !isDeleting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF4D6D),
                        contentColor = Color.White
                    ),
                    onClick = {
                        showDeleteConfirm = false
                        isDeleting = true
                        deleteErrorMessage = null
                        deleteSuccessMessage = null
                        val credentialManager = CredentialManager.create(context)
                        AuthManager.deleteAccount(
                            context = context,
                            credentialManager = credentialManager,
                            beforeUserDelete = { GraffitiRepository.deleteAllCloudData(context) },
                            onSuccess = {
                                context.getSharedPreferences("graffiti_creator_prefs", Context.MODE_PRIVATE)
                                    .edit()
                                    .remove("last_cloud_sync_time")
                                    .apply()
                                isDeleting = false
                                deleteSuccessMessage = "Cloud data and account permanently deleted. Local artwork on this device was kept."
                                onSignOut()
                            },
                            onRequiresRecentLogin = { msg ->
                                isDeleting = false
                                deleteErrorMessage = msg
                            },
                            onError = { msg ->
                                isDeleting = false
                                deleteErrorMessage = msg
                            },
                            scope = scope
                        )
                    },
                    modifier = Modifier.testTag("btn_confirm_delete_account")
                ) {
                    Text("Delete Permanently", fontWeight = FontWeight.Bold)
                }
            },
            modifier = Modifier.testTag("dialog_confirm_delete_account")
        )
    }
}
