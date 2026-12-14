package org.lineageos.pcdiagnostics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemProperties
import android.provider.Settings
import android.util.Log
import java.security.MessageDigest
import kotlinx.coroutines.delay

/** What the guard does on a boot: note the ID, or give the person a fresh registration. */
enum class GuardAction { RECORD, RESET }

/**
 * After an update, notices that the device ID (GSF) of the person is not the one recorded before and, once for that
 * build, runs the same reset as the Google certification page's button, then says so in a notification.
 *
 * The signal is the ID itself: Google exposes no readable certification flag to other apps, and the ID is what the
 * certification is registered against, so an ID that changed or vanished across an update is the loss. Only a hash of
 * the ID is kept (in this app's own storage of the user), never the ID, and nothing is logged or sent.
 * Fresh installs and the first setup have no record, so they only record.
 */
class GoogleUpdateGuard(private val context: Context) {
    private val reader = GoogleCertificationReader(context)
    private val store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    suspend fun run() {
        if (!reader.isGoogleEdition() || !isUserSetUp()) return
        val build = readBuild()
        val hash = readIdHash()
        val action = decide(store.getString(KEY_BUILD, null), store.getString(KEY_HASH, null), build, hash)
        // The build is stored before the reset runs, so a crash or a reboot in the middle cannot run it twice.
        store.edit().putString(KEY_BUILD, build).apply()
        ACTIONS.getValue(action)(this, hash)
    }

    private fun isUserSetUp(): Boolean =
        Settings.Secure.getInt(context.contentResolver, Settings.Secure.USER_SETUP_COMPLETE, 0) != 0

    /** The ID can take a while to show after boot: Play services has to start for this user first. */
    private suspend fun readIdHash(): String? {
        repeat(WAIT_READS) {
            reader.readIds().own.value?.let { return sha256(it) }
            delay(WAIT_MILLIS)
        }
        return null
    }

    private fun record(hash: String?) {
        hash?.let { store.edit().putString(KEY_HASH, it).apply() }
    }

    private suspend fun reset(@Suppress("UNUSED_PARAMETER") hash: String?) {
        Log.i(TAG, "the device ID changed with the update: resetting Google data")
        GoogleDataReset(context).reset()
        post()
    }

    private fun post() {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.google_guard_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.notify(
            NOTIFICATION_ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(context.getString(R.string.google_guard_title))
                .setContentText(context.getString(R.string.google_guard_text))
                .setStyle(Notification.BigTextStyle().bigText(context.getString(R.string.google_guard_text)))
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        private const val TAG = "PcDiagnostics"
        private const val STORE = "google_update_guard"
        private const val KEY_BUILD = "build"
        private const val KEY_HASH = "id_hash"
        private const val CHANNEL = "google_update_guard"
        private const val NOTIFICATION_ID = 331
        private const val WAIT_READS = 24
        private const val WAIT_MILLIS = 5_000L

        private val ACTIONS: Map<GuardAction, suspend GoogleUpdateGuard.(String?) -> Unit> = mapOf(
            GuardAction.RECORD to { hash -> record(hash) },
            GuardAction.RESET to { hash -> reset(hash) },
        )

        /**
         * Reset only when there is a record of an earlier build with an ID, the build is another one, and the ID now
         * is not that one (changed, or missing after the wait). Everything else records.
         */
        fun decide(storedBuild: String?, storedHash: String?, build: String, hash: String?): GuardAction = when {
            storedBuild == null || storedHash == null -> GuardAction.RECORD
            storedBuild == build -> GuardAction.RECORD
            hash == storedHash -> GuardAction.RECORD
            else -> GuardAction.RESET
        }

        /** The fingerprint is the same for every build of a tree, so the build date tells the builds apart. */
        fun readBuild(): String = "${Build.FINGERPRINT}:${SystemProperties.get("ro.system.build.date.utc", "")}"

        private fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
