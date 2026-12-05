package com.switchnest.android

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AppUpdateSetting() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var available by remember { mutableStateOf<AppUpdateAsset?>(null) }
    var verified by remember { mutableStateOf<VerifiedAppUpdate?>(null) }

    fun failure(error: Exception, fallback: String) {
        if (error is CancellationException) throw error
        status = (error as? AppUpdateProblem)?.message ?: fallback
    }

    OutlinedButton(
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            verified?.file?.delete()
            verified = null
            available = null
            busy = true
            status = "Checking GitHub for a SwitchNest APK…"
            scope.launch {
                try {
                    available = AppUpdates.check(context)
                    status = if (available == null) "No newer GitHub release found." else "GitHub release found."
                } catch (error: Exception) {
                    failure(error, "Could not check GitHub. Connect your phone to the internet and try again.")
                } finally {
                    busy = false
                }
            }
        },
    ) { Text("Check for app updates") }

    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)

    available?.let { asset ->
        AlertDialog(
            onDismissRequest = { available = null; status = "" },
            title = { Text("SwitchNest update") },
            text = {
                val size = String.format(Locale.getDefault(), "%.1f", asset.size / (1024.0 * 1024.0))
                Text("GitHub release ${asset.tag} · $size MiB. SwitchNest will verify the downloaded APK before offering to install it.")
            },
            dismissButton = { TextButton(onClick = { available = null; status = "" }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    available = null
                    busy = true
                    status = "Downloading and verifying the APK…"
                    scope.launch {
                        try {
                            verified = AppUpdates.download(context, asset)
                            status = "SwitchNest ${verified?.versionName} is verified and ready to install."
                        } catch (error: Exception) {
                            failure(error, "Could not download or verify the APK. Try again.")
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Download and verify") }
            },
        )
    }

    verified?.let { update ->
        OutlinedButton(
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                try {
                    if (!context.packageManager.canRequestPackageInstalls()) {
                        status = "Allow app installs from SwitchNest, then return and tap Install update again."
                        context.startActivity(AppUpdates.permissionIntent(context))
                    } else {
                        context.startActivity(AppUpdates.installIntent(context, update))
                        status = "Confirm the update in Android’s installer."
                    }
                } catch (error: Exception) {
                    failure(error, "Android could not open the system installer or its permissions screen.")
                }
            },
        ) { Text("Install update") }
    }
}
