package com.monitool.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monitool.app.data.ConnState
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.monitool.app.data.FoundPc
import com.monitool.app.data.SavedPc
import com.monitool.app.i18n.S

/** Direct download of the newest Windows agent: opening it on the PC starts the download right away. */
private const val AGENT_URL = "https://github.com/ZoneOfControl/MoniTool/releases/latest/download/MoniToolAgent.exe"

/** The macOS agent: a zipped MoniTool.app. */
private const val MAC_AGENT_URL = "https://github.com/ZoneOfControl/MoniTool/releases/latest/download/MoniToolAgent-mac.zip"

/** Opens the system share sheet so the user can send the link to themselves and open it on the PC. */
private fun shareAgentLink(context: Context, mac: Boolean = false) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, if (mac) S.agentForMac else S.agentForWindows)
        putExtra(Intent.EXTRA_TEXT, (if (mac) S.agentShareTextMac else S.agentShareText) + "\n" + if (mac) MAC_AGENT_URL else AGENT_URL)
    }
    context.startActivity(Intent.createChooser(send, S.sendLinkToPc))
}

private fun copyAgentLink(context: Context) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("MoniTool Agent", AGENT_URL))
    // Android 13+ shows its own "copied" confirmation.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, S.linkCopied, Toast.LENGTH_SHORT).show()
}

private data class PairTarget(val host: String, val port: Int, val name: String, val id: String)

@Composable
fun ConnectScreen(
    saved: List<SavedPc>, found: List<FoundPc>, scanning: Boolean, lastError: ConnState.Failed?,
    onScan: () -> Unit, onOpen: (SavedPc) -> Unit, onForget: (SavedPc) -> Unit,
    onPair: (host: String, port: Int, name: String, id: String, code: String) -> Unit,
    onPairManual: (address: String, code: String) -> Unit,
    onDemo: () -> Unit,
) {
    var pairing by remember { mutableStateOf<PairTarget?>(null) }
    var manual by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf<SavedPc?>(null) }
    val context = LocalContext.current

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("MoniTool", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light)
            Text(S.tagline, color = C.dim, fontSize = 15.sp)
            // first thing visible without a PC: lets anyone (and the Google Play review) see the app working
            if (saved.isEmpty()) Text(S.tryDemo, color = C.cpu, fontSize = 15.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onDemo).padding(vertical = 6.dp))

            if (lastError != null) {
                GlassCard(Modifier.fillMaxWidth()) { Text(lastError.message, color = C.warn, fontSize = 14.sp) }
            }

            if (saved.isNotEmpty()) {
                Section(S.myPcs)
                saved.forEach { pc ->
                    val online = found.any { it.id == pc.id }
                    PcRow(pc.name, "${pc.host}:${pc.port}", if (online) S.online else null,
                        onClick = { onOpen(pc) }, onLongClick = { forget = pc })
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Section(S.foundOnNetwork, Modifier.weight(1f))
                if (scanning) CircularProgressIndicator(Modifier.size(18.dp), color = C.cpu, strokeWidth = 2.dp)
                else Text(S.refresh, color = C.cpu, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onScan).padding(6.dp))
            }
            val fresh = found.filter { f -> saved.none { it.id == f.id } }
            if (fresh.isEmpty() && !scanning) {
                GlassCard(Modifier.fillMaxWidth()) { Column {
                    Text(
                        S.noNewPcs,
                        color = C.dim, fontSize = 14.sp, lineHeight = 20.sp,
                    )
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(S.sendLink, color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(C.cpu).clickable { shareAgentLink(context) }
                                .padding(horizontal = 16.dp, vertical = 10.dp))
                        Text(S.copy, color = C.cpu, fontSize = 15.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { copyAgentLink(context) }
                                .padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                    Text(
                        S.installSteps,
                        color = C.dim, fontSize = 14.sp, lineHeight = 20.sp,
                    )
                    Text(S.onMac, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                    Text(S.macSteps, color = C.dim, fontSize = 14.sp, lineHeight = 20.sp)
                    Text(S.linkForMac, color = C.cpu, fontSize = 15.sp,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50)).clickable { shareAgentLink(context, mac = true) }
                            .padding(horizontal = 12.dp, vertical = 10.dp))
                } }
            }
            fresh.forEach { f ->
                PcRow(f.name, f.host, S.newPc, onClick = { pairing = PairTarget(f.host, f.port, f.name, f.id) })
            }

            Text(S.enterIp, color = C.cpu, fontSize = 14.sp,
                modifier = Modifier.clickable { manual = true }.padding(vertical = 6.dp))
            if (saved.isNotEmpty()) Text(S.tryDemo, color = C.dim, fontSize = 14.sp,
                modifier = Modifier.clickable(onClick = onDemo).padding(vertical = 6.dp))
        }
    }

    pairing?.let { t ->
        CodeDialog(S.connectingTo(t.name), askAddress = false,
            onDismiss = { pairing = null },
            onOk = { _, code -> pairing = null; onPair(t.host, t.port, t.name, t.id, code) })
    }
    if (manual) {
        CodeDialog(S.connectByIp, askAddress = true,
            onDismiss = { manual = false },
            onOk = { addr, code -> manual = false; onPairManual(addr, code) })
    }
    forget?.let { pc ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text(S.forgetQ(pc.name)) },
            text = { Text(S.forgetHint) },
            confirmButton = { TextButton({ onForget(pc); forget = null }) { Text(S.forget) } },
            dismissButton = { TextButton({ forget = null }) { Text(S.cancel) } },
        )
    }
}

@Composable
private fun Section(t: String, modifier: Modifier = Modifier) =
    Text(t.uppercase(), color = C.dim, fontSize = 12.sp, letterSpacing = 1.sp, modifier = modifier.padding(top = 8.dp))

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PcRow(name: String, addr: String, badge: String?, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    GlassCard(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = Color.White, fontSize = 18.sp)
                Text(addr, color = C.dim, fontSize = 13.sp)
            }
            badge?.let { Text(it, color = C.ok, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun CodeDialog(title: String, askAddress: Boolean, onDismiss: () -> Unit, onOk: (String, String) -> Unit) {
    var addr by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val valid = code.length == 6 && (!askAddress || addr.isNotBlank())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(S.codePrompt)
                if (askAddress) {
                    OutlinedTextField(addr, { addr = it.trim() }, label = { Text(S.pcIpHint) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                }
                OutlinedTextField(code, { v -> code = v.filter(Char::isDigit).take(6) }, label = { Text(S.code) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    colors = OutlinedTextFieldDefaults.colors())
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = { TextButton({ onOk(addr, code) }, enabled = valid) { Text(S.connect) } },
        dismissButton = { TextButton(onDismiss) { Text(S.cancel) } },
    )
}
