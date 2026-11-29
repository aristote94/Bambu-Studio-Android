package io.github.aristote94.bambumobile

import android.os.Bundle
import android.os.Build
import android.os.StatFs
import android.app.ActivityManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

class MainActivity : ComponentActivity() {
    private fun diagnostics(): List<Pair<String, String>> {
        val memory = ActivityManager.MemoryInfo()
        (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val gib = 1073741824.0
        val root = File(filesDir, "runtime")
        return listOf(
            "Architecture" to Build.SUPPORTED_ABIS.joinToString(),
            "ARM64" to if ("arm64-v8a" in Build.SUPPORTED_ABIS) "Compatible ABI" else "Unsupported ABI",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "RAM totale" to "%.2f GiB".format(memory.totalMem / gib),
            "RAM disponible" to "%.2f GiB".format(memory.availMem / gib),
            "Stockage disponible" to "%.2f GiB".format(StatFs(filesDir.path).availableBytes / gib),
            "PRoot" to if (File(applicationInfo.nativeLibraryDir, "libproot.so").isFile) "Fichier présent, non testé" else "Non intégré",
            "Ubuntu" to if (File(root, "rootfs/etc/os-release").isFile) "Fichier présent, non testé" else "Non installé",
            "X11 / Mesa" to "Non intégré",
            "Bambu Studio" to "Non intégré",
            "P2S" to "Non testée"
        )
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var rows by remember { mutableStateOf(diagnostics()) }
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Bambu Studio Android", style = MaterialTheme.typography.headlineMedium)
                        Text("v0.1.0 • Diagnostic local")
                        Text("Prototype : aucun moteur Linux ou slicer intégré.")
                        rows.forEach { (label, value) ->
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(label, style = MaterialTheme.typography.labelLarge)
                                    Text(value)
                                }
                            }
                        }
                        Button(onClick = { rows = diagnostics() }, modifier = Modifier.fillMaxWidth()) { Text("Actualiser") }
                    }
                }
            }
        }
    }
}
