package com.example.authvault

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

private const val JOB = "monthly-backup-reminder"

class BackupReminder(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return Result.success()
        manager.createNotificationChannel(NotificationChannel(JOB, applicationContext.getString(R.string.reminders), NotificationManager.IMPORTANCE_LOW))
        val open = applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)
        val pending = open?.let {
            android.app.PendingIntent.getActivity(
                applicationContext,
                0,
                it,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
        manager.notify(
            17,
            NotificationCompat.Builder(applicationContext, JOB).setSmallIcon(R.drawable.vault_mark)
                .setContentTitle(applicationContext.getString(R.string.reminders)).setContentText(applicationContext.getString(R.string.reminder_body))
                .setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        )
        return Result.success()
    }
}

@Composable fun ReminderSetting() {
    val context = LocalContext.current
    val work = remember(context) { WorkManager.getInstance(context) }
    val jobs by remember(work) { work.getWorkInfosForUniqueWorkFlow(JOB) }.collectAsState(emptyList())
    val enabled = jobs.any { !it.state.isFinished }
    var denied by remember { mutableStateOf(false) }
    fun schedule() {
        work.enqueueUniquePeriodicWork(
            JOB,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BackupReminder>(30, TimeUnit.DAYS).setInitialDelay(30, TimeUnit.DAYS).build()
        )
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) schedule()
    }
    Toggle(tr(R.string.reminders), enabled) { on ->
        if (!on) {
            work.cancelUniqueWork(JOB)
        } else if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            schedule()
        }
    }
    if (denied) Text(tr(R.string.notifications_denied))
}
