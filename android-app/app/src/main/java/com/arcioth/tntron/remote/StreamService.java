package com.arcioth.tntron.remote;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.View;

import com.arcioth.tntron.MainActivity;
import com.arcioth.tntron.R;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.IntentCompat;

import com.pedro.common.ConnectChecker;
import com.pedro.common.StreamingStatsReport;
import com.pedro.encoder.input.gl.render.filters.ViewFilterRender;
import com.pedro.encoder.input.sources.audio.AudioSource;
import com.pedro.encoder.input.sources.audio.InternalAudioSource;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.audio.MixAudioSource;
import com.pedro.encoder.input.sources.video.ScreenSource;
import com.pedro.library.generic.GenericStream;
import com.pedro.library.util.QueueAwareBitrateAdapter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Foreground service that streams the device screen with RootEncoder (RTMP / RTSP / SRT / UDP)
 * and composites the tntron scene onto it: the music mixed into the audio track, and the
 * now-playing card, lyrics, visualizer and reactive glow drawn over the picture.
 *
 * One service run is one stream: Android hands out a single-use screen-capture grant, so stopping
 * the stream releases the grant and ends the service.
 */
public final class StreamService extends Service implements ConnectChecker {
    public static final String ACTION_START = "com.arcioth.tntron.stream.START";
    public static final String ACTION_STOP = "com.arcioth.tntron.stream.STOP";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";

    /** Stream keys and the key for the PC live in a file that is left out of backups. */
    public static final String PREFS = "secret";
    private static final String CHANNEL_ID = "tntron_stream";
    private static final int NOTIFICATION_ID = 2627;
    private static final int RETRIES = 8;
    private static final long RETRY_DELAY_MS = 5000;
    private static final long LAN_LOOKUP_RETRY_MS = 5000;
    private static final int MIN_VIDEO_BITRATE = 400 * 1000;

    public enum State { IDLE, STARTING, CONNECTING, LIVE, RECONNECTING, FAILED }

    /** Immutable snapshot of the stream for the UI. */
    public static final class Status {
        public final State state;
        public final String message;
        /** State of the PC music relay; empty when the relay is off. */
        public final String music;
        public final int bitrateKbps;
        public final int fps;

        Status(State state, String message, String music, int bitrateKbps, int fps) {
            this.state = state;
            this.message = message;
            this.music = music;
            this.bitrateKbps = bitrateKbps;
            this.fps = fps;
        }

        public boolean isActive() {
            return state != State.IDLE && state != State.FAILED;
        }
    }

    public interface StatusListener {
        void onStreamStatus(Status status);
    }

    // Touched on the main thread only.
    private static Status current = new Status(State.IDLE, "", "", 0, 0);
    private static StatusListener statusListener;
    private static StreamService instance;

    public static Status getStatus() {
        return current;
    }

    public static boolean isActive() {
        return current.isActive();
    }

    /** Receives every later change; read {@link #getStatus()} for the state at registration time. */
    public static void setStatusListener(StatusListener listener) {
        statusListener = listener;
    }

    public static void clearStatusListener(StatusListener listener) {
        if (statusListener == listener) statusListener = null;
    }

    /** Asks a running stream to stop; does nothing when no stream is up. */
    public static void requestStop(Context context) {
        if (instance == null) return;
        context.startService(new Intent(context, StreamService.class).setAction(ACTION_STOP));
    }

    private static void publish(Status status) {
        current = status;
        if (statusListener != null) statusListener.onStreamStatus(status);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private GenericStream stream;
    private MediaProjection projection;
    private HostAudioRelay relay;
    /** Lowers the video bitrate when the uplink cannot keep up, and restores it when it can. */
    private QueueAwareBitrateAdapter bitrateAdapter;

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            // The user revoked capture from the system UI (or the device locked on newer Android).
            mainHandler.post(() -> {
                if (stream != null) finish("Screen capture ended", false);
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Screen stream", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shown while tntron is streaming your screen");
            nm.createNotificationChannel(channel);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_START.equals(action)) {
            if (stream == null) begin(intent);
        } else if (ACTION_STOP.equals(action)) {
            finish("Stream stopped", false);
        } else if (stream == null) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        teardown();
        if (current.isActive()) publish(new Status(State.IDLE, "Stream stopped", "", 0, 0));
        if (instance == this) instance = null;
        super.onDestroy();
    }

    private void begin(Intent intent) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        StreamConfig config = StreamConfig.load(prefs);
        LinkHub hub = LinkHub.get();
        hub.setOverlayOptions(config.overlayOptions());
        hub.setHostMusicVolumePercent(config.hostMusicVolume);

        // Capturing the microphone or internal audio needs RECORD_AUDIO; internal audio also needs Android 10.
        boolean canRecord = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        int deviceAudio = config.deviceAudio;
        if (!canRecord) deviceAudio = StreamConfig.DEVICE_AUDIO_OFF;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (deviceAudio == StreamConfig.DEVICE_AUDIO_INTERNAL) deviceAudio = StreamConfig.DEVICE_AUDIO_OFF;
            if (deviceAudio == StreamConfig.DEVICE_AUDIO_MIX) deviceAudio = StreamConfig.DEVICE_AUDIO_MIC;
        }
        boolean usesMic = deviceAudio == StreamConfig.DEVICE_AUDIO_MIC || deviceAudio == StreamConfig.DEVICE_AUDIO_MIX;

        publish(new Status(State.STARTING, "Starting", "", 0, 0));

        // The foreground service must be up (with the mediaProjection type) before the capture grant is redeemed.
        int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        if (usesMic) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification("Starting"), types);
        } catch (RuntimeException e) {
            finish("Android refused to start the capture service: " + describe(e), true);
            return;
        }

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
        Intent resultData = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent.class);
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            finish("Screen capture permission was not granted", true);
            return;
        }

        try {
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            MediaProjection mp = manager == null ? null : manager.getMediaProjection(resultCode, resultData);
            if (mp == null) {
                finish("Could not obtain screen capture", true);
                return;
            }
            projection = mp;

            List<StreamMusic> music = new ArrayList<>();
            if (config.hostMusic) {
                music.add(PhoneMusic.get());
                if (!prefs.getString("pc", "").isEmpty()) {
                    relay = new HostAudioRelay(StreamConfig.AUDIO_SAMPLE_RATE, StreamConfig.AUDIO_CHANNELS,
                            prefs.getString("pc_token", ""), this::onRelayState);
                    configureRelayEndpoints(relay);
                    music.add(relay);
                }
            }

            AudioSource deviceSource = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (deviceAudio == StreamConfig.DEVICE_AUDIO_INTERNAL) {
                    deviceSource = new InternalAudioSource(mp, null);
                } else if (deviceAudio == StreamConfig.DEVICE_AUDIO_MIX) {
                    deviceSource = new MixAudioSource(mp, null, MediaRecorder.AudioSource.DEFAULT);
                }
            }
            if (deviceAudio == StreamConfig.DEVICE_AUDIO_MIC) {
                deviceSource = new MicrophoneSource(MediaRecorder.AudioSource.DEFAULT);
            }

            ScreenSource screen = new ScreenSource(getApplicationContext(), mp, projectionCallback);
            GenericStream s = new GenericStream(getApplicationContext(), this, screen,
                    new TntronAudioSource(deviceSource, music.toArray(new StreamMusic[0])));
            stream = s;

            // MediaProjection only delivers frames when the screen changes; forcing a steady render
            // keeps the frame rate constant and lets the overlay animate over a still screen.
            int renderFps = Math.min(30, config.fps);
            s.getGlInterface().setForceRender(true, renderFps);

            boolean prepared = s.prepareVideo(config.longSide(), config.resolution,
                    config.bitrateKbps * 1000, config.fps, 2, config.portrait ? 90 : 0)
                    && s.prepareAudio(StreamConfig.AUDIO_SAMPLE_RATE, StreamConfig.AUDIO_CHANNELS == 2,
                    StreamConfig.AUDIO_BITRATE, usesMic, usesMic);
            if (!prepared) {
                finish("This device cannot encode " + config.frameWidth() + "x" + config.frameHeight()
                        + " at " + config.fps + " fps", true);
                return;
            }

            s.getStreamClient().setReTries(RETRIES);
            // Phones stream over uplinks that vary a lot; back the video bitrate off instead of
            // letting frames pile up (which YouTube reports as a stalled, buffering stream).
            int videoBitrate = config.bitrateKbps * 1000;
            int floor = Math.max(MIN_VIDEO_BITRATE, videoBitrate / 5);
            bitrateAdapter = new QueueAwareBitrateAdapter(videoBitrate + StreamConfig.AUDIO_BITRATE,
                    floor + StreamConfig.AUDIO_BITRATE, total -> {
                GenericStream live = stream;
                if (live != null && live.isStreaming()) {
                    live.setVideoBitrateOnFly(Math.max(floor, total - StreamConfig.AUDIO_BITRATE));
                }
            });
            s.setFpsListener(fps -> mainHandler.post(() -> {
                if (stream != null) publish(new Status(current.state, current.message, current.music, current.bitrateKbps, fps));
            }));
            s.startStream(config.endpoint());

            // Filters live in the GL session that startStream just created, so the overlay goes in after it.
            StreamOverlayView overlay = new StreamOverlayView(this, false);
            int frameW = config.frameWidth();
            int frameH = config.frameHeight();
            overlay.measure(View.MeasureSpec.makeMeasureSpec(frameW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(frameH, View.MeasureSpec.EXACTLY));
            overlay.layout(0, 0, frameW, frameH);
            ViewFilterRender overlayFilter = new ViewFilterRender();
            overlayFilter.setTargetFps(renderFps);
            overlayFilter.setView(overlay);
            s.getGlInterface().addFilter(overlayFilter);
        } catch (RuntimeException e) {
            finish("Could not start the stream: " + describe(e), true);
        }
    }

    /** The relay needs the host's TCP endpoint; over Bluetooth that has to be asked for first. */
    private void configureRelayEndpoints(HostAudioRelay target) {
        TntronRemoteClient client = LinkHub.get().getClient();
        if (client.getMode() == TntronRemoteClient.Mode.TCP) {
            target.setEndpoints(Collections.singletonList(client.getHost()), client.getPort());
        } else {
            lookUpLanEndpoints(target);
        }
    }

    private void lookUpLanEndpoints(HostAudioRelay target) {
        if (relay != target) return;
        LinkHub.get().getClient().sendWith("get_android_status", null, resp -> {
            if (relay != target) return;
            JSONObject bridge = resp == null ? null : resp.optJSONObject("android");
            if (bridge != null) {
                if (!bridge.optBoolean("lan_enabled", true)) {
                    setMusic("The PC's music needs the Wi-Fi link, which is off on the PC");
                } else {
                    List<String> ips = new ArrayList<>();
                    JSONArray arr = bridge.optJSONArray("lan_ips");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            String ip = arr.optString(i, "").trim();
                            if (!ip.isEmpty()) ips.add(ip);
                        }
                    }
                    if (!ips.isEmpty()) {
                        target.setEndpoints(ips, bridge.optInt("lan_port", 26263));
                        return;
                    }
                }
            }
            mainHandler.postDelayed(() -> lookUpLanEndpoints(target), LAN_LOOKUP_RETRY_MS);
        });
    }

    /** Called from the relay thread. */
    private void onRelayState(boolean receiving, String detail) {
        mainHandler.post(() -> {
            if (relay == null) return;
            if (receiving) {
                setMusic("With the PC's music");
            } else if (detail != null && detail.toLowerCase(java.util.Locale.ROOT).contains("auth")) {
                setMusic("The PC's music needs a link over Wi-Fi once");
            } else {
                setMusic("Without the PC's music: " + detail);
            }
        });
    }

    private void setMusic(String music) {
        if (stream == null) return;
        publish(new Status(current.state, current.message, music, current.bitrateKbps, current.fps));
    }

    private void setState(State state, String message) {
        publish(new Status(state, message, current.music, current.bitrateKbps, current.fps));
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && stream != null) nm.notify(NOTIFICATION_ID, buildNotification(message));
    }

    /** Releases the encoder, the relay and the capture grant. Safe to call more than once. */
    private void teardown() {
        mainHandler.removeCallbacksAndMessages(null);
        GenericStream s = stream;
        stream = null;
        relay = null;
        bitrateAdapter = null;
        if (s != null) {
            try {
                if (s.isStreaming()) s.stopStream();
            } catch (RuntimeException ignored) {
            }
            try {
                s.release();
            } catch (RuntimeException ignored) {
            }
        }
        MediaProjection mp = projection;
        projection = null;
        if (mp != null) {
            try {
                mp.stop();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void finish(String message, boolean failed) {
        teardown();
        publish(new Status(failed ? State.FAILED : State.IDLE, message, "", 0, 0));
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private Notification buildNotification(String text) {
        int immutable = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Intent open = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Intent stop = new Intent(this, StreamService.class).setAction(ACTION_STOP);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_stream)
                .setContentTitle("Streaming your screen")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, immutable))
                .addAction(0, "Stop", PendingIntent.getService(this, 1, stop, immutable))
                .build();
    }

    private static String describe(Throwable e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    // ConnectChecker — RootEncoder reports from its own threads, so everything hops to the main thread.

    @Override
    public void onConnectionStarted(@NonNull String url) {
        mainHandler.post(() -> {
            if (stream != null) setState(State.CONNECTING, "Connecting");
        });
    }

    @Override
    public void onConnectionSuccess() {
        mainHandler.post(() -> {
            if (stream != null) setState(State.LIVE, "Live");
        });
    }

    @Override
    public void onConnectionFailed(@NonNull String reason) {
        mainHandler.post(() -> {
            GenericStream s = stream;
            if (s == null) return;
            if (s.getStreamClient().reTry(RETRY_DELAY_MS, reason, null)) {
                setState(State.RECONNECTING, "Reconnecting: " + reason);
            } else {
                finish("Connection failed: " + reason, true);
            }
        });
    }

    @Override
    public void onDisconnect() {
        mainHandler.post(() -> {
            if (stream != null) finish("Disconnected", false);
        });
    }

    @Override
    public void onAuthError() {
        mainHandler.post(() -> {
            if (stream != null) finish("The server rejected the stream credentials", true);
        });
    }

    @Override
    public void onAuthSuccess() {
    }

    @Override
    public void onStreamingStats(@NonNull StreamingStatsReport report) {
        mainHandler.post(() -> {
            QueueAwareBitrateAdapter adapter = bitrateAdapter;
            if (stream != null && adapter != null) adapter.onStreamingStats(report);
        });
    }

    @Override
    public void onNewBitrate(long bitrate) {
        mainHandler.post(() -> {
            if (stream != null) {
                publish(new Status(current.state, current.message, current.music, (int) (bitrate / 1000), current.fps));
            }
        });
    }
}
