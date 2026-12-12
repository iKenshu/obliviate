package io.github.ttvclient.app.home

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.tv.TvContract
import android.media.tv.TvContract.Channels
import android.media.tv.TvContract.PreviewPrograms
import android.media.tv.TvContract.WatchNextPrograms
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.api.SignedOutException
import io.github.ttvclient.api.planSync
import io.github.ttvclient.app.MainActivity
import io.github.ttvclient.app.R
import io.github.ttvclient.app.TtvApp
import io.github.ttvclient.app.player.VodProgress
import io.github.ttvclient.app.t
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Publishes followed live channels and unfinished VODs to the Android TV home screen (API 26+). */
object TvHome {
    private const val CHANNEL_KEY = "live"
    private const val MAX_LIVE = 20
    private const val THUMBNAIL_TTL_MS = 15 * 60_000L

    private val mutex = Mutex()

    suspend fun refresh(app: TtvApp) {
        if (Build.VERSION.SDK_INT < 26) return
        mutex.withLock {
            withContext(Dispatchers.IO) {
                // Some launchers ship without the TV provider, so a failure here must never reach the app.
                try {
                    publishLive(app)
                    publishResume(app)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("TvHome", "refresh failed", e)
                }
            }
        }
    }

    @RequiresApi(26)
    private suspend fun publishLive(app: TtvApp) {
        val live: List<LiveChannel> = if (app.session.account.value == null) emptyList() else try {
            app.helix.followedLive()
        } catch (e: SignedOutException) {
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TvHome", "live list unavailable, keeping the published one", e)
            return
        }
        val channelId = channelId(app)
        val stamp = System.currentTimeMillis() / THUMBNAIL_TTL_MS
        val shown = live.sortedByDescending { it.viewerCount }.take(MAX_LIVE)
        sync(app, PreviewPrograms.CONTENT_URI, shown.withIndex().associate { (i, c) ->
            c.userId to ContentValues().apply {
                put(PreviewPrograms.COLUMN_CHANNEL_ID, channelId)
                put(PreviewPrograms.COLUMN_TYPE, PreviewPrograms.TYPE_CHANNEL)
                put(PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID, c.userId)
                put(PreviewPrograms.COLUMN_TITLE, c.displayName)
                put(PreviewPrograms.COLUMN_SHORT_DESCRIPTION, c.title)
                put(PreviewPrograms.COLUMN_POSTER_ART_URI, "${c.thumbnail(640, 360)}?t=$stamp")
                put(PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, PreviewPrograms.ASPECT_RATIO_16_9)
                put(PreviewPrograms.COLUMN_LIVE, 1)
                put(PreviewPrograms.COLUMN_WEIGHT, shown.size - i)
                put(PreviewPrograms.COLUMN_INTENT_URI, launch(app, "live/${c.login}") { putExtra("channel", c.login) })
            }
        })
    }

    @RequiresApi(26)
    private fun publishResume(app: TtvApp) {
        val resume: List<VodProgress.Resume> = if (app.settings.showResume) app.vodProgress.recent() else emptyList()
        sync(app, WatchNextPrograms.CONTENT_URI, resume.associate { r ->
            r.video.id to ContentValues().apply {
                put(WatchNextPrograms.COLUMN_TYPE, WatchNextPrograms.TYPE_CLIP)
                put(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, r.video.id)
                put(WatchNextPrograms.COLUMN_TITLE, r.video.title)
                put(WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, r.channel.displayName)
                r.video.thumbnail(640, 360)?.let { put(WatchNextPrograms.COLUMN_POSTER_ART_URI, it) }
                put(WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, WatchNextPrograms.ASPECT_RATIO_16_9)
                put(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, r.entry.positionMs.toInt())
                put(WatchNextPrograms.COLUMN_DURATION_MILLIS, r.entry.durationMs.toInt())
                put(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, r.watchedAt)
                put(WatchNextPrograms.COLUMN_INTENT_URI, launch(app, "vod/${r.video.id}") { putExtra("vod", r.video.id) })
            }
        })
    }

    /** Updating in place keeps the cards the viewer removed from coming back. */
    private fun sync(context: Context, uri: Uri, wanted: Map<String, ContentValues>) {
        val resolver = context.contentResolver
        val projection = arrayOf(PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID, BaseColumns._ID)
        // The provider only returns this app's rows and rejects selections from ordinary apps.
        val existing = resolver.query(uri, projection, null, null, null)?.use { c ->
            buildList<Pair<String?, Long>> { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) }
        } ?: return
        val plan = planSync(existing, wanted.keys)
        plan.delete.forEach { resolver.delete(ContentUris.withAppendedId(uri, it), null, null) }
        for ((key, values) in wanted) {
            val id = plan.keep[key]
            if (id == null) resolver.insert(uri, values)
            else resolver.update(ContentUris.withAppendedId(uri, id), values, null, null)
        }
    }

    @RequiresApi(26)
    private fun channelId(context: Context): Long {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(Channels.COLUMN_TYPE, Channels.TYPE_PREVIEW)
            put(Channels.COLUMN_INTERNAL_PROVIDER_ID, CHANNEL_KEY)
            put(Channels.COLUMN_DISPLAY_NAME, t(R.string.home_channel_live))
            put(Channels.COLUMN_APP_LINK_INTENT_URI, launch(context, "home") {})
        }
        val projection = arrayOf(Channels.COLUMN_INTERNAL_PROVIDER_ID, BaseColumns._ID)
        val found = resolver.query(Channels.CONTENT_URI, projection, null, null, null)?.use { c ->
            generateSequence { if (c.moveToNext()) c.getString(0) to c.getLong(1) else null }
                .firstOrNull { it.first == CHANNEL_KEY }?.second
        }
        if (found != null) {
            resolver.update(TvContract.buildChannelUri(found), values, null, null)
            return found
        }
        val id = ContentUris.parseId(checkNotNull(resolver.insert(Channels.CONTENT_URI, values)))
        resolver.openOutputStream(TvContract.buildChannelLogoUri(id))?.use { logo(context).compress(Bitmap.CompressFormat.PNG, 100, it) }
        TvContract.requestChannelBrowsable(context, id)
        return id
    }

    private fun logo(context: Context): Bitmap {
        val bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        checkNotNull(context.getDrawable(R.drawable.banner)).apply { setBounds(0, 35, 160, 125) }.draw(Canvas(bitmap))
        return bitmap
    }

    private fun launch(context: Context, path: String, extras: Intent.() -> Unit): String =
        Intent(context, MainActivity::class.java)
            .setData(Uri.parse("obliviate://$path"))
            // A fresh task, so a card opens its stream even when the app is already running.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .apply(extras)
            .toUri(Intent.URI_INTENT_SCHEME)
}
