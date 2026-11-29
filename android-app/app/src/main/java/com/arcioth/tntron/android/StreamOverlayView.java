package com.arcioth.tntron.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * The tntron scene that is composited onto the screen stream: now-playing card, synced lyrics,
 * spectrum visualizer and bass-reactive glow, all driven by live host status from {@link LinkHub}.
 *
 * One instance is rendered into the stream by RootEncoder's {@code ViewFilterRender} (drawn off
 * the main thread, never attached to a window); another, in preview mode, is shown in the app.
 * Every size is expressed in units of 1/720 of the frame's short side, so the scene looks the
 * same at any stream resolution.
 */
public final class StreamOverlayView extends View {
    private static final float LYRIC_FADE_SECONDS = 0.28f;

    private final boolean previewMode;
    private float previewAspect = 16f / 9f;
    private int previewMaxHeight = Integer.MAX_VALUE;

    // Per-instance animation state; each instance is only ever drawn from one thread.
    private long lastFrameNs = 0;
    private final float[] smoothBands = new float[16];
    private float bass = 0f;
    private float beatPulse = 0f;
    private float hueShift = 0f;
    private final float[] hsv = new float[3];

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint();
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint lyricPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF cardRect = new RectF();
    private final Rect srcRect = new Rect();
    private final Path path = new Path();

    // Text that only needs re-measuring when its content or available width changes.
    private final FittedText titleFit = new FittedText();
    private final FittedText artistFit = new FittedText();
    private final FittedText translatedFit = new FittedText();
    private final FittedText nextFit = new FittedText();
    private StaticLayout lyricLayout;
    private String lyricLayoutText = "";
    private int lyricLayoutWidth = 0;
    private float lyricLayoutSize = 0f;
    private String shownLyric = "";
    private long lyricChangedNs = 0;

    public StreamOverlayView(Context context, boolean previewMode) {
        super(context);
        this.previewMode = previewMode;
        stroke.setStyle(Paint.Style.STROKE);
        titlePaint.setTypeface(Typeface.DEFAULT_BOLD);
        lyricPaint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    /** Preview only: the frame's width/height ratio and the tallest the preview may grow. */
    public void setPreviewShape(float aspect, int maxHeightPx) {
        previewAspect = aspect <= 0 ? 16f / 9f : aspect;
        previewMaxHeight = Math.max(1, maxHeightPx);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (!previewMode) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = Math.round(width / previewAspect);
        if (height > previewMaxHeight) {
            height = previewMaxHeight;
            width = Math.round(height * previewAspect);
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (previewMode && visibility == VISIBLE) invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        OverlayState st = LinkHub.get().getOverlayState();
        StreamConfig.OverlayOptions opt = LinkHub.get().getOverlayOptions();

        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0 ? 0.033f : Math.max(0.001f, Math.min(0.25f, (nowNs - lastFrameNs) / 1e9f));
        lastFrameNs = nowNs;
        advance(st, dt);

        float u = Math.min(w, h) / 720f;
        float margin = 24f * u;
        int accent = opt.reactive && st.hueLoop ? shiftedAccent(st.accent) : st.accent;

        if (previewMode) drawBackdrop(canvas, w, h, u, st);
        if (opt.reactive && st.bassGlow) drawBassGlow(canvas, w, h, opt.top, accent, st.playing);

        float vizHeight = 0f;
        if (opt.visualizer) {
            vizHeight = Math.min(h * 0.10f, 130f * u);
            drawVisualizer(canvas, w, h, u, margin, vizHeight, opt.top, accent, st);
        }

        boolean showCard = opt.nowPlaying && (st.hasTrack() || previewMode);
        if (showCard) {
            float cardW = Math.min(w - 2f * margin, 500f * u);
            float cardH = 88f * u;
            float edgeGap = vizHeight + margin * 0.6f;
            float top = opt.top ? edgeGap : h - edgeGap - cardH;
            cardRect.set(margin, top, margin + cardW, top + cardH);
            drawNowPlaying(canvas, u, accent, opt.reactive, st);
        }

        if (opt.lyrics && !st.lyric.isEmpty() && st.connected) {
            drawLyrics(canvas, w, h, u, margin, vizHeight, opt.top, showCard, accent, st, nowNs);
        } else {
            shownLyric = "";
        }

        // The in-app preview animates itself; the stream copy is redrawn by the filter's own loop.
        if (previewMode && isShown()) postInvalidateOnAnimation();
    }

    /** Eases the reactive values toward the latest host analysis (fast attack, slower release). */
    private void advance(OverlayState st, float dt) {
        float rawBass = 0f;
        for (int i = 0; i < 16; i++) {
            float target = st.playing ? st.bands[i] : 0f;
            float rate = target > smoothBands[i] ? 20f : 7f;
            smoothBands[i] += (target - smoothBands[i]) * (1f - (float) Math.exp(-rate * dt));
            if (i < 3) rawBass += target / 3f;
        }
        float bassRate = rawBass > bass ? 22f : 5f;
        bass += (rawBass - bass) * (1f - (float) Math.exp(-bassRate * dt));
        beatPulse = Math.max(beatPulse * (float) Math.exp(-5.2f * dt), st.playing ? st.beat : 0f);
        if (st.playing) hueShift = (hueShift + dt * (12f + 26f * bass)) % 360f;
    }

    private int shiftedAccent(int accent) {
        Color.colorToHSV(accent, hsv);
        hsv[0] = (hsv[0] + hueShift) % 360f;
        // Neutral accents (white/grey themes) have no hue to rotate; give the loop some colour.
        hsv[1] = Math.max(hsv[1], 0.55f);
        hsv[2] = Math.max(hsv[2], 0.75f);
        return Color.HSVToColor(hsv);
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.round(255f * Math.max(0f, Math.min(1f, alpha)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private void drawBackdrop(Canvas canvas, int w, int h, float u, OverlayState st) {
        glow.setShader(new LinearGradient(0, 0, w, h, 0xFF1B2233, 0xFF0B0E16, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, glow);
        glow.setShader(null);
        subPaint.setTextSize(22f * u);
        subPaint.setColor(0x44FFFFFF);
        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.clearShadowLayer();
        canvas.drawText("YOUR SCREEN", w / 2f, h * 0.42f, subPaint);
        if (!st.connected) {
            subPaint.setTextSize(16f * u);
            canvas.drawText("Link to tntron to bring the overlay to life", w / 2f, h * 0.42f + 30f * u, subPaint);
        }
    }

    /** Accent light leaking in from the frame edges, breathing with the bass and kicking on beats. */
    private void drawBassGlow(Canvas canvas, int w, int h, boolean top, int accent, boolean playing) {
        float strength = playing ? Math.min(1f, 0.10f + bass * 0.75f + beatPulse * 0.25f) : 0.05f;
        float base = Math.min(w, h) * (0.10f + 0.12f * bass);
        int from = withAlpha(accent, 0.55f * strength);
        int clear = accent & 0x00FFFFFF;

        float anchor = base * 1.6f;
        if (top) {
            glow.setShader(new LinearGradient(0, 0, 0, anchor, from, clear, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, anchor, glow);
            glow.setShader(new LinearGradient(0, h, 0, h - base, withAlpha(accent, 0.30f * strength), clear, Shader.TileMode.CLAMP));
            canvas.drawRect(0, h - base, w, h, glow);
        } else {
            glow.setShader(new LinearGradient(0, h, 0, h - anchor, from, clear, Shader.TileMode.CLAMP));
            canvas.drawRect(0, h - anchor, w, h, glow);
            glow.setShader(new LinearGradient(0, 0, 0, base, withAlpha(accent, 0.30f * strength), clear, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, base, glow);
        }
        int side = withAlpha(accent, 0.38f * strength);
        glow.setShader(new LinearGradient(0, 0, base, 0, side, clear, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, base, h, glow);
        glow.setShader(new LinearGradient(w, 0, w - base, 0, side, clear, Shader.TileMode.CLAMP));
        canvas.drawRect(w - base, 0, w, h, glow);
        glow.setShader(null);
    }

    /** Band level at {@code t} in 0..1 across the spectrum, interpolated between the 16 host bands. */
    private float bandAt(float t, boolean mirrored, boolean playing) {
        if (mirrored) t = 1f - Math.abs(t * 2f - 1f);
        float f = Math.max(0f, Math.min(1f, t)) * 15f;
        int lo = Math.min(15, (int) Math.floor(f));
        int hi = Math.min(15, lo + 1);
        float v = smoothBands[lo] + (smoothBands[hi] - smoothBands[lo]) * (f - lo);
        return playing ? 0.06f + v * 0.94f : 0.04f + v * 0.5f;
    }

    /** Mirrors the host's EQ styles (bars / mirrored / wave / minimal) along the anchored edge. */
    private void drawVisualizer(Canvas canvas, int w, int h, float u, float margin, float vizHeight,
                                boolean top, int accent, OverlayState st) {
        float left = margin;
        float usable = w - 2f * margin;
        float edge = top ? 0f : h;
        float dir = top ? 1f : -1f;
        float maxBar = vizHeight - 6f * u;
        String style = st.eqStyle;

        if ("minimal".equals(style)) {
            float pillW = usable * (0.24f + bass * 0.6f);
            float pillH = 8f * u;
            float y0 = edge + dir * 10f * u;
            rect.set(w / 2f - pillW / 2f, Math.min(y0, y0 + dir * pillH), w / 2f + pillW / 2f, Math.max(y0, y0 + dir * pillH));
            fill.setColor(withAlpha(accent, 0.30f + bass * 0.6f));
            canvas.drawRoundRect(rect, pillH / 2f, pillH / 2f, fill);
            return;
        }

        if ("wave".equals(style)) {
            int steps = 40;
            path.rewind();
            path.moveTo(left, edge);
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                path.lineTo(left + usable * t, edge + dir * (4f * u + bandAt(t, false, st.playing) * maxBar));
            }
            path.lineTo(left + usable, edge);
            path.close();
            fill.setColor(withAlpha(accent, 0.28f));
            canvas.drawPath(path, fill);

            path.rewind();
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                float x = left + usable * t;
                float y = edge + dir * (4f * u + bandAt(t, false, st.playing) * maxBar);
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            stroke.setStrokeWidth(3f * u);
            stroke.setColor(withAlpha(accent, 0.92f));
            canvas.drawPath(path, stroke);
            return;
        }

        boolean mirrored = "mirrored".equals(style);
        int bars = w > h ? 48 : 32;
        float barW = usable / (bars + (bars - 1) * 0.4f);
        float gap = barW * 0.4f;
        float radius = barW * 0.4f;
        for (int i = 0; i < bars; i++) {
            float e = bandAt(i / (float) (bars - 1), mirrored, st.playing);
            float len = Math.max(barW, e * maxBar);
            float x = left + i * (barW + gap);
            float y0 = edge + dir * 4f * u;
            float y1 = y0 + dir * len;
            rect.set(x, Math.min(y0, y1), x + barW, Math.max(y0, y1));
            fill.setColor(withAlpha(accent, st.playing ? 0.50f + e * 0.42f : 0.28f));
            canvas.drawRoundRect(rect, radius, radius, fill);
        }
    }

    private void drawNowPlaying(Canvas canvas, float u, int accent, boolean reactive, OverlayState st) {
        float radius = 18f * u;
        fill.setColor(withAlpha(st.card, 0.82f));
        canvas.drawRoundRect(cardRect, radius, radius, fill);
        stroke.setStrokeWidth((reactive ? 1.5f + beatPulse * 2f : 1.5f) * u);
        stroke.setColor(reactive ? withAlpha(accent, 0.30f + beatPulse * 0.6f) : 0x22FFFFFF);
        canvas.drawRoundRect(cardRect, radius, radius, stroke);

        float pad = 8f * u;
        float coverSide = cardRect.height() - 2f * pad;
        rect.set(cardRect.left + pad, cardRect.top + pad, cardRect.left + pad + coverSide, cardRect.top + pad + coverSide);
        float coverRadius = 12f * u;
        Bitmap cover = st.cover;
        if (cover != null && !cover.isRecycled()) {
            int side = Math.min(cover.getWidth(), cover.getHeight());
            int sx = (cover.getWidth() - side) / 2;
            int sy = (cover.getHeight() - side) / 2;
            srcRect.set(sx, sy, sx + side, sy + side);
            path.rewind();
            path.addRoundRect(rect, coverRadius, coverRadius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(path);
            canvas.drawBitmap(cover, srcRect, rect, bitmapPaint);
            canvas.restore();
        } else {
            fill.setColor(withAlpha(accent, 0.28f));
            canvas.drawRoundRect(rect, coverRadius, coverRadius, fill);
            subPaint.setTextSize(coverSide * 0.5f);
            subPaint.setColor(accent);
            subPaint.setTextAlign(Paint.Align.CENTER);
            subPaint.clearShadowLayer();
            canvas.drawText("♪", rect.centerX(), rect.centerY() + coverSide * 0.18f, subPaint);
        }

        float textX = rect.right + 14f * u;
        float textW = cardRect.right - 14f * u - textX;
        if (textW <= 0) return;

        String title = st.hasTrack() ? st.title : (st.connected ? "Nothing playing" : "tntron");
        String artist = st.hasTrack() ? st.artist : (st.connected ? "Start a track on your PC" : "Not linked to your PC");

        titlePaint.setTextSize(24f * u);
        titlePaint.setColor(st.text);
        titlePaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(titleFit.fit(title, titlePaint, textW), textX, cardRect.top + 34f * u, titlePaint);

        subPaint.setTextSize(17f * u);
        subPaint.setColor(st.muted);
        subPaint.setTextAlign(Paint.Align.LEFT);
        subPaint.clearShadowLayer();
        canvas.drawText(artistFit.fit(artist, subPaint, textW), textX, cardRect.top + 58f * u, subPaint);

        float barH = 4f * u;
        float barY = cardRect.bottom - 14f * u;
        rect.set(textX, barY, textX + textW, barY + barH);
        fill.setColor(withAlpha(st.text, 0.18f));
        canvas.drawRoundRect(rect, barH / 2f, barH / 2f, fill);
        if (st.duration > 0) {
            float progress = (float) Math.max(0, Math.min(1, st.positionAt(SystemClock.elapsedRealtime()) / st.duration));
            rect.right = textX + Math.max(barH, textW * progress);
            fill.setColor(accent);
            canvas.drawRoundRect(rect, barH / 2f, barH / 2f, fill);
        }
    }

    private void drawLyrics(Canvas canvas, int w, int h, float u, float margin, float vizHeight,
                            boolean top, boolean showCard, int accent, OverlayState st, long nowNs) {
        if (!st.lyric.equals(shownLyric)) {
            shownLyric = st.lyric;
            lyricChangedNs = nowNs;
        }
        float t = Math.max(0f, Math.min(1f, (nowNs - lyricChangedNs) / 1e9f / LYRIC_FADE_SECONDS));
        float ease = 1f - (1f - t) * (1f - t);

        // Beside the card when the frame is wide enough (landscape), otherwise stacked next to it.
        float pad = 12f * u;
        float gap = 14f * u;
        float areaLeft = margin;
        float areaRight = w - margin;
        boolean beside = showCard && (w - margin - (cardRect.right + gap)) >= 380f * u;
        if (beside) areaLeft = cardRect.right + gap;
        int textWidth = Math.round(areaRight - areaLeft - 2f * pad);
        if (textWidth <= 0) return;

        float lyricSize = 30f * u;
        if (lyricLayout == null || !st.lyric.equals(lyricLayoutText) || textWidth != lyricLayoutWidth || lyricSize != lyricLayoutSize) {
            lyricPaint.setTextSize(lyricSize);
            lyricLayout = StaticLayout.Builder.obtain(st.lyric, 0, st.lyric.length(), lyricPaint, textWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setIncludePad(false)
                    .build();
            lyricLayoutText = st.lyric;
            lyricLayoutWidth = textWidth;
            lyricLayoutSize = lyricSize;
        }

        boolean hasTranslation = !st.lyricTranslated.isEmpty();
        boolean hasNext = !st.nextLyric.isEmpty();
        float translatedH = hasTranslation ? 28f * u : 0f;
        float nextH = hasNext ? 26f * u : 0f;
        float blockH = lyricLayout.getHeight() + translatedH + nextH + 2f * pad;

        float blockTop;
        if (beside) {
            blockTop = top ? cardRect.top : cardRect.bottom - blockH;
        } else if (showCard) {
            blockTop = top ? cardRect.bottom + gap : cardRect.top - gap - blockH;
        } else {
            float edgeGap = vizHeight + margin * 0.6f;
            blockTop = top ? edgeGap : h - edgeGap - blockH;
        }
        blockTop += (1f - ease) * 10f * u * (top ? -1f : 1f);

        // Dark scrim so the words stay readable over whatever is on screen.
        rect.set(areaLeft, blockTop, areaRight, blockTop + blockH);
        fill.setColor(withAlpha(0xFF000000, 0.42f * ease));
        canvas.drawRoundRect(rect, 16f * u, 16f * u, fill);

        float cx = (areaLeft + areaRight) / 2f;
        float y = blockTop + pad;

        lyricPaint.setColor(withAlpha(st.text, ease));
        lyricPaint.setShadowLayer(6f * u, 0f, 2f * u, withAlpha(0xFF000000, 0.8f * ease));
        canvas.save();
        canvas.translate(areaLeft + pad, y);
        lyricLayout.draw(canvas);
        canvas.restore();
        y += lyricLayout.getHeight();

        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setShadowLayer(4f * u, 0f, 1.5f * u, withAlpha(0xFF000000, 0.7f * ease));
        if (hasTranslation) {
            subPaint.setTextSize(20f * u);
            subPaint.setColor(withAlpha(accent, ease));
            canvas.drawText(translatedFit.fit(st.lyricTranslated, subPaint, textWidth), cx, y + 22f * u, subPaint);
            y += translatedH;
        }
        if (hasNext) {
            subPaint.setTextSize(18f * u);
            subPaint.setColor(withAlpha(st.muted, 0.85f * ease));
            canvas.drawText(nextFit.fit(st.nextLyric, subPaint, textWidth), cx, y + 20f * u, subPaint);
        }
        subPaint.clearShadowLayer();
    }

    /** Caches a single-line ellipsized string until its text, width or size changes. */
    private static final class FittedText {
        private String source = null;
        private float width = -1f;
        private float size = -1f;
        private String fitted = "";

        String fit(String text, TextPaint paint, float maxWidth) {
            if (!text.equals(source) || maxWidth != width || paint.getTextSize() != size) {
                source = text;
                width = maxWidth;
                size = paint.getTextSize();
                fitted = TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString();
            }
            return fitted;
        }
    }
}
