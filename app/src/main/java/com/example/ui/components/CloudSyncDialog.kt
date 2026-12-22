package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    enforceSecureFlag: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }
    var deleteSuccessMessage by remember { mutableStateOf<String?>(null) }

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
                            text = "FIREBASE CLOUD SYNC",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp,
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

                // Cloud Icon Badge
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1F2438))
                        .border(1.5.dp, Color(0xFF00DCFF), CircleShape)
                ) {
                    Icon(
                        imageVector = if (currentUser != null) Icons.Default.CloudDone else Icons.Default.CloudSync,
                        contentDescription = null,
                        tint = Color(0xFF00DCFF),
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (currentUser != null) "Cloud Sync Active" else "Android Cloud Backup",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )

                Text(
                    text = if (currentUser != null)
                        "Your Blackbook pieces & custom tags are safely synced to Firebase Firestore"
                    else
                        "Sign in with Google to protect your street art tags and access them across devices",
                    fontSize = 11.5.sp,
                    color = Color(0xFF8E95AA),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Account / Sync Status Card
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
                        if (currentUser != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF00DCFF).copy(alpha = 0.2f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = null,
                                        tint = Color(0xFF00DCFF),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = currentUser.displayName ?: "Street Artist",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = Color.White
                                    )
                                    Text(
                                        text = currentUser.email ?: "Google Account Connected",
                                        fontSize = 10.5.sp,
                                        color = Color(0xFF8E95AA)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Connected",
                                    tint = Color(0xFF8CFF50),
                                    modifier = Modifier.size(18.dp)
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
                                    enabled = !isSyncing && !isDeleting,
                                    modifier = Modifier.testTag("btn_sign_out")
                                ) {
                                    Text(
                                        text = "Sign Out",
                                        fontSize = 11.sp,
                                        color = Color(0xFFFF50B4)
                                    )
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF282D42))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Cloud,
                                        contentDescription = null,
                                        tint = Color(0xFF8E95AA),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Offline Mode (Local Storage)",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Creations saved on this device only",
                                        fontSize = 10.sp,
                                        color = Color(0xFF8E95AA)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Action Button (Sign In or Sync Now + Delete Cloud Data & Account)
                if (currentUser == null) {
                    Button(
                        onClick = {
                            deleteErrorMessage = null
                            deleteSuccessMessage = null
                            onSignIn()
                        },
                        enabled = !isDeleting,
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
                } else {
                    Button(
                        onClick = onSyncNow,
                        enabled = !isSyncing && !isDeleting,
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
                                text = "Syncing with Cloud...",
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
                        enabled = !isSyncing && !isDeleting,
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
                }

                deleteErrorMessage?.let { errorMsg ->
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

                deleteSuccessMessage?.let { successMsg ->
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
                    text = "This permanently deletes all synced creations in Firebase Cloud Firestore for ${currentUser.email ?: "your Google account"} and deletes your Firebase Authentication account. Local artwork saved on this device will be kept.",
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
