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
enum class GuardAction { RECORD, RESET, RETRY }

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
        ACTIONS.getValue(action)(this, build, hash)
    }

    /** The build is stored before anything else, so a crash or a reboot in the middle cannot run it twice. */
    private fun storeBuild(build: String) {
        store.edit().putString(KEY_BUILD, build).remove(KEY_TRIES).apply()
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

    private fun record(build: String, hash: String?) {
        storeBuild(build)
        hash?.let { store.edit().putString(KEY_HASH, it).apply() }
    }

    /**
     * An ID that could not be read is not a lost ID (the dump may have failed, Play services may be slow), so
     * nothing is reset and the build stays as it was: the next boot looks again. After [MAX_TRIES] boots of this
     * build the guard gives up and only records.
     */
    private fun retry(build: String) {
        val tries = store.getString(KEY_TRIES, null)?.removePrefix("$build|")?.toIntOrNull() ?: 0
        if (tries + 1 >= MAX_TRIES) return record(build, null)
        store.edit().putString(KEY_TRIES, "$build|${tries + 1}").apply()
    }

    private suspend fun reset(build: String) {
        storeBuild(build)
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
        private const val KEY_TRIES = "tries"
        private const val MAX_TRIES = 3
        private const val CHANNEL = "google_update_guard"
        private const val NOTIFICATION_ID = 331
        private const val WAIT_READS = 24
        private const val WAIT_MILLIS = 5_000L

        private val ACTIONS: Map<GuardAction, suspend GoogleUpdateGuard.(String, String?) -> Unit> = mapOf(
            GuardAction.RECORD to { build, hash -> record(build, hash) },
            GuardAction.RESET to { build, _ -> reset(build) },
            GuardAction.RETRY to { build, _ -> retry(build) },
        )

        /**
         * Reset only when there is a record of an earlier build with an ID, the build is another one, and an ID was
         * read now that is not the recorded one. A missing ID retries on a later boot. Everything else records.
         */
        fun decide(storedBuild: String?, storedHash: String?, build: String, hash: String?): GuardAction = when {
            storedBuild == null || storedHash == null -> GuardAction.RECORD
            storedBuild == build -> GuardAction.RECORD
            hash == null -> GuardAction.RETRY
            hash == storedHash -> GuardAction.RECORD
            else -> GuardAction.RESET
        }

        /** The fingerprint is the same for every build of a tree, so the build date tells the builds apart. */
        fun readBuild(): String = "${Build.FINGERPRINT}:${SystemProperties.get("ro.system.build.date.utc", "")}"

        private fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
