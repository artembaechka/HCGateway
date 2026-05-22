package dev.baechka.hcgateway.data.local

import android.content.Context
import android.content.SharedPreferences

class SyncPreferences(context: Context) {
    private val sharedPreferences: SharedPreferences =
        context.getSharedPreferences("sync_prefs", Context.MODE_PRIVATE)

    fun saveLastSyncTime(timestamp: Long) {
        sharedPreferences.edit().putLong(KEY_LAST_SYNC_TIME, timestamp).apply()
    }

    fun getLastSyncTime(): Long? {
        val time = sharedPreferences.getLong(KEY_LAST_SYNC_TIME, -1L)
        return if (time == -1L) null else time
    }

    // Время когда таймер воркера фактически отработал (начало doWork)
    fun saveLastWorkerRunTime(timestamp: Long) {
        sharedPreferences.edit().putLong(KEY_LAST_WORKER_RUN_TIME, timestamp).apply()
    }

    fun getLastWorkerRunTime(): Long? {
        val time = sharedPreferences.getLong(KEY_LAST_WORKER_RUN_TIME, -1L)
        return if (time == -1L) null else time
    }

    // Время последней успешной отправки данных на сервер
    fun saveLastSuccessfulUploadTime(timestamp: Long) {
        sharedPreferences.edit().putLong(KEY_LAST_SUCCESSFUL_UPLOAD_TIME, timestamp).apply()
    }

    fun getLastSuccessfulUploadTime(): Long? {
        val time = sharedPreferences.getLong(KEY_LAST_SUCCESSFUL_UPLOAD_TIME, -1L)
        return if (time == -1L) null else time
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_AUTO_SYNC_ENABLED, enabled).apply()
    }

    fun isAutoSyncEnabled(): Boolean {
        return sharedPreferences.getBoolean(KEY_AUTO_SYNC_ENABLED, false)
    }

    fun saveServerUrl(url: String) {
        sharedPreferences.edit().putString(KEY_SERVER_URL, url).apply()
    }

    fun getServerUrl(): String? {
        return sharedPreferences.getString(KEY_SERVER_URL, null)
    }

    companion object {
        private const val KEY_LAST_SYNC_TIME = "last_sync_time"
        private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_LAST_WORKER_RUN_TIME = "last_worker_run_time"
        private const val KEY_LAST_SUCCESSFUL_UPLOAD_TIME = "last_successful_upload_time"
    }
}
