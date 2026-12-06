package one.inbox.daily

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.Binds
import dagger.Module
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import one.inbox.MainActivity
import one.inbox.R
import one.inbox.data.settings.SettingsStore
import one.inbox.summary.CatchUpOutcome
import one.inbox.summary.CatchUpRepository
import one.inbox.summary.MSG_SUMMARY_FAILED
import java.time.ZonedDateTime
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** Runs the catch-up at the owner's chosen time each day. */
interface DailyScheduler {
    /** Starts (or moves) the daily run, replacing any pending one. */
    fun schedule(minuteOfDay: Int)

    /** From inside a run: queues tomorrow's, after the current one finishes. */
    fun scheduleNext(minuteOfDay: Int)

    fun cancel()
}

private const val WORK_NAME = "daily_catch_up"

/**
 * One-time work re-queued by each run, so it lands at the same clock time every day (a periodic
 * request drifts, and can't follow a time change or daylight saving).
 */
class WorkManagerDailyScheduler @Inject constructor(@ApplicationContext private val context: Context) : DailyScheduler {
    private fun request(minuteOfDay: Int) = OneTimeWorkRequestBuilder<DailyCatchUpWorker>()
        .setInitialDelay(delayUntilNext(ZonedDateTime.now(), minuteOfDay))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()

    override fun schedule(minuteOfDay: Int) {
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request(minuteOfDay))
    }

    override fun scheduleNext(minuteOfDay: Int) {
        // APPEND, not REPLACE: replacing would cancel the run that's calling this.
        WorkManager.getInstance(context)
            .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request(minuteOfDay))
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DailyModule {
    @Binds
    abstract fun dailyScheduler(impl: WorkManagerDailyScheduler): DailyScheduler
}

class DailyCatchUpWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun catchUp(): CatchUpRepository
        fun settings(): SettingsStore
        fun scheduler(): DailyScheduler
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        val settings = deps.settings()
        if (!settings.dailyCatchUp.first()) return Result.success()
        // Tomorrow's first, so nothing below can end the daily chain.
        deps.scheduler().scheduleNext(settings.dailyCatchUpMinutes.first())
        val outcome = try {
            deps.catchUp().run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CatchUpOutcome.Failed(MSG_SUMMARY_FAILED)
        }
        noticeFor(outcome)?.let { CatchUpNotifications.post(applicationContext, it) }
        return Result.success()
    }
}

object CatchUpNotifications {
    private const val CHANNEL_ID = "daily_catch_up"
    private const val NOTIFICATION_ID = 1

    /** Set on the launch intent: the notification opens Catch-up. */
    const val EXTRA_OPEN_CATCH_UP = "one.inbox.OPEN_CATCH_UP"

    fun post(context: Context, notice: CatchUpNotice) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Daily catch-up", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_CATCH_UP, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }
}
