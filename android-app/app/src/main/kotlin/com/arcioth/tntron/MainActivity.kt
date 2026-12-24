package com.arcioth.tntron

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.view.WindowCompat
import com.arcioth.tntron.core.Device
import com.arcioth.tntron.ui.App
import com.arcioth.tntron.ui.Edges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), Window {
    private val hub by lazy { Hub.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The window starts black, so Android's clock and buttons start light. The designs draw behind them and say when it is bright there.
        SystemBarStyle.dark(Color.TRANSPARENT).let { enableEdgeToEdge(it, it) }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        upright(resources.configuration)
        hub.window = this
        // Without music to show, the first thing to see is the list with its key to allow it.
        if (savedInstanceState == null && hub.state.needsMusic && !hub.state.link.known && hub.state.pages.isEmpty()) hub.state.go("lib")
        onBackPressedDispatcher.addCallback(this) { if (!hub.state.back()) moveTaskToBack(true) }
        setContent {
            val st = hub.state
            val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues(); val way = LocalLayoutDirection.current
            Box(Modifier.fillMaxSize().imePadding()) {
                App(st, hub, Edges(bars.calculateTopPadding(), bars.calculateBottomPadding(), bars.calculateLeftPadding(way), bars.calculateRightPadding(way)), isSystemInDarkTheme()) { top, bottom ->
                    WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = top; isAppearanceLightNavigationBars = bottom }
                }
            }
            // Pictures are only asked for while something moves.
            val lively by remember { derivedStateOf { st.moving != "off" && st.now.let { it.playing || it.beat > 0f || it.bands.any { b -> b > 0f } } } }
            LaunchedEffect(lively) { while (lively) { withFrameNanos { hub.move() }; delay(24) } }
        }
    }

    override fun onStart() { super.onStart(); hub.seen(true) }
    override fun onStop() { super.onStop(); hub.seen(false) }
    override fun onDestroy() { if (hub.window === this) hub.window = null; super.onDestroy() }
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); upright(newConfig); hub.wallpaper() }

    /** The designs for phones are made for an upright screen. A folding phone is one or the other, depending on how it is held. */
    private fun upright(c: Configuration) { requestedOrientation = if (c.smallestScreenWidthDp < 600) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }

    /** The volume keys belong to the player that is on the screen. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val d = when (e.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> 4; KeyEvent.KEYCODE_VOLUME_DOWN -> -4; else -> 0 }
        if (d == 0 || hub.state.device != Device.PC || !hub.state.link.connected) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) { hub.pc.step(d); hub.toast("${hub.state.link.label}: ${hub.state.pc.volume} %") }
        return true
    }

    // ------------------------------------------------------------ what needs a question to the person

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Android stops showing its question after two refusals; then only its settings page helps. */
    private fun settings() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private var asked = 0L
    private val music = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hub.library.allowed()) hub.scan() else if (System.currentTimeMillis() - asked < 400) settings()
    }
    override fun askMusic() { asked = System.currentTimeMillis(); music.launch(hub.library.permissions) }

    private val bluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hub.pc.paired(); if (!ok && System.currentTimeMillis() - asked < 400) settings()
    }
    override fun askBluetooth() { if (Build.VERSION.SDK_INT >= 31) { asked = System.currentTimeMillis(); bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) } }

    private val sounds = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        if (hub.streaming.records && got[Manifest.permission.RECORD_AUDIO] == false) hub.toast("Without the microphone permission only tntron's music is heard")
        capture()
    }
    private val screen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val d = r.data; if (r.resultCode == Activity.RESULT_OK && d != null) hub.streaming.go(r.resultCode, d) }
    private fun capture() = screen.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    override fun askCapture() {
        val need = buildList { if (hub.streaming.records) add(Manifest.permission.RECORD_AUDIO); if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }.filter { !has(it) }
        if (need.isEmpty()) capture() else sounds.launch(need.toTypedArray())
    }

    private var going: List<Uri> = emptyList()
    private val deleting = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) hub.deleted(going) }
    override fun askDelete(songs: List<Uri>) { if (Build.VERSION.SDK_INT >= 30) { going = songs; deleting.launch(IntentSenderRequest.Builder(MediaStore.createDeleteRequest(contentResolver, songs).intentSender).build()) } }

    private val file = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) hub.scope.launch {
            val (name, data) = withContext(Dispatchers.IO) {
                val n = contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: ""
                n to runCatching { contentResolver.openInputStream(u)?.use { s -> s.readBytes() } }.getOrNull()
            }
            if (data == null) hub.toast("The file cannot be opened") else hub.imported(name, data)
        }
    }
    override fun pickFile() = file.launch(arrayOf("*/*"))

    private val folder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) hub.folderOpened(u) }
    override fun pickFolder() = folder.launch(null)
}
