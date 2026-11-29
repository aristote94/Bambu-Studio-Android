package io.github.aristote94.bambumobile

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.IOException

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var diagText: TextView
    private lateinit var installButton: Button
    private lateinit var launchButton: Button
    private lateinit var viewButton: Button
    private lateinit var stopButton: Button
    private var resumed = false
    private var pendingExport: File? = null

    private val logListener = Runnable { refreshLog() }
    private val runtimeListener = object : RuntimeController.Listener {
        override fun onStateChanged() { runOnUiThread { refreshStatus() } }
        override fun onDisplayReady(url: String) { runOnUiThread { if (resumed) openViewer(url) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RuntimeController.init(this)
        @Suppress("DEPRECATION")
        window.statusBarColor = BG
        setContentView(buildUi())
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        RuntimeLog.addListener(logListener)
        RuntimeController.addListener(runtimeListener)
        refreshStatus()
        refreshLog()
        diagText.text = diagnostics()
    }

    override fun onPause() {
        resumed = false
        RuntimeLog.removeListener(logListener)
        RuntimeController.removeListener(runtimeListener)
        super.onPause()
    }

    // ------------------------------------------------------------------ Interface

    private fun buildUi(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        column.addView(text("Bambu Studio Android", 24f, bold = true))
        column.addView(text("v${versionName()} • slicer local sous PRoot • non affilié à Bambu Lab", 13f, color = MUTED))

        val statusCard = card(column, "État")
        statusText = text("", 15f).also { statusCard.addView(it) }

        val actions = card(column, "Actions")
        installButton = button("Installer / reprendre l'installation") { RuntimeService.send(this, RuntimeService.ACTION_INSTALL) }
        launchButton = button("Lancer Bambu Studio") { RuntimeService.send(this, RuntimeService.ACTION_START) }
        viewButton = button("Ouvrir l'affichage") { RuntimeController.displayUrl()?.let { openViewer(it) } }
        stopButton = button("Arrêter") { RuntimeService.send(this, RuntimeService.ACTION_STOP) }
        listOf(installButton, launchButton, viewButton, stopButton).forEach { actions.addView(it) }
        actions.addView(text("La première installation télécharge environ 1,5 Gio (Ubuntu, paquets, Bambu Studio). " +
            "Restez en Wi-Fi et branché sur secteur.", 13f, color = MUTED))

        val filesCard = card(column, "Fichiers")
        filesCard.addView(text("Les modèles importés sont visibles dans Bambu Studio sous /root/Imports. " +
            "Enregistrez vos .3mf / .gcode dans /root/Exports pour les récupérer.", 13f, color = MUTED))
        filesCard.addView(button("Importer un modèle (STL, 3MF, STEP, OBJ)") { pickImport() })
        filesCard.addView(button("Exporter un fichier vers le téléphone") { chooseExport() })

        val terminal = card(column, "Terminal Ubuntu")
        val cmd = EditText(this).apply {
            hint = "ex. uname -a ; df -h /"
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        terminal.addView(cmd)
        terminal.addView(button("Exécuter") {
            val c = cmd.text.toString().trim()
            if (c.isNotEmpty()) RuntimeService.send(this, RuntimeService.ACTION_COMMAND, c)
        })

        val settingsCard = card(column, "Réglages")
        val settings = RuntimeController.settings
        val geometry = EditText(this).apply {
            setText(settings.geometry)
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        settingsCard.addView(text("Résolution de l'écran virtuel (largeur x hauteur)", 13f, color = MUTED))
        settingsCard.addView(geometry)
        val seccomp = CheckBox(this).apply {
            text = "Désactiver seccomp PRoot (si le test Linux échoue)"
            setTextColor(Color.WHITE)
            isChecked = settings.noSeccomp
        }
        settingsCard.addView(seccomp)
        settingsCard.addView(button("Enregistrer les réglages") {
            val g = geometry.text.toString().trim()
            if (Settings.isValidGeometry(g)) {
                settings.geometry = g
                settings.noSeccomp = seccomp.isChecked
                toast("Réglages enregistrés (appliqués au prochain lancement)")
            } else {
                toast("Résolution invalide : utilisez par ex. 1600x900")
            }
        })
        settingsCard.addView(button("Mettre à jour Bambu Studio") { RuntimeService.send(this, RuntimeService.ACTION_UPDATE) })
        settingsCard.addView(button("Tout désinstaller") { confirmUninstall() })

        val diagCard = card(column, "Diagnostic")
        diagText = text("", 13f).also { it.typeface = Typeface.MONOSPACE; diagCard.addView(it) }

        val logCard = card(column, "Journal")
        val logButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        logButtons.addView(button("Copier") { copyLog() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        logButtons.addView(button("Effacer") { RuntimeLog.clear() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        logCard.addView(logButtons)
        logText = text("", 11f).also {
            it.typeface = Typeface.MONOSPACE
            it.setTextIsSelectable(true)
            logCard.addView(it)
        }

        return ScrollView(this).apply {
            setBackgroundColor(BG)
            addView(column)
        }
    }

    private fun refreshStatus() {
        val s = RuntimeController.status()
        fun mark(ok: Boolean) = if (ok) "✅" else "⬜"
        statusText.text = buildString {
            appendLine("${mark(s.prootBundled)} PRoot intégré à l'APK")
            appendLine("${mark(s.rootfsInstalled)} Ubuntu 24.04 ARM64")
            appendLine("${mark(s.desktopInstalled)} Bureau graphique (Xvnc + noVNC)")
            appendLine("${mark(s.bambuInstalled)} Bambu Studio (Flathub aarch64)")
            appendLine()
            append(when {
                s.task != null -> "⏳ ${s.task}…"
                s.bambuRunning -> "▶ Bambu Studio en cours d'exécution"
                s.desktopRunning -> "▶ Serveur graphique actif"
                else -> "Inactif"
            })
            if (s.lastError != null && s.task == null) {
                appendLine()
                append("⚠ Dernière erreur : ${s.lastError}")
            }
        }
        val idle = s.task == null
        installButton.isEnabled = idle && s.prootBundled && !s.bambuInstalled
        installButton.text = if (s.rootfsInstalled) "Reprendre l'installation" else "Installer"
        launchButton.isEnabled = idle && s.bambuInstalled
        viewButton.isEnabled = s.desktopRunning && RuntimeController.displayUrl() != null
        stopButton.isEnabled = !idle || s.desktopRunning || s.bambuRunning
    }

    private fun refreshLog() {
        logText.text = RuntimeLog.snapshot(250).joinToString("\n")
    }

    private fun openViewer(url: String) {
        startActivity(Intent(this, ViewerActivity::class.java).putExtra(ViewerActivity.EXTRA_URL, url))
    }

    // ------------------------------------------------------------------ Fichiers

    private fun pickImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQ_IMPORT)
    }

    private fun chooseExport() {
        val p = RuntimeController.paths
        val candidates = listOf(p.exports, p.home, p.imports)
            .flatMap { dir -> dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") } ?: emptyList() }
            .distinctBy { it.canonicalPath }
            .sortedByDescending { it.lastModified() }
        if (candidates.isEmpty()) {
            toast("Aucun fichier dans /root/Exports. Enregistrez-y votre projet depuis Bambu Studio.")
            return
        }
        val labels = candidates.map { f ->
            val folder = f.parentFile?.name?.let { if (it == "home") "~" else it } ?: ""
            "$folder/${f.name}  (${f.length() / 1024} Kio)"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Fichier à exporter")
            .setItems(labels) { _, which ->
                val f = candidates[which]
                pendingExport = f
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, f.name)
                }
                startActivityForResult(intent, REQ_EXPORT)
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    @Deprecated("API Activity classique, suffisante ici")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_IMPORT -> {
                val uris = ArrayList<Uri>()
                val clip = data.clipData
                if (clip != null) for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
                else data.data?.let { uris.add(it) }
                Thread({ uris.forEach { importUri(it) } }, "bsa-import").start()
            }
            REQ_EXPORT -> {
                val src = pendingExport ?: return
                val dest = data.data ?: return
                Thread({
                    try {
                        contentResolver.openOutputStream(dest)?.use { out -> src.inputStream().use { it.copyTo(out) } }
                        RuntimeLog.add("Exporté : ${src.name}")
                        runOnUiThread { toast("Fichier exporté") }
                    } catch (e: IOException) {
                        RuntimeLog.add("Export impossible : ${e.message}")
                    }
                }, "bsa-export").start()
            }
        }
    }

    private fun importUri(uri: Uri) {
        try {
            var name = "modele"
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { name = it }
            }
            name = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "modele" }
            val dir = RuntimeController.paths.imports
            dir.mkdirs()
            val dest = File(dir, name)
            contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
            RuntimeLog.add("Importé : /root/Imports/$name (${dest.length() / 1024} Kio)")
            runOnUiThread { toast("Importé dans /root/Imports/$name") }
        } catch (e: Exception) {
            RuntimeLog.add("Import impossible : ${e.message}")
        }
    }

    // ------------------------------------------------------------------ Divers

    private fun confirmUninstall() {
        AlertDialog.Builder(this)
            .setTitle("Tout désinstaller ?")
            .setMessage("Ubuntu, Bambu Studio, vos réglages Bambu et les dossiers Imports/Exports seront supprimés.")
            .setPositiveButton("Supprimer") { _, _ -> RuntimeService.send(this, RuntimeService.ACTION_UNINSTALL) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun copyLog() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Journal Bambu Studio Android", RuntimeLog.snapshot().joinToString("\n")))
        toast("Journal copié")
    }

    private fun diagnostics(): String {
        val memory = ActivityManager.MemoryInfo()
        (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val gib = 1073741824.0
        val prootInfo = try { assets.open("proot-versions.txt").bufferedReader().use { it.readText().trim() } } catch (e: IOException) { "non intégré" }
        return buildString {
            appendLine("Appareil      : ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("ABI           : ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("ARM64         : ${if ("arm64-v8a" in Build.SUPPORTED_ABIS) "oui" else "NON (non supporté)"}")
            appendLine("Android       : ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("RAM           : %.2f Gio (disponible %.2f Gio)".format(memory.totalMem / gib, memory.availMem / gib))
            appendLine("Stockage libre: %.2f Gio".format(StatFs(filesDir.path).availableBytes / gib))
            appendLine("PRoot         : $prootInfo")
            append("Mesa / GL     : ${if (RuntimeController.readBambuInstall()?.gl != null) "GL.default Flatpak (llvmpipe)" else "non installé"}")
            if (Build.VERSION.SDK_INT >= 31) {
                appendLine()
                append("Astuce        : Android 12+ peut tuer les processus Linux (« phantom processes ») ; voir le README.")
            }
        }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: PackageManager.NameNotFoundException) {
        "?"
    }

    private fun card(parent: LinearLayout, title: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(CARD)
                setStroke(dp(1), STROKE)
            }
        }
        box.addView(text(title, 16f, bold = true, color = ACCENT))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(14)
        parent.addView(box, lp)
        return box
    }

    private fun text(value: String, size: Float, bold: Boolean = false, color: Int = Color.WHITE) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_IMPORT = 10
        private const val REQ_EXPORT = 11
        private val BG = Color.rgb(18, 20, 18)
        private val CARD = Color.rgb(30, 34, 30)
        private val STROKE = Color.rgb(52, 60, 52)
        private val ACCENT = Color.rgb(129, 199, 132)
        private val MUTED = Color.rgb(170, 178, 170)
    }
}
