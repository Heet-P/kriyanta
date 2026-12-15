package com.naanstop.kriyanta.sheets

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.naanstop.kriyanta.ui.theme.DevKicker
import com.naanstop.kriyanta.ui.theme.K
import com.naanstop.kriyanta.ui.theme.MonoSmall
import kotlinx.coroutines.launch

/**
 * Google Sheet connect / status card (for the Sheet and Settings screens):
 * not connected → "Create a new sheet" / "Use an existing sheet";
 * connected → "Connected to <title>" · Open in Sheets · Disconnect.
 * If the OAuth client is not set up yet, it says so plainly instead of failing silently.
 */
@Composable
fun GoogleSheetCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ui by GoogleSheets.ui.collectAsStateWithLifecycle()
    var pasting by rememberSaveable { mutableStateOf(false) }
    var link by rememberSaveable { mutableStateOf("") }
    // What to do once Google hands us a token: create a sheet (null) or link the pasted URL.
    var pendingLink by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { if (!ui.connected && ui.busy == null) runCatching { GoogleSheets.restore(context) } }

    suspend fun finish(token: String, account: String?) {
        try {
            val url = pendingLink
            if (url == null) {
                GoogleSheets.setBusy("Creating your sheet…")
                GoogleSheets.createSheet(context, token, account)
            } else {
                GoogleSheets.setBusy("Linking your sheet…")
                GoogleSheets.linkSheet(context, token, account, url)
                pasting = false
                link = ""
            }
        } catch (e: Exception) {
            GoogleSheets.setError(e.message ?: "Something went wrong with Google Sheets.")
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        scope.launch {
            try {
                val (token, account) = GoogleSheets.resultFromIntent(context, r.data)
                finish(token, account)
            } catch (e: Exception) {
                if (r.resultCode != Activity.RESULT_OK && r.data == null) {
                    GoogleSheets.setError(
                        "Google sign-in was closed. If no Google consent screen appeared, the app's OAuth client may not be set up yet (docs/GOOGLE_SHEETS_SETUP.md).",
                    )
                } else {
                    val (msg, notConfigured) = GoogleSheets.explainAuthError(e)
                    GoogleSheets.setError(msg, notConfigured)
                }
            }
        }
    }

    fun connect(linkUrl: String?) {
        pendingLink = linkUrl
        if (linkUrl != null && SheetsRequests.parseSpreadsheetId(linkUrl) == null) {
            GoogleSheets.setError("That doesn't look like a Google Sheets link. Copy it from the address bar (…/spreadsheets/d/…).")
            return
        }
        scope.launch {
            GoogleSheets.setBusy("Asking Google for permission…")
            try {
                val (token, account) = GoogleSheets.authorize(context)
                finish(token, account)
            } catch (e: NeedsUserConsent) {
                GoogleSheets.setBusy("Waiting for you in the Google window…")
                consent.launch(IntentSenderRequest.Builder(e.pendingIntent.intentSender).build())
            } catch (e: Exception) {
                val (msg, notConfigured) = GoogleSheets.explainAuthError(e)
                GoogleSheets.setError(msg, notConfigured)
            }
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .background(K.Navy850, RoundedCornerShape(14.dp))
            .border(1.dp, K.Navy750, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("गूगल शीट", style = DevKicker, color = K.Yellow)
                Spacer(Modifier.height(4.dp))
                Text("Google Sheet", color = K.OnNavy, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            }
            StatusDot(if (ui.connected) K.GoHi else K.Slate, if (ui.connected) "LIVE" else "OFF")
        }

        if (ui.connected) {
            Text(
                "Every row Kriyanta writes is copied to this sheet.",
                color = K.Navy200, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            )
            Column(
                Modifier.fillMaxWidth().background(K.Navy900, RoundedCornerShape(10.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("Connected to", color = K.Navy300, style = MonoSmall)
                Text(ui.title ?: "Google Sheet", color = K.OnNavy, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ui.account?.let { Text(it, color = K.Navy300, style = MonoSmall) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        ui.sheetId?.let { id ->
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SheetsRequests.openUrl(id))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = K.Yellow, contentColor = K.Ink),
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open in Sheets")
                }
                TextButton(onClick = { GoogleSheets.disconnect(context) }) { Text("Disconnect", color = K.Navy200) }
            }
        } else {
            Text(
                "Mirror every order, expense and registration into a real Google Sheet you can share. Optional: Kriyanta keeps its own sheet either way.",
                color = K.Navy200, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            )
            if (pasting) {
                OutlinedTextField(
                    value = link, onValueChange = { link = it }, singleLine = true,
                    label = { Text("Google Sheets link") },
                    placeholder = { Text("https://docs.google.com/spreadsheets/d/…") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { connect(link) }, enabled = ui.busy == null && link.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = K.Yellow, contentColor = K.Ink),
                    ) { Text("Connect this sheet") }
                    TextButton(onClick = { pasting = false }) { Text("Cancel", color = K.Navy200) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { connect(null) }, enabled = ui.busy == null,
                        colors = ButtonDefaults.buttonColors(containerColor = K.Yellow, contentColor = K.Ink),
                    ) {
                        Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create a new sheet")
                    }
                    OutlinedButton(onClick = { pasting = true }, enabled = ui.busy == null) {
                        Icon(Icons.Filled.Link, null, Modifier.size(18.dp), tint = K.Navy200)
                        Spacer(Modifier.width(6.dp))
                        Text("Use mine", color = K.OnNavy)
                    }
                }
            }
        }

        ui.busy?.let { msg ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = K.Yellow, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(msg, color = K.Navy200, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }
        }
        ui.error?.let { msg ->
            Row(
                Modifier.fillMaxWidth().background(if (ui.notConfigured) K.Navy900 else Color(0xFF4A1512), RoundedCornerShape(10.dp)).padding(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = if (ui.notConfigured) K.Amber else K.StopHi, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    if (ui.notConfigured) Text("Setup needed", color = K.Amber, fontWeight = FontWeight.Bold, style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
                    Text(msg, color = K.OnNavy, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun StatusDot(color: Color, label: String) {
    Row(
        Modifier.background(K.Navy900, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, style = MonoSmall)
    }
}
