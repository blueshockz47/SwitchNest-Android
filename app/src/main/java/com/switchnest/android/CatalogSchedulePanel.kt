package com.switchnest.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable fun CatalogSchedulePanel() {
    val context=LocalContext.current
    val prefs=remember { CatalogSchedule.prefs(context) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled",true)) }
    var wifi by remember { mutableStateOf(prefs.getBoolean("wifi",true)) }
    var prerelease by remember { mutableStateOf(prefs.getBoolean("prerelease",false)) }
    var lastCheck by remember { mutableLongStateOf(prefs.getLong("last_check",0L)) }
    DisposableEffect(prefs) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if(key=="last_check") lastCheck=prefs.getLong("last_check",0L)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var permissionMessage by remember { mutableStateOf("") }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionMessage=if(granted) "Notifications allowed" else "Notifications denied; catalog checks still work"
    }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("Daily catalog and release checks",modifier=Modifier.weight(1f))
            Switch(checked=enabled,onCheckedChange={
                enabled=it;prefs.edit().putBoolean("enabled",it).apply();CatalogSchedule.configure(context)
                if(it && android.os.Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            })
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("Unmetered Wi-Fi only",modifier=Modifier.weight(1f))
            Switch(checked=wifi,onCheckedChange={wifi=it;prefs.edit().putBoolean("wifi",it).apply();CatalogSchedule.configure(context)})
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("Include prereleases",modifier=Modifier.weight(1f))
            Switch(checked=prerelease,onCheckedChange={prerelease=it;prefs.edit().putBoolean("prerelease",it).apply()})
        }
        Text("Refreshes sources daily. Up to 20 release checks per run; larger catalogs rotate. No automatic downloads or installs.",style=MaterialTheme.typography.bodySmall)
        Text(if(lastCheck==0L) "No scheduled release check yet" else
            "Last scheduled release check: "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(lastCheck)),
            style=MaterialTheme.typography.bodySmall)
        if(permissionMessage.isNotBlank()) Text(permissionMessage)
        if(android.os.Build.VERSION.SDK_INT>=33) TextButton(onClick={permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)}) { Text("Allow update notifications") }
    }
}
