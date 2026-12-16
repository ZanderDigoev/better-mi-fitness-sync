package com.bettermifitness.sync.sync

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.bettermifitness.sync.data.MiSessionManager
import com.bettermifitness.sync.data.preferences.TokenStore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.mp.KoinPlatform

/** Shared one-time work queue for the tile and launcher shortcut. */
object ManualSyncWork {
    const val WORK_TAG = "mi_fitness_manual_sync_tag"
    private const val WORK_NAME = "mi_fitness_manual_sync"
    private const val TAG = "ManualSyncWork"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()
    private val logoutGeneration = AtomicLong()

    /** Capture the tap's account now; only the returned action may enqueue (after unlock). */
    fun prepare(context: Context): Runnable {
        val generation = logoutGeneration.get()
        val koin = KoinPlatform.getKoin()
        val tappedUserId = koin.get<MiSessionManager>().activeUserIdOrNull
        val tokenStore = koin.get<TokenStore>()
        // Observe only the saved account ID on cold start, never credentials before unlock.
        val coldAccount = if (tappedUserId == null && generation == 0L) {
            scope.async(start = CoroutineStart.UNDISPATCHED) { tokenStore.miUserId.first() }
        } else {
            null
        }
        val appContext = context.applicationContext
        return Runnable {
            scope.launch {
                try {
                    val userId = tappedUserId ?: coldAccount?.await()
                    if (!userId.isNullOrBlank()) {
                        queueMutex.withLock {
                            val storedUserId = tokenStore.miUserId.first()
                            if (generation == logoutGeneration.get() && userId == storedUserId) {
                                enqueue(appContext, userId)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Could not queue manual sync", e)
                }
            }
        }
    }

    private suspend fun enqueue(context: Context, userId: String) {
        val request = OneTimeWorkRequestBuilder<MiSyncWorker>()
            .setInputData(
                workDataOf(
                    MiSyncWorker.KEY_USER_INITIATED to true,
                    MiSyncWorker.KEY_EXPECTED_USER_ID to userId,
                ),
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(WORK_TAG)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
        // Pre-31 expedited work requires a foreground notification from the worker.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }
        // A previous account's retry must not consume this account's tap via KEEP.
        WorkManager.getInstance(context)
            .enqueueUniqueWork("${WORK_NAME}_$userId", ExistingWorkPolicy.KEEP, request.build())
            .await()
    }

    suspend fun cancelAll(context: Context) {
        // Invalidate taps that are still resolving credentials or waiting for the keyguard.
        logoutGeneration.incrementAndGet()
        try {
            queueMutex.withLock {
                WorkManager.getInstance(context).cancelAllWorkByTag(WORK_TAG).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not cancel manual sync", e)
        }
    }
}
