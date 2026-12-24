package com.arcioth.tntron.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.arcioth.tntron.Hub
import com.arcioth.tntron.MainActivity
import com.arcioth.tntron.R
import com.arcioth.tntron.core.*
import com.arcioth.tntron.ui.Cover
import com.arcioth.tntron.ui.WidgetArt
import com.arcioth.tntron.ui.coverOf
import com.arcioth.tntron.ui.paletteFor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What plays, with play and next, on the home screen. It looks like the design the app has right now. */
class PlayerWidget : AppWidgetProvider() {
    override fun onReceive(c: Context, i: Intent) {
        val what = i.action ?: ""
        if (what != TOGGLE && what != NEXT) { super.onReceive(c, i); return }
        val hub = Hub.get(c); val wait = goAsync()
        hub.scope.launch {
            try {
                hub.ready()
                note = if (hub.state.device == Device.PC && !hub.pc.reach()) "${hub.state.link.label} does not answer" else ""
                if (note.isEmpty()) { if (what == TOGGLE) hub.toggle() else hub.next(); delay(700) }
                update(hub.app, hub)
                delay(200)
            } finally { wait.finish() }
        }
    }

    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = later(c)
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, options: Bundle) = later(c)

    private fun later(c: Context) {
        val hub = Hub.get(c); val wait = goAsync()
        hub.scope.launch { try { hub.ready(); draw(hub) } finally { wait.finish() } }
    }

    companion object {
        private const val TOGGLE = "com.arcioth.tntron.TOGGLE"
        private const val NEXT = "com.arcioth.tntron.NEXT"
        private val main = Handler(Looper.getMainLooper())
        private var job: Job? = null
        /** Said instead of the artist when something did not work. */
        private var note = ""

        /** Called whenever something on it could have changed; several changes at once become one new picture. */
        fun update(app: Application, hub: Hub) {
            if (ids(app).isEmpty()) return
            main.removeCallbacksAndMessages(null)
            main.postDelayed({ job?.cancel(); job = hub.scope.launch { draw(hub) } }, 120)
        }

        private fun ids(c: Context): IntArray = AppWidgetManager.getInstance(c)?.getAppWidgetIds(ComponentName(c, PlayerWidget::class.java)) ?: IntArray(0)

        private suspend fun draw(hub: Hub) {
            val m = AppWidgetManager.getInstance(hub.app) ?: return
            val ids = ids(hub.app); if (ids.isEmpty()) return
            val design = hub.state.design ?: return
            val n = hub.state.now; val s = n.song
            val cover = s?.let { hub.art.ready(it, false) ?: hub.art.load(it, false) }
            // For a real picture the small one of the lists is too coarse.
            val sharp = if (s != null && design.skin.family != "pixel" && cover?.art != null) hub.art.ready(s, true) ?: hub.art.load(s, true) else cover
            val night = hub.app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val d = hub.app.resources.displayMetrics.density
            // Titles keep their size when the phone's text is set to huge; the plain text below them grows.
            val density = Density(d, hub.app.resources.configuration.fontScale.coerceIn(.85f, 1.3f))
            val art = WidgetArt(design, paletteFor(hub.state, com.arcioth.tntron.ui.Skin(design.skin).tone, cover?.tint, night), density, TextMeasurer(createFontFamilyResolver(hub.app), density, LayoutDirection.Ltr))
            for (id in ids) {
                val o = m.getAppWidgetOptions(id)
                val sizes: List<SizeF> = if (Build.VERSION.SDK_INT >= 31) @Suppress("DEPRECATION") (o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES) ?: emptyList()) else emptyList()
                val upright = SizeF(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320).coerceAtLeast(110).toFloat(), o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 84).coerceAtLeast(48).toFloat())
                val v = if (Build.VERSION.SDK_INT >= 31 && sizes.isNotEmpty()) RemoteViews(sizes.distinct().take(4).associateWith { views(hub, art, sharp ?: cover, it) }) else {
                    val flat = SizeF(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 320).coerceAtLeast(110).toFloat(), o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 84).coerceAtLeast(48).toFloat())
                    if (flat == upright) views(hub, art, sharp ?: cover, upright) else RemoteViews(views(hub, art, sharp ?: cover, flat), views(hub, art, sharp ?: cover, upright))
                }
                m.updateAppWidget(id, v)
            }
        }

        private fun views(hub: Hub, art: WidgetArt, c0: Cover?, size: SizeF): RemoteViews {
            val app = hub.app; val n = hub.state.now; val s = n.song
            val p = art.plan(size.width, size.height)
            val v = RemoteViews(app.packageName, if (p.top) R.layout.widget_square else if (p.tall) R.layout.widget_tall else R.layout.widget_low)
            v.setInt(android.R.id.background, "setColorFilter", art.ink.ground)
            val c = c0 ?: coverOf("", null, Pixels.blank("tntron"))
            // Nothing bigger than needed: pictures travel to the home screen with every change.
            val less = (210f / size.height).coerceAtMost(1f)
            if (p.cover > 0) v.setImageViewBitmap(R.id.cover, (if (p.top) art.top(c, size.width, (size.height - 90f).coerceAtLeast(30f)) else art.cover(c, p.cover * less, size.height * less)).asAndroidBitmap())
            v.setViewVisibility(R.id.cover, if (p.cover > 0) View.VISIBLE else View.GONE)
            val title = s?.title ?: if (hub.state.device == Device.PC && !hub.state.link.connected) hub.state.link.label else "tntron"
            val sub = note.ifEmpty { s?.artist?.ifEmpty { null } ?: if (s == null) (if (hub.state.device == Device.PC) "Nothing is playing there" else "Tap play for your music") else "" }
            v.setImageViewBitmap(R.id.title, art.title(title, p.room.coerceAtLeast(48f), p.tall && !p.top).asAndroidBitmap())
            // Two keys are all that fits into the smallest one.
            if (!p.tall) v.setViewVisibility(R.id.words, if (p.room < 60) View.GONE else View.VISIBLE)
            v.setContentDescription(R.id.title, if (s != null && s.artist.isNotEmpty()) "$title by ${s.artist}" else title)
            v.setTextViewText(R.id.artist, sub); v.setTextColor(R.id.artist, art.ink.muted)
            v.setViewVisibility(R.id.artist, if (p.top && note.isEmpty() && size.height < 190) View.GONE else if (sub.isEmpty()) if (p.tall && !p.top) View.INVISIBLE else View.GONE else View.VISIBLE)
            for ((id, icon, hot) in listOf(Triple(R.id.play, if (n.playing) "pause" else "play", true), Triple(R.id.next, "next", false))) {
                v.setImageViewBitmap(id, art.key(icon, hot, if (p.tall && !p.top) 64f else 56f).asAndroidBitmap())
                v.setInt(id, "setBackgroundColor", art.field(hot))
                v.setContentDescription(id, when (icon) { "play" -> "Play"; "pause" -> "Pause"; else -> "Next song" })
                v.setOnClickPendingIntent(id, PendingIntent.getBroadcast(app, if (hot) 11 else 12, Intent(app, PlayerWidget::class.java).setAction(if (hot) TOGGLE else NEXT), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            v.setOnClickPendingIntent(R.id.widget, PendingIntent.getActivity(app, 13, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return v
        }
    }
}
