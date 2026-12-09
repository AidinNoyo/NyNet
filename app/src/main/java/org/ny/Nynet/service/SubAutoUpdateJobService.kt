package org.ny.Nynet.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.ny.Nynet.data.NyNetRepository
import org.ny.Nynet.model.SubscriptionGroup
import org.ny.Nynet.network.SubscriptionFetcher

class SubAutoUpdateJobService : JobService() {
    companion object {
        private const val JOB_ID = 4201

        fun syncSchedule(context: Context, subs: List<SubscriptionGroup>) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            val enabledSubs = subs.filter { it.autoUpdateEnabled && it.url.isNotBlank() }
            if (enabledSubs.isEmpty()) {
                js.cancel(JOB_ID)
                return
            }
            val minHours = enabledSubs.minOf { it.autoUpdateIntervalHours.coerceIn(1, 72) }
            val intervalMs = (minHours * 3_600_000L).coerceAtLeast(15 * 60_000L)
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, SubAutoUpdateJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(intervalMs)
                .build()
            js.schedule(info)
        }

        suspend fun runDueUpdates(context: Context): List<String> {
            val repo = NyNetRepository(context.applicationContext)
            val now = System.currentTimeMillis()
            val updatedIds = mutableListOf<String>()
            val due = repo.subscriptions.value.filter { sub ->
                sub.autoUpdateEnabled &&
                    sub.url.isNotBlank() &&
                    now - sub.lastUpdatedMs >= sub.autoUpdateIntervalHours.coerceIn(1, 72) * 3_600_000L
            }
            for (sub in due) {
                SubscriptionFetcher.fetch(sub.url, sub.id, sub.name).onSuccess { res ->
                    repo.upsertSubscription(res.group, res.configs)
                    updatedIds.add(sub.id)
                }
            }
            return updatedIds
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        scope.launch {
            try {
                runDueUpdates(applicationContext)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        scope.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
