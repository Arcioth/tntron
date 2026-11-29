package com.arcioth.tntron.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Renders the on-stream overlay exactly the way the stream filter does (measure, layout, draw onto
 * a canvas of the frame size) and checks that each layer shows up where it should and nowhere else.
 * Also writes full renders to {@code build/overlay-preview/} so the look can be inspected.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StreamOverlayViewTest {
    private static final int W = 720;
    private static final int H = 1280;

    private static void feed(boolean connected, String state, String lyric, double band) throws Exception {
        StringBuilder bands = new StringBuilder();
        for (int i = 0; i < 16; i++) bands.append(i == 0 ? "" : ",").append(band);
        LinkHub hub = LinkHub.get();
        hub.onConnectionChanged(connected, "test");
        hub.onStatus(new JSONObject("{\"state\":\"" + state + "\",\"title\":\"Night Drive (Extended Mix)\","
                + "\"artist\":\"Aoi Hoshino\",\"album\":\"Neon Skyline\",\"track_path\":\"\","
                + "\"lyric\":\"" + lyric + "\",\"lyric_translated\":\"" + (lyric.isEmpty() ? "" : "Trajet de minuit sous les néons") + "\","
                + "\"lyrics_window\":[\"> " + lyric + "\",\"  And the city hums along\"],"
                + "\"bands\":[" + bands + "],\"beat\":0.8,\"position\":72.0,\"duration\":215.0,\"speed\":1.0}"));
    }

    private static StreamConfig.OverlayOptions layers(boolean card, boolean lyrics, boolean viz, boolean fx, boolean top) {
        return new StreamConfig.OverlayOptions(card, lyrics, viz, fx, top);
    }

    /** Draws enough frames for the eased values (band levels, lyric fade-in) to settle. */
    private static Bitmap render(int w, int h, StreamConfig.OverlayOptions options) throws Exception {
        LinkHub.get().setOverlayOptions(options);
        StreamOverlayView view = new StreamOverlayView(RuntimeEnvironment.getApplication(), false);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        for (int frame = 0; frame < 20; frame++) {
            bitmap.eraseColor(Color.TRANSPARENT);
            view.draw(canvas);
            Thread.sleep(20);
        }
        return bitmap;
    }

    /** Number of pixels in the rectangle that the overlay painted (alpha above a faint threshold). */
    private static int painted(Bitmap b, int x0, int y0, int x1, int y1) {
        int count = 0;
        for (int y = Math.max(0, y0); y < Math.min(b.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(b.getWidth(), x1); x++) {
                if (Color.alpha(b.getPixel(x, y)) > 24) count++;
            }
        }
        return count;
    }

    @Test
    public void drawsNothingWhenEveryLayerIsOff() throws Exception {
        feed(true, "playing", "Midnight drive", 1.0);
        Bitmap b = render(W, H, layers(false, false, false, false, false));
        assertEquals(0, painted(b, 0, 0, W, H));
    }

    @Test
    public void nowPlayingCardSitsAtTheChosenEdge() throws Exception {
        feed(true, "playing", "", 1.0);
        Bitmap bottom = render(W, H, layers(true, false, false, false, false));
        assertTrue("card body is drawn near the bottom-left", Color.alpha(bottom.getPixel(274, 1221)) > 180);
        assertEquals("nothing above the card", 0, painted(bottom, 0, 0, W, 1150));
        assertEquals("nothing to the right of the card", 0, painted(bottom, 560, 1150, W, H));

        Bitmap top = render(W, H, layers(true, false, false, false, true));
        assertTrue("card body is drawn near the top-left", Color.alpha(top.getPixel(274, 58)) > 180);
        assertEquals("nothing below the card", 0, painted(top, 0, 130, W, H));
    }

    @Test
    public void nowPlayingCardHidesWithoutATrack() throws Exception {
        feed(false, "playing", "", 1.0);
        Bitmap b = render(W, H, layers(true, false, false, false, false));
        assertEquals(0, painted(b, 0, 0, W, H));
    }

    @Test
    public void visualizerFollowsTheBandLevels() throws Exception {
        feed(true, "playing", "", 1.0);
        Bitmap loud = render(W, H, layers(false, false, true, false, false));
        assertTrue("full bands reach high into the strip", painted(loud, 0, 1160, W, 1180) > 500);
        assertEquals("the strip stays within a tenth of the frame", 0, painted(loud, 0, 0, W, 1140));

        feed(true, "paused", "", 1.0);
        Bitmap paused = render(W, H, layers(false, false, true, false, false));
        assertEquals("bars drop when playback pauses", 0, painted(paused, 0, 1160, W, 1180));
        assertTrue("idle bars remain at the edge", painted(paused, 0, 1262, W, 1276) > 100);

        feed(true, "playing", "", 1.0);
        Bitmap flipped = render(W, H, layers(false, false, true, false, true));
        assertTrue("anchored to the top, bars grow downward", painted(flipped, 0, 100, W, 120) > 500);
        assertEquals(0, painted(flipped, 0, 140, W, H));
    }

    @Test
    public void lyricsAppearOnlyWhileALineIsActive() throws Exception {
        feed(true, "playing", "Midnight drive", 1.0);
        Bitmap withLine = render(W, H, layers(false, true, false, false, false));
        assertTrue("lyric block is drawn near the bottom", painted(withLine, 0, 1100, W, H) > 2000);
        assertEquals("nothing in the upper frame", 0, painted(withLine, 0, 0, W, 1000));

        feed(true, "playing", "", 1.0);
        Bitmap noLine = render(W, H, layers(false, true, false, false, false));
        assertEquals(0, painted(noLine, 0, 0, W, H));
    }

    @Test
    public void lyricsStackAboveTheCardInPortraitAndSitBesideItInLandscape() throws Exception {
        feed(true, "playing", "Midnight drive", 1.0);
        Bitmap portrait = render(W, H, layers(true, true, false, false, false));
        assertTrue("lyrics above the card", painted(portrait, 24, 1020, W - 24, 1160) > 2000);

        Bitmap landscape = render(H, W, layers(true, true, false, false, false));
        assertTrue("lyrics to the right of the card", painted(landscape, 560, 560, 1250, 710) > 2000);
        assertEquals("the space above the card stays clear", 0, painted(landscape, 0, 0, 530, 540));
    }

    @Test
    public void bassGlowIsStrongestAtTheAnchoredEdgeAndLeavesTheCentreClear() throws Exception {
        feed(true, "playing", "", 1.0);
        Bitmap b = render(W, H, layers(false, false, false, true, false));
        int bottomEdge = Color.alpha(b.getPixel(W / 2, H - 2));
        int topEdge = Color.alpha(b.getPixel(W / 2, 1));
        assertTrue("glow at the anchored edge (" + bottomEdge + ")", bottomEdge > 90);
        assertTrue("fainter glow at the far edge (" + topEdge + " vs " + bottomEdge + ")", topEdge > 20 && topEdge < bottomEdge);
        assertEquals("the middle of the picture is untouched", 0, Color.alpha(b.getPixel(W / 2, H / 2)));
    }

    @Test
    public void writesPreviewRenders() throws Exception {
        feed(true, "playing", "Midnight drive, neon sky above", 0.0);
        // A spectrum with some shape instead of a flat line.
        StringBuilder bands = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            bands.append(i == 0 ? "" : ",").append(0.25 + 0.7 * Math.abs(Math.sin(0.6 + i * 0.55)) * (1.0 - i / 28.0));
        }
        LinkHub.get().onStatus(new JSONObject("{\"state\":\"playing\",\"title\":\"Night Drive (Extended Mix)\","
                + "\"artist\":\"Aoi Hoshino\",\"album\":\"Neon Skyline\",\"track_path\":\"\","
                + "\"lyric\":\"Midnight drive, neon sky above\",\"lyric_translated\":\"Trajet de minuit sous les néons\","
                + "\"lyrics_window\":[\"> Midnight drive, neon sky above\",\"  And the city hums along\"],"
                + "\"bands\":[" + bands + "],\"beat\":0.6,\"position\":72.0,\"duration\":215.0,\"speed\":1.0}"));

        File dir = new File("build/overlay-preview");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        Bitmap portrait = save(render(W, H, layers(true, true, true, true, false)), new File(dir, "portrait-bottom.png"));
        Bitmap landscape = save(render(H, W, layers(true, true, true, true, false)), new File(dir, "landscape-bottom.png"));
        Bitmap landscapeTop = save(render(H, W, layers(true, true, true, true, true)), new File(dir, "landscape-top.png"));

        // One small sheet with all three, quick to look at.
        Bitmap sheet = Bitmap.createBitmap(270 + 8 + 480, 480, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(Color.BLACK);
        Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(portrait, null, new android.graphics.Rect(0, 0, 270, 480), smooth);
        canvas.drawBitmap(landscape, null, new android.graphics.Rect(278, 0, 758, 270), smooth);
        canvas.drawBitmap(landscapeTop, null, new android.graphics.Rect(278, 278, 758, 480), smooth);
        try (FileOutputStream stream = new FileOutputStream(new File(dir, "contact-sheet.jpg"))) {
            assertTrue(sheet.compress(Bitmap.CompressFormat.JPEG, 60, stream));
        }
    }

    /** Saves the overlay over a stand-in for the captured screen, since the overlay itself is transparent. */
    private static Bitmap save(Bitmap overlay, File file) throws Exception {
        Bitmap out = Bitmap.createBitmap(overlay.getWidth(), overlay.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint();
        paint.setShader(new LinearGradient(0, 0, out.getWidth(), out.getHeight(), 0xFF39506B, 0xFF10151F, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, out.getWidth(), out.getHeight(), paint);
        canvas.drawBitmap(overlay, 0, 0, null);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            assertTrue(out.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        assertTrue(file.length() > 0);
        return out;
    }
}
