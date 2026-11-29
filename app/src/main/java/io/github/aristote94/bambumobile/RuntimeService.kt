package io.github.aristote94.bambumobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Service au premier plan : garde l'application active pendant l'installation et tant que
 * Bambu Studio tourne (Android tuerait sinon les processus Linux en arrière-plan).
 */
class RuntimeService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    private val listener = object : RuntimeController.Listener {
        override fun onStateChanged() { refreshNotification() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        RuntimeController.init(this)
        RuntimeController.addListener(listener)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_INSTALL -> runTask("Installation") { RuntimeController.installAll() }
            ACTION_START -> runTask("Lancement de Bambu Studio") { RuntimeController.startBambu() }
            ACTION_UPDATE -> runTask("Mise à jour de Bambu Studio") { RuntimeController.updateBambu() }
            ACTION_UNINSTALL -> runTask("Désinstallation") { RuntimeController.uninstallAll() }
            ACTION_COMMAND -> {
                val cmd = intent.getStringExtra(EXTRA_COMMAND).orEmpty()
                if (cmd.isNotBlank()) runTask("Commande Ubuntu") { RuntimeController.runCommand(cmd) }
            }
            ACTION_STOP -> Thread({
                RuntimeController.stopAll()
                stopIfIdle()
            }, "bsa-stop").start()
            else -> stopIfIdle()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        RuntimeController.removeListener(listener)
        releaseWakeLock()
        super.onDestroy()
    }

    private fun runTask(name: String, block: () -> Unit) {
        if (RuntimeController.isBusy()) {
            RuntimeLog.add("Une tâche est déjà en cours, demande ignorée : $name")
            return
        }
        acquireWakeLock()
        RuntimeController.submit(name, onFinished = { stopIfIdle() }, block = block)
    }

    private fun stopIfIdle() {
        if (!RuntimeController.isBusy()) releaseWakeLock()
        if (!RuntimeController.isBusy() && !RuntimeController.hasRunningProcesses()) {
            stopForegroundCompat()
            stopSelf()
        } else {
            refreshNotification()
        }
    }

    private fun goForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @Suppress("DEPRECATION")
    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
    }

    private fun refreshNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val s = RuntimeController.status()
        val text = when {
            s.task != null -> s.task
            s.bambuRunning -> "Bambu Studio est en cours d'exécution"
            s.desktopRunning -> "Serveur graphique actif"
            else -> "Runtime Linux inactif"
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RuntimeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Bambu Studio Android")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build())
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(CHANNEL_ID, "Runtime Linux", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Installation et exécution de Bambu Studio"
        nm.createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BambuStudioAndroid:runtime").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    companion object {
        const val ACTION_INSTALL = "io.github.aristote94.bambumobile.INSTALL"
        const val ACTION_START = "io.github.aristote94.bambumobile.START"
        const val ACTION_STOP = "io.github.aristote94.bambumobile.STOP"
        const val ACTION_UPDATE = "io.github.aristote94.bambumobile.UPDATE"
        const val ACTION_UNINSTALL = "io.github.aristote94.bambumobile.UNINSTALL"
        const val ACTION_COMMAND = "io.github.aristote94.bambumobile.COMMAND"
        const val EXTRA_COMMAND = "command"
        private const val CHANNEL_ID = "runtime"
        private const val NOTIFICATION_ID = 42

        fun send(context: Context, action: String, command: String? = null) {
            val intent = Intent(context, RuntimeService::class.java).setAction(action)
            if (command != null) intent.putExtra(EXTRA_COMMAND, command)
            context.startForegroundService(intent)
        }
    }
}
