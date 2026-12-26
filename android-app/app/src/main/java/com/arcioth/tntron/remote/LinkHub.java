package com.arcioth.tntron.remote;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import org.json.JSONObject;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide owner of the link to the tntron host.
 *
 * The activity and the screen-stream service both need live host status, and a stream keeps
 * running while the activity is gone, so the client lives here instead of in the activity.
 * Listener callbacks and all mutating calls happen on the main thread; the overlay snapshot
 * and options may be read from any thread.
 */
public final class LinkHub implements TntronRemoteClient.Listener {
    /** Cover art is only ever shown small; cap it so it is cheap to upload as a GL texture. */
    private static final int MAX_COVER_PX = 640;

    public interface Listener extends TntronRemoteClient.Listener {
        void onCoverChanged(Bitmap cover);
    }

    private static final LinkHub INSTANCE = new LinkHub();

    public static LinkHub get() {
        return INSTANCE;
    }

    private final TntronRemoteClient client = new TntronRemoteClient(this);
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private boolean connected = false;
    private String connectionMessage = "";
    private JSONObject lastStatus = null;
    private HostUiStyle uiStyle = new HostUiStyle();
    private String styleFingerprint = "";
    private String coverTrackPath = "";
    private Bitmap cover = null;

    private volatile OverlayState overlayState = OverlayState.EMPTY;
    /** What this phone plays itself; shown on the stream instead of the PC while it is set. */
    private volatile OverlayState phoneState = null;
    private volatile StreamConfig.OverlayOptions overlayOptions = new StreamConfig().overlayOptions();
    private volatile float hostMusicGain = 1f;

    private LinkHub() {}

    public TntronRemoteClient getClient() {
        return client;
    }

    /** Registers a listener and replays the current link state to it. */
    public void addListener(Listener l) {
        if (l == null || listeners.contains(l)) return;
        listeners.add(l);
        if (connected || !connectionMessage.isEmpty()) l.onConnectionChanged(connected, connectionMessage);
        if (lastStatus != null) l.onStatus(lastStatus);
        l.onCoverChanged(cover);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public boolean hasListeners() {
        return !listeners.isEmpty();
    }

    /** Drops the host link (used once neither the activity nor a stream needs it). */
    public void shutdownLink() {
        client.shutdown();
        connected = false;
        rebuildOverlay();
    }

    public OverlayState getOverlayState() {
        OverlayState phone = phoneState;
        return phone != null ? phone : overlayState;
    }

    public void showPhone(OverlayState state) {
        phoneState = state;
    }

    public StreamConfig.OverlayOptions getOverlayOptions() {
        return overlayOptions;
    }

    public void setOverlayOptions(StreamConfig.OverlayOptions options) {
        if (options != null) overlayOptions = options;
    }

    public float getHostMusicGain() {
        return hostMusicGain;
    }

    public void setHostMusicVolumePercent(int percent) {
        hostMusicGain = Math.max(0, Math.min(150, percent)) / 100f;
    }

    @Override
    public void onConnectionChanged(boolean isConnected, String message) {
        connected = isConnected;
        connectionMessage = message == null ? "" : message;
        // Forget which track the cover belongs to so it is fetched again after a reconnect.
        if (!isConnected) coverTrackPath = "";
        rebuildOverlay();
        for (Listener l : listeners) l.onConnectionChanged(isConnected, connectionMessage);
    }

    @Override
    public void onStatus(JSONObject status) {
        lastStatus = status;

        JSONObject styleObj = status.optJSONObject("ui_style");
        if (styleObj != null) {
            String fp = styleObj.toString();
            if (!fp.equals(styleFingerprint)) {
                styleFingerprint = fp;
                uiStyle = HostUiStyle.fromJson(styleObj);
            }
        }

        String trackPath = status.optString("track_path", "");
        if (!trackPath.equals(coverTrackPath)) {
            coverTrackPath = trackPath;
            setCover(null);
            if (!trackPath.isEmpty()) fetchCover(trackPath);
        }

        rebuildOverlay();
        for (Listener l : listeners) l.onStatus(status);
    }

    private void fetchCover(String forTrackPath) {
        client.sendWith("get_cover", null, resp -> {
            // A later track change wins; drop a cover that arrives for the previous track.
            if (!forTrackPath.equals(coverTrackPath)) return;
            setCover(decodeCover(resp));
            rebuildOverlay();
        });
    }

    private void setCover(Bitmap bmp) {
        cover = bmp;
        for (Listener l : listeners) l.onCoverChanged(bmp);
    }

    private void rebuildOverlay() {
        overlayState = OverlayState.from(lastStatus, uiStyle, cover, connected);
    }

    private static Bitmap decodeCover(JSONObject resp) {
        if (resp == null || resp.isNull("cover_base64")) return null;
        String b64 = resp.optString("cover_base64", "");
        if (b64.isEmpty()) return null;
        try {
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            if (longest <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 1;
            while (longest / (opts.inSampleSize * 2) >= MAX_COVER_PX) opts.inSampleSize *= 2;
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bmp == null) return null;

            int side = Math.max(bmp.getWidth(), bmp.getHeight());
            if (side > MAX_COVER_PX) {
                float scale = MAX_COVER_PX / (float) side;
                bmp = Bitmap.createScaledBitmap(bmp,
                        Math.max(1, Math.round(bmp.getWidth() * scale)),
                        Math.max(1, Math.round(bmp.getHeight() * scale)), true);
            }
            return bmp;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }
}
