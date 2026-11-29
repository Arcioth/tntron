package com.arcioth.tntron.android;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class MainActivity extends AppCompatActivity
        implements LinkHub.Listener, StreamService.StatusListener {
    private static final String PREFS = "tntron_remote_prefs";
    private static final int REQ_BT_PERMS = 2626;
    private static final int REQ_STREAM_PERMS = 2627;
    private static final int TAB_CONNECT = 4;
    private static final int TAB_STREAM = 5;
    /** Bottom-nav order; tab indices stay stable so Connect keeps its slot at the end. */
    private static final int[] NAV_ORDER = {0, 1, 2, 3, TAB_STREAM, TAB_CONNECT};

    private LinkHub hub;
    private TntronRemoteClient client;
    private SharedPreferences prefs;

    private HostUiStyle uiStyle = new HostUiStyle();
    private String lastStyleFingerprint = "";
    private int activeTab = 0; // 0=Player, 1=DSP, 2=Library, 3=Audio/BT, 4=Connect, 5=Stream
    private int libMode = 0;   // 0=Tracks, 1=Folders, 2=Queue

    private JSONObject lastStatus = new JSONObject();
    private JSONObject lastAndroidStatus = new JSONObject();
    private JSONObject lastLibrary = new JSONObject();
    private JSONArray lastThemes = new JSONArray();
    private JSONArray lastExtensions = new JSONArray();

    private Bitmap coverBitmap;
    private boolean userSeeking = false;
    private boolean userVolDragging = false;
    private boolean userSpeedDragging = false;

    // Tracked views for live host theme & button pack sync
    private LinearLayout rootLayout;
    private LinearLayout headerBar;
    private LinearLayout bottomNav;
    private final List<View> trackedCards = new ArrayList<>();
    private final List<Button> trackedPrimaryBtns = new ArrayList<>();
    private final List<Button> trackedSecondaryBtns = new ArrayList<>();
    private final List<TextView> trackedHeadings = new ArrayList<>();
    private final List<TextView> trackedPrimaryTexts = new ArrayList<>();
    private final List<TextView> trackedMutedTexts = new ArrayList<>();
    private final List<EditText> trackedInputs = new ArrayList<>();
    private final List<SeekBar> trackedSeekBars = new ArrayList<>();

    // Header
    private TextView headerBrand;
    private TextView headerThemeBadge;
    private TextView headerStatusPill;
    private final Button[] navButtons = new Button[6];
    private final View[] tabPages = new View[6];

    // Tab 0: Player
    private ImageView coverView;
    private SpectrumView spectrumView;
    private TextView titleView;
    private TextView artistView;
    private TextView metaView;
    private SeekBar seekBar;
    private TextView timeLeftView;
    private TextView timeRightView;
    private Button playPauseBtn;
    private Button shuffleBtn;
    private Button loopBtn;
    private Button favBtn;
    private SeekBar volBar;
    private TextView volLabel;
    private Button muteBtn;
    private TextView lyricCurrView;
    private TextView lyricWindowView;

    // Tab 1: DSP
    private TextView dspSummaryView;
    private SeekBar speedBar;
    private TextView speedLabel;
    private TextView pitchLabel;
    private TextView eqLabel;
    private TextView abLabel;
    private TextView sleepLabel;

    // Tab 2: Library
    private EditText searchInput;
    private LinearLayout libraryListContainer;

    // Tab 3: Audio & BT
    private TextView audioSourceSummary;
    private TextView avrcpTitleView;
    private TextView avrcpSubView;
    private LinearLayout btDevicesContainer;
    private LinearLayout sinksContainer;
    private SeekBar btVolBar;
    private TextView btVolLabel;

    // Tab 4: Connect & Themes
    private LinearLayout pairedPcContainer;
    private EditText hostInput;
    private EditText portInput;
    private EditText tokenInput;
    private TextView connDetailView;
    private LinearLayout themesContainer;
    private LinearLayout extensionsContainer;

    // Tab 5: Screen stream
    private StreamConfig streamConfig = new StreamConfig();
    private TextView streamStatusView;
    private TextView streamDetailView;
    private EditText streamUrlInput;
    private EditText streamKeyInput;
    private Button streamToggleBtn;
    private TextView youtubeHelpView;
    private Button youtubeStudioBtn;
    private TextView youtubeBitrateHint;
    private TextView musicVolLabel;
    private StreamOverlayView overlayPreview;
    /** Buttons whose highlight follows a setting (choices and toggles) rather than a fixed role. */
    private final List<StateBtn> stateBtns = new ArrayList<>();

    private final ActivityResultLauncher<Intent> projectionLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), this::onProjectionResult);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        hub = LinkHub.get();
        client = hub.getClient();
        streamConfig = StreamConfig.load(prefs);
        hub.setOverlayOptions(streamConfig.overlayOptions());
        hub.setHostMusicVolumePercent(streamConfig.hostMusicVolume);

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);

        rootLayout.addView(buildHeader());

        FrameLayout content = new FrameLayout(this);
        rootLayout.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        tabPages[0] = buildPlayerTab();
        tabPages[1] = buildDspTab();
        tabPages[2] = buildLibraryTab();
        tabPages[3] = buildAudioBtTab();
        tabPages[TAB_CONNECT] = buildConnectTab();
        tabPages[TAB_STREAM] = buildStreamTab();
        for (View page : tabPages) {
            content.addView(page, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        rootLayout.addView(buildBottomNav());
        setContentView(rootLayout);
        applyHostUiStyle(uiStyle);
        selectTab(0);

        String savedMode = prefs.getString("mode", "bt");
        String savedBtMac = prefs.getString("bt_mac", "");
        String savedBtName = prefs.getString("bt_name", "");
        String savedHost = prefs.getString("host", "127.0.0.1");
        int savedPort = prefs.getInt("port", 26263);
        String savedToken = prefs.getString("token", "");
        hostInput.setText(savedHost);
        portInput.setText(String.valueOf(savedPort));
        tokenInput.setText(savedToken);

        ensureBluetoothPermissionAndRefresh();

        // The link outlives the activity while a stream is running; replay its state instead of redialling.
        hub.addListener(this);
        StreamService.setStatusListener(this);
        renderStreamStatus(StreamService.getStatus());

        if (client.isActive()) {
            return;
        }
        if ("bt".equals(savedMode) && !savedBtMac.isEmpty() && hasBluetoothConnectPermission()) {
            client.connectBluetooth(savedBtMac, savedBtName);
        } else if ("tcp".equals(savedMode)) {
            client.configureAndConnect(savedHost, savedPort, savedToken);
        } else if (hasBluetoothConnectPermission()) {
            autoConnectFirstPairedPc();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        hub.removeListener(this);
        StreamService.clearStatusListener(this);
        // A running stream still needs live host status for its overlay, and so does a newer
        // instance of this activity (a finishing one is destroyed after its successor resumes).
        if (isFinishing() && !StreamService.isActive() && !hub.hasListeners()) hub.shutdownLink();
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private int dp(int v) {
        return Math.round(v * density());
    }

    private boolean hasBluetoothConnectPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        return ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureBluetoothPermissionAndRefresh() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasBluetoothConnectPermission()) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN},
                    REQ_BT_PERMS);
        } else {
            refreshPairedBluetoothDevices();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STREAM_PERMS) {
            if (streamConfig.deviceAudio != StreamConfig.DEVICE_AUDIO_OFF && !hasPermission(Manifest.permission.RECORD_AUDIO)) {
                Toast.makeText(this, "Audio permission denied — streaming without device audio", Toast.LENGTH_LONG).show();
            }
            launchProjectionConsent();
            return;
        }
        if (requestCode == REQ_BT_PERMS) {
            refreshPairedBluetoothDevices();
            if (hasBluetoothConnectPermission() && !client.isConnected()) {
                String savedMac = prefs.getString("bt_mac", "");
                String savedName = prefs.getString("bt_name", "");
                if (!savedMac.isEmpty()) {
                    client.connectBluetooth(savedMac, savedName);
                } else {
                    autoConnectFirstPairedPc();
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void autoConnectFirstPairedPc() {
        if (!hasBluetoothConnectPermission()) return;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) return;
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded == null || bonded.isEmpty()) return;
        BluetoothDevice best = null;
        for (BluetoothDevice d : bonded) {
            String n = d.getName() != null ? d.getName().toLowerCase() : "";
            if (n.contains("nixos") || n.contains("linux") || n.contains("pc") || n.contains("desktop") || n.contains("laptop")) {
                best = d;
                break;
            }
            if (best == null) best = d;
        }
        if (best != null) {
            String name = best.getName() != null ? best.getName() : best.getAddress();
            prefs.edit().putString("mode", "bt").putString("bt_mac", best.getAddress()).putString("bt_name", name).apply();
            client.connectBluetooth(best.getAddress(), name);
        }
    }

    @SuppressLint("MissingPermission")
    private void refreshPairedBluetoothDevices() {
        if (pairedPcContainer == null) return;
        pairedPcContainer.removeAllViews();

        if (!hasBluetoothConnectPermission()) {
            pairedPcContainer.addView(makeDynamicBtn("Grant Bluetooth Permission", true, v -> ensureBluetoothPermissionAndRefresh()));
            return;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            pairedPcContainer.addView(makeMutedLabel("Bluetooth not available on this device."));
            return;
        }
        if (!adapter.isEnabled()) {
            pairedPcContainer.addView(makeMutedLabel("Turn on Bluetooth to connect directly to tntron."));
            return;
        }
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded == null || bonded.isEmpty()) {
            pairedPcContainer.addView(makeMutedLabel("No paired Bluetooth devices found. Pair with your PC first."));
            return;
        }
        String activeMac = prefs.getString("bt_mac", "");
        for (BluetoothDevice dev : bonded) {
            String mac = dev.getAddress();
            String name = (dev.getName() != null && !dev.getName().isEmpty()) ? dev.getName() : mac;
            boolean isSel = mac.equalsIgnoreCase(activeMac) && client.getMode() == TntronRemoteClient.Mode.BLUETOOTH;
            Button b = makeDynamicBtn((isSel && client.isConnected() ? "● " : "ᛒ ") + name + " (" + mac + ")", isSel, v -> {
                prefs.edit().putString("mode", "bt").putString("bt_mac", mac).putString("bt_name", name).apply();
                client.connectBluetooth(mac, name);
                Toast.makeText(this, "Bluetooth connecting to " + name + "...", Toast.LENGTH_SHORT).show();
                refreshPairedBluetoothDevices();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            pairedPcContainer.addView(b, lp);
        }
    }

    private GradientDrawable roundedBg(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(dp(1), strokeColor);
        return d;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        trackedCards.add(card);
        return card;
    }

    private TextView makeSectionHeading(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setAllCaps(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        tv.setLayoutParams(lp);
        trackedHeadings.add(tv);
        return tv;
    }

    private TextView makeMutedLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(uiStyle.muted);
        tv.setTextSize(12f);
        tv.setPadding(0, dp(2), 0, dp(4));
        return tv;
    }

    private Button makeBtn(String label, boolean primary, View.OnClickListener onClick) {
        Button b = makeDynamicBtn(label, primary, onClick);
        if (primary) trackedPrimaryBtns.add(b);
        else trackedSecondaryBtns.add(b);
        return b;
    }

    private Button makeDynamicBtn(String label, boolean primary, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13f);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setMinimumHeight(dp(38));
        b.setMinHeight(dp(38));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(onClick);
        styleButton(b, primary);
        return b;
    }

    private void styleButton(Button b, boolean primary) {
        b.setBackground(new TntronButtonDrawable(uiStyle, primary, density()));
        b.setTextColor(primary ? uiStyle.accentFg : uiStyle.text);
    }

    private void styleSeekBar(SeekBar sb) {
        sb.setProgressTintList(ColorStateList.valueOf(uiStyle.accent));
        sb.setThumbTintList(ColorStateList.valueOf(uiStyle.accent));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(uiStyle.muted));
    }

    private void applyHostUiStyle(HostUiStyle s) {
        this.uiStyle = s;
        int strokeCol = s.isLight ? 0x22000000 : 0x22FFFFFF;

        Window win = getWindow();
        if (win != null) {
            win.setStatusBarColor(s.base);
            win.setNavigationBarColor(s.sidebar);
            WindowInsetsControllerCompat ctrl = new WindowInsetsControllerCompat(win, win.getDecorView());
            ctrl.setAppearanceLightStatusBars(s.isLight);
            ctrl.setAppearanceLightNavigationBars(s.isLight);
        }

        if (rootLayout != null) rootLayout.setBackgroundColor(s.base);
        if (headerBar != null) headerBar.setBackgroundColor(s.sidebar);
        if (bottomNav != null) bottomNav.setBackgroundColor(s.sidebar);
        if (headerBrand != null) headerBrand.setTextColor(s.logoColor);
        if (headerThemeBadge != null) {
            String presetTag = s.buttonEnabled ? (" · " + s.buttonPreset) : "";
            headerThemeBadge.setText(s.themeLabel + presetTag);
            headerThemeBadge.setTextColor(s.muted);
        }
        if (headerStatusPill != null) {
            headerStatusPill.setBackground(roundedBg(s.card, strokeCol, 20));
        }

        for (View card : trackedCards) {
            int cardStroke = (s.buttonEnabled && s.outlineEnabled && s.outlineColor != 0) ? s.outlineColor : strokeCol;
            card.setBackground(roundedBg(s.card, cardStroke, 14));
        }
        for (Button b : trackedPrimaryBtns) styleButton(b, true);
        for (Button b : trackedSecondaryBtns) styleButton(b, false);
        for (TextView tv : trackedHeadings) tv.setTextColor(s.muted);
        for (TextView tv : trackedPrimaryTexts) tv.setTextColor(s.text);
        for (TextView tv : trackedMutedTexts) tv.setTextColor(s.muted);
        for (EditText et : trackedInputs) {
            et.setBackground(roundedBg(s.surface, strokeCol, 10));
            et.setTextColor(s.text);
            et.setHintTextColor(s.muted);
        }
        for (SeekBar sb : trackedSeekBars) styleSeekBar(sb);
        restyleStateBtns();
        if (streamStatusView != null) renderStreamStatus(StreamService.getStatus());

        if (spectrumView != null) spectrumView.setSurfaceColor(s.surface);
        if (coverView != null) coverView.setBackground(roundedBg(s.surface, strokeCol, 16));
        if (metaView != null) metaView.setTextColor(s.accent);
        if (dspSummaryView != null) dspSummaryView.setTextColor(s.accent);
        if (audioSourceSummary != null) audioSourceSummary.setTextColor(s.accent);

        updateNavHighlight();
    }

    private void updateNavHighlight() {
        for (int i = 0; i < navButtons.length; i++) {
            if (navButtons[i] != null) {
                styleButton(navButtons[i], i == activeTab);
            }
        }
    }

    private LinearLayout makeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        row.setLayoutParams(lp);
        return row;
    }

    private void addWeightedBtn(LinearLayout row, Button b, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        row.addView(b, lp);
    }

    private View buildHeader() {
        headerBar = new LinearLayout(this);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setPadding(dp(14), dp(12), dp(14), dp(10));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        headerBrand = new TextView(this);
        headerBrand.setText("tntron");
        headerBrand.setTextSize(19f);
        headerBrand.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(headerBrand);

        headerThemeBadge = new TextView(this);
        headerThemeBadge.setText("Openify");
        headerThemeBadge.setTextSize(10f);
        titleCol.addView(headerThemeBadge);
        headerBar.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        headerStatusPill = new TextView(this);
        headerStatusPill.setText("○ Offline");
        headerStatusPill.setTextColor(0xFFF87171);
        headerStatusPill.setTextSize(11f);
        headerStatusPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        headerStatusPill.setOnClickListener(v -> selectTab(TAB_CONNECT));
        headerBar.addView(headerStatusPill);
        return headerBar;
    }

    private View buildBottomNav() {
        bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setPadding(dp(4), dp(6), dp(4), dp(8));
        String[] labels = {"Player", "DSP", "Library", "Audio/BT", "Connect", "Stream"};
        for (int idx : NAV_ORDER) {
            Button b = makeDynamicBtn(labels[idx], false, v -> selectTab(idx));
            b.setTextSize(10.5f);
            b.setMaxLines(1);
            b.setPadding(dp(2), dp(6), dp(2), dp(6));
            navButtons[idx] = b;
            addWeightedBtn(bottomNav, b, 1f);
        }
        return bottomNav;
    }

    private void selectTab(int idx) {
        activeTab = idx;
        for (int i = 0; i < tabPages.length; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
        }
        updateNavHighlight();
        if (idx == 2) refreshLibrary();
        else if (idx == 3) refreshAndroidStatus();
        else if (idx == TAB_STREAM) renderStreamStatus(StreamService.getStatus());
        else if (idx == TAB_CONNECT) {
            refreshPairedBluetoothDevices();
            refreshThemes();
            refreshExtensions();
        }
    }

    private View buildPlayerTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(12), dp(14), dp(14));
        sv.addView(col);

        LinearLayout heroCard = makeCard();
        heroCard.setGravity(Gravity.CENTER_HORIZONTAL);
        coverView = new ImageView(this);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverView.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams covLp = new LinearLayout.LayoutParams(dp(186), dp(186));
        covLp.bottomMargin = dp(12);
        heroCard.addView(coverView, covLp);

        titleView = new TextView(this);
        titleView.setText("No Active Track");
        titleView.setTextSize(18f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setGravity(Gravity.CENTER);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        trackedPrimaryTexts.add(titleView);
        heroCard.addView(titleView);

        artistView = new TextView(this);
        artistView.setText("Connect to tntron via Bluetooth or Wi-Fi");
        artistView.setTextSize(13f);
        artistView.setGravity(Gravity.CENTER);
        artistView.setMaxLines(1);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        trackedMutedTexts.add(artistView);
        heroCard.addView(artistView);

        metaView = new TextView(this);
        metaView.setText("");
        metaView.setTextSize(11f);
        metaView.setGravity(Gravity.CENTER);
        metaView.setPadding(0, dp(4), 0, dp(8));
        heroCard.addView(metaView);

        spectrumView = new SpectrumView(this);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        spLp.bottomMargin = dp(8);
        heroCard.addView(spectrumView, spLp);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        trackedSeekBars.add(seekBar);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) {
                    double dur = lastStatus.optDouble("duration", 0.0);
                    timeLeftView.setText(ThemeColors.formatTime((p / 1000.0) * dur));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                double dur = lastStatus.optDouble("duration", 0.0);
                double target = (sb.getProgress() / 1000.0) * dur;
                client.sendWith("seek", o -> { try { o.put("value", target); } catch (Exception ignored) {} }, null);
            }
        });
        heroCard.addView(seekBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout timeRow = makeRow();
        timeLeftView = new TextView(this);
        timeLeftView.setText("0:00");
        timeLeftView.setTextSize(11f);
        trackedMutedTexts.add(timeLeftView);
        timeRightView = new TextView(this);
        timeRightView.setText("0:00");
        timeRightView.setTextSize(11f);
        timeRightView.setGravity(Gravity.END);
        trackedMutedTexts.add(timeRightView);
        timeRow.addView(timeLeftView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(timeRightView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heroCard.addView(timeRow);

        LinearLayout tRow = makeRow();
        addWeightedBtn(tRow, makeBtn("-10s", false, v -> sendSeekDelta(-10)), 0.8f);
        addWeightedBtn(tRow, makeBtn("⏮", false, v -> client.sendCmd("prev")), 1f);
        playPauseBtn = makeBtn("▶ Play", true, v -> client.sendCmd("toggle"));
        addWeightedBtn(tRow, playPauseBtn, 1.5f);
        addWeightedBtn(tRow, makeBtn("⏭", false, v -> client.sendCmd("next")), 1f);
        addWeightedBtn(tRow, makeBtn("+10s", false, v -> sendSeekDelta(10)), 0.8f);
        heroCard.addView(tRow);

        LinearLayout tRow2 = makeRow();
        shuffleBtn = makeBtn("🔀 Off", false, v -> client.sendCmd("shuffle"));
        loopBtn = makeBtn("🔁 All", false, v -> client.sendCmd("cycle_loop"));
        favBtn = makeBtn("♡ Fav", false, v -> client.sendCmd("toggle_favorite"));
        addWeightedBtn(tRow2, shuffleBtn, 1f);
        addWeightedBtn(tRow2, loopBtn, 1f);
        addWeightedBtn(tRow2, favBtn, 1f);
        addWeightedBtn(tRow2, makeBtn("■ Stop", false, v -> client.sendCmd("stop")), 0.9f);
        heroCard.addView(tRow2);
        col.addView(heroCard);

        LinearLayout volCard = makeCard();
        LinearLayout vHead = makeRow();
        volLabel = new TextView(this);
        volLabel.setText("PC Volume: 100%");
        volLabel.setTextSize(13f);
        trackedPrimaryTexts.add(volLabel);
        vHead.addView(volLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        muteBtn = makeBtn("Mute", false, v -> client.sendCmd("mute"));
        vHead.addView(muteBtn);
        volCard.addView(vHead);

        volBar = new SeekBar(this);
        volBar.setMax(100);
        volBar.setProgress(100);
        trackedSeekBars.add(volBar);
        volBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) volLabel.setText("PC Volume: " + p + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userVolDragging = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userVolDragging = false;
                int v = sb.getProgress();
                client.sendWith("volume", o -> { try { o.put("value", (double) v); } catch (Exception ignored) {} }, null);
            }
        });
        volCard.addView(volBar);
        col.addView(volCard);

        LinearLayout lyrCard = makeCard();
        lyrCard.addView(makeSectionHeading("Live Synced Lyrics"));
        lyricCurrView = new TextView(this);
        lyricCurrView.setText("No synced lyrics");
        lyricCurrView.setTextSize(15f);
        lyricCurrView.setTypeface(Typeface.DEFAULT_BOLD);
        lyrCard.addView(lyricCurrView);

        lyricWindowView = new TextView(this);
        lyricWindowView.setText("");
        lyricWindowView.setTextSize(12f);
        lyricWindowView.setPadding(0, dp(4), 0, 0);
        trackedMutedTexts.add(lyricWindowView);
        lyrCard.addView(lyricWindowView);
        col.addView(lyrCard);

        return sv;
    }

    private View buildDspTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(12), dp(14), dp(14));
        sv.addView(col);

        LinearLayout spCard = makeCard();
        spCard.addView(makeSectionHeading("Speed & Pitch"));
        speedLabel = new TextView(this);
        speedLabel.setText("Speed: 1.00x");
        trackedPrimaryTexts.add(speedLabel);
        spCard.addView(speedLabel);

        speedBar = new SeekBar(this);
        speedBar.setMax(55);
        speedBar.setProgress(15);
        trackedSeekBars.add(speedBar);
        speedBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) speedLabel.setText(String.format("Speed: %.2fx", 0.25 + p * 0.05));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSpeedDragging = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSpeedDragging = false;
                double sp = Math.round((0.25 + sb.getProgress() * 0.05) * 20.0) / 20.0;
                client.sendWith("speed", o -> { try { o.put("value", sp); } catch (Exception ignored) {} }, null);
            }
        });
        spCard.addView(speedBar);

        LinearLayout spPresets = makeRow();
        double[] speeds = {0.75, 0.85, 1.0, 1.25, 1.5};
        for (double s : speeds) {
            addWeightedBtn(spPresets, makeBtn(s + "x", false, v ->
                    client.sendWith("speed", o -> { try { o.put("value", s); } catch (Exception ignored) {} }, null)), 1f);
        }
        spCard.addView(spPresets);

        pitchLabel = new TextView(this);
        pitchLabel.setText("Pitch: +0.0 st");
        pitchLabel.setPadding(0, dp(8), 0, dp(2));
        trackedMutedTexts.add(pitchLabel);
        spCard.addView(pitchLabel);

        LinearLayout pitchRow = makeRow();
        addWeightedBtn(pitchRow, makeBtn("-1 st", false, v -> sendPitch(null, -1.0, null, null)), 1f);
        addWeightedBtn(pitchRow, makeBtn("0 st", false, v -> sendPitch(0.0, null, null, null)), 1f);
        addWeightedBtn(pitchRow, makeBtn("+1 st", false, v -> sendPitch(null, 1.0, null, null)), 1f);
        addWeightedBtn(pitchRow, makeBtn("Link Pitch", false, v -> sendPitch(null, null, !lastStatus.optBoolean("link_pitch", false), null)), 1.3f);
        spCard.addView(pitchRow);
        col.addView(spCard);

        LinearLayout dspCard = makeCard();
        dspCard.addView(makeSectionHeading("DSP Presets & 3-Band EQ"));
        dspSummaryView = new TextView(this);
        dspSummaryView.setText("Active Preset: Flat");
        dspCard.addView(dspSummaryView);

        String[][] presets = {{"flat", "Flat"}, {"bass", "Bass+"}, {"vocal", "Vocal"}, {"warm", "Warm"}, {"rock", "Rock"}, {"8d", "8D"}};
        LinearLayout pRow1 = makeRow();
        LinearLayout pRow2 = makeRow();
        for (int i = 0; i < presets.length; i++) {
            final String k = presets[i][0];
            addWeightedBtn(i < 3 ? pRow1 : pRow2, makeBtn(presets[i][1], false, v ->
                    client.sendWith("dsp_preset", o -> { try { o.put("preset", k); } catch (Exception ignored) {} }, null)), 1f);
        }
        dspCard.addView(pRow1);
        dspCard.addView(pRow2);

        eqLabel = new TextView(this);
        eqLabel.setText("Bass 0 dB · Mid 0 dB · Treble 0 dB");
        eqLabel.setPadding(0, dp(8), 0, dp(4));
        trackedMutedTexts.add(eqLabel);
        dspCard.addView(eqLabel);

        LinearLayout eqRow = makeRow();
        addWeightedBtn(eqRow, makeBtn("Bass-", false, v -> sendEq("step_bass", -1)), 1f);
        addWeightedBtn(eqRow, makeBtn("Bass+", false, v -> sendEq("step_bass", 1)), 1f);
        addWeightedBtn(eqRow, makeBtn("Mid-", false, v -> sendEq("step_mid", -1)), 1f);
        addWeightedBtn(eqRow, makeBtn("Mid+", false, v -> sendEq("step_mid", 1)), 1f);
        addWeightedBtn(eqRow, makeBtn("Treb-", false, v -> sendEq("step_treble", -1)), 1f);
        addWeightedBtn(eqRow, makeBtn("Treb+", false, v -> sendEq("step_treble", 1)), 1f);
        dspCard.addView(eqRow);

        LinearLayout sp8d = makeRow();
        addWeightedBtn(sp8d, makeBtn("Toggle 8D Spatial", false, v -> client.sendCmd("toggle_spatial")), 2f);
        addWeightedBtn(sp8d, makeBtn("-Hz", false, v -> client.sendWith("set_spatial", o -> { try { o.put("delta_hz", -0.02); } catch (Exception ignored) {} }, null)), 1f);
        addWeightedBtn(sp8d, makeBtn("+Hz", false, v -> client.sendWith("set_spatial", o -> { try { o.put("delta_hz", 0.02); } catch (Exception ignored) {} }, null)), 1f);
        dspCard.addView(sp8d);
        col.addView(dspCard);

        LinearLayout extraCard = makeCard();
        extraCard.addView(makeSectionHeading("A-B Loop & Sleep Timer"));
        abLabel = new TextView(this);
        abLabel.setText("A-B Loop: -- / --");
        trackedMutedTexts.add(abLabel);
        extraCard.addView(abLabel);
        LinearLayout abRow = makeRow();
        addWeightedBtn(abRow, makeBtn("Mark A", false, v -> sendAb("mark_a")), 1f);
        addWeightedBtn(abRow, makeBtn("Mark B", false, v -> sendAb("mark_b")), 1f);
        addWeightedBtn(abRow, makeBtn("Clear", false, v -> sendAb("clear")), 1f);
        addWeightedBtn(abRow, makeBtn("Save", false, v -> sendAb("save")), 1f);
        extraCard.addView(abRow);

        sleepLabel = new TextView(this);
        sleepLabel.setText("Sleep Timer: Off");
        sleepLabel.setPadding(0, dp(8), 0, dp(2));
        trackedMutedTexts.add(sleepLabel);
        extraCard.addView(sleepLabel);
        LinearLayout slpRow = makeRow();
        addWeightedBtn(slpRow, makeBtn("Off", false, v -> sendSleep(null)), 1f);
        addWeightedBtn(slpRow, makeBtn("15m", false, v -> sendSleep(15)), 1f);
        addWeightedBtn(slpRow, makeBtn("30m", false, v -> sendSleep(30)), 1f);
        addWeightedBtn(slpRow, makeBtn("60m", false, v -> sendSleep(60)), 1f);
        extraCard.addView(slpRow);
        col.addView(extraCard);

        return sv;
    }

    private View buildLibraryTab() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout searchRow = makeRow();
        searchInput = makeInput("Search PC library...", InputType.TYPE_CLASS_TEXT);
        ((LinearLayout.LayoutParams) searchInput.getLayoutParams()).bottomMargin = 0;
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button searchBtn = makeBtn("Search", true, v -> {
            libMode = 0;
            refreshLibrary();
        });
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.leftMargin = dp(6);
        searchRow.addView(searchBtn, sblp);
        root.addView(searchRow);

        LinearLayout modeRow = makeRow();
        addWeightedBtn(modeRow, makeBtn("Tracks", false, v -> { libMode = 0; renderLibraryList(); }), 1f);
        addWeightedBtn(modeRow, makeBtn("Folders", false, v -> { libMode = 1; renderLibraryList(); }), 1f);
        addWeightedBtn(modeRow, makeBtn("Queue", false, v -> { libMode = 2; renderLibraryList(); }), 1f);
        addWeightedBtn(modeRow, makeBtn("♥ Favs", false, v -> client.sendWith("play_favorites", o -> { try { o.put("shuffle", false); } catch (Exception ignored) {} }, null)), 1f);
        addWeightedBtn(modeRow, makeBtn("Rescan", false, v -> { client.sendCmd("rescan"); refreshLibrary(); }), 1f);
        root.addView(modeRow);

        ScrollView sv = new ScrollView(this);
        libraryListContainer = new LinearLayout(this);
        libraryListContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(libraryListContainer);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private View buildAudioBtTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(12), dp(14), dp(14));
        sv.addView(col);

        LinearLayout srcCard = makeCard();
        srcCard.addView(makeSectionHeading("Active Audio Source (PC vs Reverse Bluetooth)"));
        audioSourceSummary = new TextView(this);
        audioSourceSummary.setText("Active Source: PC (tntron)");
        audioSourceSummary.setTextSize(14f);
        audioSourceSummary.setTypeface(Typeface.DEFAULT_BOLD);
        srcCard.addView(audioSourceSummary);

        LinearLayout srcRow = makeRow();
        addWeightedBtn(srcRow, makeBtn("PC (tntron)", true, v -> switchSource("pc")), 1f);
        addWeightedBtn(srcRow, makeBtn("Android (Reverse BT)", false, v -> switchSource("android")), 1.2f);
        addWeightedBtn(srcRow, makeBtn("Refresh", false, v -> refreshAndroidStatus()), 0.8f);
        srcCard.addView(srcRow);
        col.addView(srcCard);

        LinearLayout avCard = makeCard();
        avCard.addView(makeSectionHeading("Bluetooth Phone Playback (AVRCP)"));
        avrcpTitleView = new TextView(this);
        avrcpTitleView.setText("No active Bluetooth media player");
        avrcpTitleView.setTextSize(14f);
        avrcpTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        trackedPrimaryTexts.add(avrcpTitleView);
        avCard.addView(avrcpTitleView);

        avrcpSubView = new TextView(this);
        avrcpSubView.setText("Pair your device with PC Bluetooth to stream & control");
        avrcpSubView.setTextSize(12f);
        trackedMutedTexts.add(avrcpSubView);
        avCard.addView(avrcpSubView);

        LinearLayout avRow = makeRow();
        addWeightedBtn(avRow, makeBtn("⏮", false, v -> sendAndroidMedia("prev")), 1f);
        addWeightedBtn(avRow, makeBtn("⏯ Play/Pause", true, v -> sendAndroidMedia("toggle")), 1.5f);
        addWeightedBtn(avRow, makeBtn("⏭", false, v -> sendAndroidMedia("next")), 1f);
        addWeightedBtn(avRow, makeBtn("■", false, v -> sendAndroidMedia("stop")), 0.8f);
        avCard.addView(avRow);

        btVolLabel = new TextView(this);
        btVolLabel.setText("Reverse BT Volume (Phone -> PC): 100%");
        btVolLabel.setPadding(0, dp(8), 0, dp(2));
        trackedMutedTexts.add(btVolLabel);
        avCard.addView(btVolLabel);

        btVolBar = new SeekBar(this);
        btVolBar.setMax(150);
        btVolBar.setProgress(100);
        trackedSeekBars.add(btVolBar);
        btVolBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) btVolLabel.setText("Reverse BT Volume (Phone -> PC): " + p + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int pct = sb.getProgress();
                client.sendWith("bt_stream_volume", o -> { try { o.put("volume_pct", pct); } catch (Exception ignored) {} }, null);
            }
        });
        avCard.addView(btVolBar);
        col.addView(avCard);

        LinearLayout sinkCard = makeCard();
        sinkCard.addView(makeSectionHeading("PC Audio Output Devices (PipeWire)"));
        sinksContainer = new LinearLayout(this);
        sinksContainer.setOrientation(LinearLayout.VERTICAL);
        sinkCard.addView(sinksContainer);
        col.addView(sinkCard);

        LinearLayout btCard = makeCard();
        btCard.addView(makeSectionHeading("PC Bluetooth Devices (Reverse A2DP)"));
        btDevicesContainer = new LinearLayout(this);
        btDevicesContainer.setOrientation(LinearLayout.VERTICAL);
        btCard.addView(btDevicesContainer);
        col.addView(btCard);

        return sv;
    }

    private View buildConnectTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(12), dp(14), dp(14));
        sv.addView(col);

        // Bluetooth Link Card (Recommended — zero firewall / zero IP needed)
        LinearLayout btLinkCard = makeCard();
        LinearLayout btHead = makeRow();
        TextView btHeading = makeSectionHeading("Bluetooth Link (RFCOMM ch 22)");
        btHead.addView(btHeading, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btHead.addView(makeBtn("Refresh", false, v -> refreshPairedBluetoothDevices()));
        btLinkCard.addView(btHead);

        connDetailView = new TextView(this);
        connDetailView.setText("Tap your paired PC below to connect directly over Bluetooth (no Wi-Fi/firewall needed).");
        connDetailView.setTextSize(12f);
        connDetailView.setPadding(0, 0, 0, dp(8));
        trackedMutedTexts.add(connDetailView);
        btLinkCard.addView(connDetailView);

        pairedPcContainer = new LinearLayout(this);
        pairedPcContainer.setOrientation(LinearLayout.VERTICAL);
        btLinkCard.addView(pairedPcContainer);
        col.addView(btLinkCard);

        // Wi-Fi LAN / USB TCP fallback
        LinearLayout connCard = makeCard();
        connCard.addView(makeSectionHeading("Wi-Fi LAN / USB TCP (Optional)"));
        hostInput = makeInput("PC IP Address (e.g. 192.168.1.42 or 127.0.0.1)", InputType.TYPE_CLASS_TEXT);
        portInput = makeInput("Port (26263)", InputType.TYPE_CLASS_NUMBER);
        tokenInput = makeInput("Optional Pairing PIN / Token", InputType.TYPE_CLASS_TEXT);
        connCard.addView(hostInput);
        connCard.addView(portInput);
        connCard.addView(tokenInput);

        LinearLayout btnRow = makeRow();
        addWeightedBtn(btnRow, makeBtn("Connect TCP", false, v -> applyTcpConnection()), 1.4f);
        addWeightedBtn(btnRow, makeBtn("USB (127.0.0.1)", false, v -> {
            hostInput.setText("127.0.0.1");
            portInput.setText("26263");
            applyTcpConnection();
        }), 1.2f);
        connCard.addView(btnRow);
        col.addView(connCard);

        // Themes
        LinearLayout themeCard = makeCard();
        LinearLayout thHead = makeRow();
        TextView thLbl = makeSectionHeading("Host Themes (Live Sync)");
        thHead.addView(thLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        thHead.addView(makeBtn("Toggle Hide-UI", false, v -> client.sendCmd("toggle_hide_ui")));
        themeCard.addView(thHead);
        themesContainer = new LinearLayout(this);
        themesContainer.setOrientation(LinearLayout.VERTICAL);
        themeCard.addView(themesContainer);
        col.addView(themeCard);

        // Extensions
        LinearLayout extCard = makeCard();
        extCard.addView(makeSectionHeading("Host Extensions"));
        extensionsContainer = new LinearLayout(this);
        extensionsContainer.setOrientation(LinearLayout.VERTICAL);
        extCard.addView(extensionsContainer);
        col.addView(extCard);

        return sv;
    }

    private View buildStreamTab() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(12), dp(14), dp(14));
        sv.addView(col);

        // Go live
        LinearLayout liveCard = makeCard();
        liveCard.addView(makeSectionHeading("Screen Stream (RootEncoder)"));
        streamStatusView = new TextView(this);
        streamStatusView.setText("Not streaming");
        streamStatusView.setTextSize(15f);
        streamStatusView.setTypeface(Typeface.DEFAULT_BOLD);
        liveCard.addView(streamStatusView);

        streamDetailView = new TextView(this);
        streamDetailView.setTextSize(12f);
        streamDetailView.setPadding(0, dp(2), 0, dp(8));
        trackedMutedTexts.add(streamDetailView);
        liveCard.addView(streamDetailView);

        addChoiceRow(liveCard, "Stream to", new String[]{"YouTube", "Custom server"},
                () -> streamConfig.destination, i -> {
                    // Keep what was typed for the destination being left before the fields are swapped.
                    readStreamInputs();
                    streamConfig.destination = i;
                    applyDestinationUi();
                });

        youtubeHelpView = makeMutedLabel("In YouTube Studio choose Create → Go live → Stream and copy the "
                + "Stream key. The app publishes to YouTube's secure RTMPS ingest; the broadcast starts on "
                + "its own once video arrives (Auto-start), or press Go live in Studio.");
        trackedMutedTexts.add(youtubeHelpView);
        liveCard.addView(youtubeHelpView);

        streamUrlInput = makeInput("Server URL (rtmp://, rtsp:// or srt://)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        streamUrlInput.setText(streamConfig.serverUrl);
        liveCard.addView(streamUrlInput);

        streamKeyInput = makeInput("Stream key (optional)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        // Keep the key masked: this screen may itself be on stream.
        streamKeyInput.setTransformationMethod(PasswordTransformationMethod.getInstance());
        liveCard.addView(streamKeyInput);

        youtubeStudioBtn = makeBtn("Open YouTube Studio", false, v -> openYoutubeStudio());
        LinearLayout.LayoutParams studioLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        studioLp.bottomMargin = dp(8);
        liveCard.addView(youtubeStudioBtn, studioLp);

        streamToggleBtn = makeBtn("▶ Start Screen Stream", true, v -> onStreamToggle());
        liveCard.addView(streamToggleBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(liveCard);
        applyDestinationUi();

        // Overlay
        LinearLayout overlayCard = makeCard();
        overlayCard.addView(makeSectionHeading("On-Stream Overlay (Live)"));
        overlayPreview = new StreamOverlayView(this, true);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pvLp.gravity = Gravity.CENTER_HORIZONTAL;
        pvLp.bottomMargin = dp(8);
        overlayCard.addView(overlayPreview, pvLp);
        applyPreviewShape();

        LinearLayout ovRow1 = makeRow();
        addWeightedBtn(ovRow1, makeStateBtn("Now Playing", () -> streamConfig.overlayNowPlaying,
                () -> streamConfig.overlayNowPlaying = !streamConfig.overlayNowPlaying), 1f);
        addWeightedBtn(ovRow1, makeStateBtn("Lyrics", () -> streamConfig.overlayLyrics,
                () -> streamConfig.overlayLyrics = !streamConfig.overlayLyrics), 1f);
        overlayCard.addView(ovRow1);
        LinearLayout ovRow2 = makeRow();
        addWeightedBtn(ovRow2, makeStateBtn("Visualizer", () -> streamConfig.overlayVisualizer,
                () -> streamConfig.overlayVisualizer = !streamConfig.overlayVisualizer), 1f);
        addWeightedBtn(ovRow2, makeStateBtn("Reactive FX", () -> streamConfig.overlayReactive,
                () -> streamConfig.overlayReactive = !streamConfig.overlayReactive), 1f);
        overlayCard.addView(ovRow2);
        addChoiceRow(overlayCard, "Position", new String[]{"Bottom", "Top"},
                () -> streamConfig.overlayTop ? 1 : 0, i -> streamConfig.overlayTop = i == 1);
        col.addView(overlayCard);

        // Audio
        LinearLayout audioCard = makeCard();
        audioCard.addView(makeSectionHeading("Stream Audio"));
        addChoiceRow(audioCard, "PC music (tntron and anything else your PC plays)", new String[]{"In stream", "Off"},
                () -> streamConfig.hostMusic ? 0 : 1, i -> streamConfig.hostMusic = i == 0);

        musicVolLabel = new TextView(this);
        musicVolLabel.setText("PC music volume: " + streamConfig.hostMusicVolume + "%");
        musicVolLabel.setTextSize(12f);
        musicVolLabel.setPadding(0, dp(6), 0, 0);
        trackedMutedTexts.add(musicVolLabel);
        audioCard.addView(musicVolLabel);
        SeekBar musicVolBar = new SeekBar(this);
        musicVolBar.setMax(150);
        musicVolBar.setProgress(streamConfig.hostMusicVolume);
        trackedSeekBars.add(musicVolBar);
        musicVolBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                musicVolLabel.setText("PC music volume: " + p + "%");
                streamConfig.hostMusicVolume = p;
                hub.setHostMusicVolumePercent(p);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) { streamConfig.save(prefs); }
        });
        audioCard.addView(musicVolBar);

        addChoiceRow(audioCard, "Device audio", new String[]{"Off", "Internal", "Mic", "Both"},
                () -> streamConfig.deviceAudio, i -> streamConfig.deviceAudio = i);
        TextView audioNote = makeMutedLabel("PC music reaches the phone over Wi-Fi or USB, even when the remote "
                + "is linked by Bluetooth. Internal audio needs Android 10+ and only hears apps that allow capture.");
        trackedMutedTexts.add(audioNote);
        audioCard.addView(audioNote);
        col.addView(audioCard);

        // Video
        LinearLayout videoCard = makeCard();
        videoCard.addView(makeSectionHeading("Video (Applies To The Next Stream)"));
        youtubeBitrateHint = makeMutedLabel("");
        trackedMutedTexts.add(youtubeBitrateHint);
        videoCard.addView(youtubeBitrateHint);
        addChoiceRow(videoCard, "Orientation", new String[]{"Portrait", "Landscape"},
                () -> streamConfig.portrait ? 0 : 1, i -> {
                    streamConfig.portrait = i == 0;
                    applyPreviewShape();
                });
        addChoiceRow(videoCard, "Resolution", new String[]{"480p", "720p", "1080p"},
                () -> indexOf(StreamConfig.RESOLUTIONS, streamConfig.resolution),
                i -> streamConfig.resolution = StreamConfig.RESOLUTIONS[i]);
        addChoiceRow(videoCard, "Bitrate", new String[]{"1.5 Mbps", "2.5 Mbps", "4 Mbps", "6 Mbps"},
                () -> indexOf(StreamConfig.BITRATES_KBPS, streamConfig.bitrateKbps),
                i -> streamConfig.bitrateKbps = StreamConfig.BITRATES_KBPS[i]);
        addChoiceRow(videoCard, "Frame rate", new String[]{"30 fps", "60 fps"},
                () -> indexOf(StreamConfig.FRAME_RATES, streamConfig.fps),
                i -> streamConfig.fps = StreamConfig.FRAME_RATES[i]);
        col.addView(videoCard);
        updateYoutubeBitrateHint();

        return sv;
    }

    /** Shows the fields that belong to the selected destination and loads its saved key. */
    private void applyDestinationUi() {
        if (streamKeyInput == null) return;
        boolean youtube = streamConfig.isYoutube();
        youtubeHelpView.setVisibility(youtube ? View.VISIBLE : View.GONE);
        youtubeStudioBtn.setVisibility(youtube ? View.VISIBLE : View.GONE);
        streamUrlInput.setVisibility(youtube ? View.GONE : View.VISIBLE);
        streamKeyInput.setHint(youtube ? "YouTube stream key" : "Stream key (optional)");
        streamKeyInput.setText(youtube ? streamConfig.youtubeKey : streamConfig.streamKey);
        updateYoutubeBitrateHint();
    }

    private void updateYoutubeBitrateHint() {
        if (youtubeBitrateHint == null) return;
        if (!streamConfig.isYoutube()) {
            youtubeBitrateHint.setVisibility(View.GONE);
            return;
        }
        int[] range = streamConfig.youtubeSuggestedKbps();
        String verdict = streamConfig.bitrateKbps < range[0] ? " Yours is below that, so YouTube may flag low quality."
                : streamConfig.bitrateKbps > range[1] ? " Yours is above that; a lower one is easier on mobile data." : "";
        youtubeBitrateHint.setText("YouTube suggests " + formatMbps(range[0]) + "–" + formatMbps(range[1]) + " Mbps for "
                + streamConfig.resolution + "p at " + streamConfig.fps + " fps." + verdict
                + " The bitrate drops by itself when the connection cannot keep up.");
        youtubeBitrateHint.setVisibility(View.VISIBLE);
    }

    private static String formatMbps(int kbps) {
        String text = String.format(java.util.Locale.US, "%.2f", kbps / 1000.0);
        return text.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private void openYoutubeStudio() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://studio.youtube.com/")));
        } catch (RuntimeException e) {
            Toast.makeText(this, "Open studio.youtube.com in a browser to get your stream key", Toast.LENGTH_LONG).show();
        }
    }

    private static int indexOf(int[] values, int value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == value) return i;
        }
        return -1;
    }

    private static final class StateBtn {
        final Button button;
        final BooleanSupplier isOn;

        StateBtn(Button button, BooleanSupplier isOn) {
            this.button = button;
            this.isOn = isOn;
        }
    }

    private interface IntGetter {
        int get();
    }

    private interface IntSetter {
        void set(int value);
    }

    /** A button highlighted while {@code isOn} holds; tapping it runs {@code onTap} and persists the stream settings. */
    private Button makeStateBtn(String label, BooleanSupplier isOn, Runnable onTap) {
        Button b = makeDynamicBtn(label, isOn.getAsBoolean(), v -> {
            onTap.run();
            onStreamSettingChanged();
        });
        b.setTextSize(12f);
        stateBtns.add(new StateBtn(b, isOn));
        return b;
    }

    private void addChoiceRow(LinearLayout card, String label, String[] options, IntGetter selected, IntSetter onSelect) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setPadding(0, dp(6), 0, 0);
        trackedMutedTexts.add(tv);
        card.addView(tv);
        LinearLayout row = makeRow();
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            addWeightedBtn(row, makeStateBtn(options[i], () -> selected.get() == idx, () -> onSelect.set(idx)), 1f);
        }
        card.addView(row);
    }

    private void restyleStateBtns() {
        for (StateBtn sb : stateBtns) styleButton(sb.button, sb.isOn.getAsBoolean());
    }

    /** Persists the stream settings and pushes the ones that apply live (overlay layers, music level). */
    private void onStreamSettingChanged() {
        readStreamInputs();
        streamConfig.save(prefs);
        hub.setOverlayOptions(streamConfig.overlayOptions());
        hub.setHostMusicVolumePercent(streamConfig.hostMusicVolume);
        restyleStateBtns();
        updateYoutubeBitrateHint();
    }

    private void readStreamInputs() {
        if (streamUrlInput != null) streamConfig.serverUrl = streamUrlInput.getText().toString().trim();
        if (streamKeyInput != null) {
            String key = streamKeyInput.getText().toString().trim();
            if (streamConfig.isYoutube()) streamConfig.youtubeKey = key;
            else streamConfig.streamKey = key;
        }
    }

    private void applyPreviewShape() {
        if (overlayPreview == null) return;
        if (streamConfig.portrait) overlayPreview.setPreviewShape(9f / 16f, dp(340));
        else overlayPreview.setPreviewShape(16f / 9f, dp(340));
    }

    private boolean hasPermission(String permission) {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void onStreamToggle() {
        if (StreamService.isActive()) {
            StreamService.requestStop(this);
            return;
        }
        readStreamInputs();
        streamConfig.save(prefs);
        String problem = streamConfig.validationError();
        if (problem != null) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show();
            return;
        }

        List<String> needed = new ArrayList<>();
        if (streamConfig.deviceAudio != StreamConfig.DEVICE_AUDIO_OFF && !hasPermission(Manifest.permission.RECORD_AUDIO)) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), REQ_STREAM_PERMS);
            return;
        }
        launchProjectionConsent();
    }

    /** Shows Android's own "start recording or casting?" dialog; the stream starts once it is accepted. */
    private void launchProjectionConsent() {
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        if (manager == null) {
            Toast.makeText(this, "Screen capture is not available on this device", Toast.LENGTH_LONG).show();
            return;
        }
        projectionLauncher.launch(manager.createScreenCaptureIntent());
    }

    private void onProjectionResult(ActivityResult result) {
        if (result.getResultCode() != RESULT_OK || result.getData() == null) {
            Toast.makeText(this, "Screen capture was not allowed", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent start = new Intent(this, StreamService.class)
                .setAction(StreamService.ACTION_START)
                .putExtra(StreamService.EXTRA_RESULT_CODE, result.getResultCode())
                .putExtra(StreamService.EXTRA_RESULT_DATA, result.getData());
        ContextCompat.startForegroundService(this, start);
    }

    @Override
    public void onStreamStatus(StreamService.Status status) {
        renderStreamStatus(status);
        if (status.state == StreamService.State.FAILED && !status.message.isEmpty()) {
            Toast.makeText(this, status.message, Toast.LENGTH_LONG).show();
        }
    }

    private void renderStreamStatus(StreamService.Status status) {
        if (streamStatusView == null) return;
        boolean active = status.isActive();
        String headline;
        int color = uiStyle.text;
        switch (status.state) {
            case LIVE:
                headline = streamConfig.isYoutube() ? "● Live — sending to YouTube" : "● Live";
                color = uiStyle.accent;
                break;
            case FAILED:
                headline = status.message.isEmpty() ? "Stream failed" : status.message;
                color = 0xFFF87171;
                break;
            case IDLE:
                headline = status.message.isEmpty() ? "Not streaming" : status.message;
                break;
            default:
                headline = status.message;
                break;
        }
        streamStatusView.setText(headline);
        streamStatusView.setTextColor(color);

        StringBuilder detail = new StringBuilder();
        if (active) {
            if (status.bitrateKbps > 0) detail.append(status.bitrateKbps).append(" kbps");
            if (status.fps > 0) {
                if (detail.length() > 0) detail.append(" · ");
                detail.append(status.fps).append(" fps");
            }
            if (!status.music.isEmpty()) {
                if (detail.length() > 0) detail.append('\n');
                detail.append(status.music);
            }
            if (detail.length() == 0) detail.append("Keep this notification's Stop action handy while you switch apps.");
        } else {
            detail.append("Streams your screen with tntron's music, lyrics, visualizer and reactive glow composited in.");
        }
        streamDetailView.setText(detail.toString());
        streamToggleBtn.setText(active ? "■ Stop Stream" : "▶ Start Screen Stream");
        if (streamUrlInput != null) streamUrlInput.setEnabled(!active);
        if (streamKeyInput != null) streamKeyInput.setEnabled(!active);
    }

    private EditText makeInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        et.setLayoutParams(lp);
        trackedInputs.add(et);
        return et;
    }

    private void applyTcpConnection() {
        String h = hostInput.getText().toString().trim();
        if (h.isEmpty()) h = "127.0.0.1";
        int p = 26263;
        try { p = Integer.parseInt(portInput.getText().toString().trim()); } catch (Exception ignored) {}
        String tok = tokenInput.getText().toString().trim();
        prefs.edit().putString("mode", "tcp").putString("host", h).putInt("port", p).putString("token", tok).apply();
        client.configureAndConnect(h, p, tok);
        Toast.makeText(this, "TCP connecting to " + h + ":" + p, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onConnectionChanged(boolean connected, String message) {
        headerStatusPill.setText(connected
                ? (client.getMode() == TntronRemoteClient.Mode.BLUETOOTH ? "● BT Linked" : "● TCP Linked")
                : "○ Offline");
        headerStatusPill.setTextColor(connected ? uiStyle.accent : 0xFFF87171);
        if (connDetailView != null) connDetailView.setText(message);
        refreshPairedBluetoothDevices();
        if (connected) {
            refreshAndroidStatus();
            refreshThemes();
            refreshExtensions();
        }
    }

    @Override
    public void onStatus(JSONObject st) {
        lastStatus = st;

        // Live sync full host theme + button pack!
        JSONObject styleObj = st.optJSONObject("ui_style");
        if (styleObj != null) {
            String fp = styleObj.toString();
            if (!fp.equals(lastStyleFingerprint)) {
                lastStyleFingerprint = fp;
                applyHostUiStyle(HostUiStyle.fromJson(styleObj));
            }
        }

        boolean playing = "playing".equalsIgnoreCase(st.optString("state", "stopped"));
        String title = st.optString("title", "No Active Track");
        String artist = st.optString("artist", "");
        String album = st.optString("album", "");

        titleView.setText(title.isEmpty() ? "No Active Track" : title);
        artistView.setText(artist.isEmpty() ? "tntron" : (album.isEmpty() ? artist : artist + " · " + album));

        StringBuilder meta = new StringBuilder();
        String codec = st.optString("codec", "");
        if (!codec.isEmpty() && !"null".equals(codec)) meta.append(codec.toUpperCase());
        if (st.has("bpm") && !st.isNull("bpm")) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(Math.round(st.optDouble("bpm"))).append(" BPM");
        }
        double speed = st.optDouble("speed", 1.0);
        if (meta.length() > 0) meta.append(" · ");
        meta.append(String.format("%.2fx · %s", speed, st.optString("dsp_preset", "Flat")));
        metaView.setText(meta.toString());

        float[] bands = new float[16];
        JSONArray bArr = st.optJSONArray("bands");
        if (bArr != null) {
            for (int i = 0; i < Math.min(16, bArr.length()); i++) {
                bands[i] = (float) bArr.optDouble(i, 0.0);
            }
        }
        spectrumView.updateSpectrum(bands, uiStyle.accent, playing);

        double pos = st.optDouble("position", 0.0);
        double dur = st.optDouble("duration", 0.0);
        if (!userSeeking) {
            timeLeftView.setText(ThemeColors.formatTime(pos));
            timeRightView.setText(ThemeColors.formatTime(dur));
            seekBar.setProgress(dur > 0 ? (int) Math.round((pos / dur) * 1000.0) : 0);
        }

        playPauseBtn.setText(playing ? "⏸ Pause" : "▶ Play");
        shuffleBtn.setText("🔀 " + (st.optBoolean("shuffle", false) ? "ON" : "Off"));
        loopBtn.setText("🔁 " + st.optString("loop_mode", "All"));
        favBtn.setText(st.optBoolean("is_favorite", false) ? "♥ Fav" : "♡ Fav");

        if (!userVolDragging) {
            int vol = (int) Math.round(st.optDouble("volume", 100.0));
            volBar.setProgress(vol);
            volLabel.setText("PC Volume: " + vol + "%" + (st.optBoolean("muted", false) ? " (Muted)" : ""));
        }
        muteBtn.setText(st.optBoolean("muted", false) ? "Unmute" : "Mute");

        String currLyric = st.optString("lyric", "");
        lyricCurrView.setText(currLyric.isEmpty() ? "No synced lyrics for current track" : currLyric);
        lyricCurrView.setTextColor(currLyric.isEmpty() ? uiStyle.muted : uiStyle.accent);
        JSONArray lw = st.optJSONArray("lyrics_window");
        if (lw != null && lw.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lw.length(); i++) {
                if (i > 0) sb.append('\n');
                sb.append(lw.optString(i, ""));
            }
            lyricWindowView.setText(sb.toString());
        } else {
            lyricWindowView.setText("");
        }

        if (!userSpeedDragging) {
            speedLabel.setText(String.format("Speed: %.2fx", speed));
            speedBar.setProgress(Math.max(0, Math.min(55, (int) Math.round((speed - 0.25) / 0.05))));
        }
        pitchLabel.setText(String.format("Pitch: %+.1f st · Link: %s",
                st.optDouble("pitch_st", 0.0), st.optBoolean("link_pitch", false) ? "ON" : "OFF"));
        dspSummaryView.setText("Active Preset: " + st.optString("dsp_preset", "Flat")
                + (st.optBoolean("spatial_on", false) ? String.format(" · 8D ON (%.2f Hz)", st.optDouble("spatial_hz", 0.08)) : ""));
        eqLabel.setText(String.format("Bass %+d dB · Mid %+d dB · Treble %+d dB",
                st.optInt("bass_db", 0), st.optInt("mid_db", 0), st.optInt("treble_db", 0)));
        String aStr = st.isNull("ab_loop_a") ? "--" : ThemeColors.formatTime(st.optDouble("ab_loop_a"));
        String bStr = st.isNull("ab_loop_b") ? "--" : ThemeColors.formatTime(st.optDouble("ab_loop_b"));
        abLabel.setText("A-B Loop: A=" + aStr + "  B=" + bStr);
        sleepLabel.setText(st.isNull("sleep_remaining_sec")
                ? "Sleep Timer: Off"
                : ("Sleep Timer: " + ThemeColors.formatTime(st.optDouble("sleep_remaining_sec")) + " left"));
    }

    @Override
    public void onCoverChanged(Bitmap cover) {
        coverBitmap = cover;
        if (cover != null) coverView.setImageBitmap(cover);
        else coverView.setImageResource(R.mipmap.ic_launcher);
    }

    private void sendSeekDelta(long delta) {
        client.sendWith("seek", o -> { try { o.put("delta", delta); } catch (Exception ignored) {} }, null);
    }

    private void sendPitch(Double value, Double delta, Boolean link, Boolean formant) {
        client.sendWith("pitch", o -> {
            try {
                if (value != null) o.put("value", value);
                if (delta != null) o.put("delta", delta);
                if (link != null) o.put("link_pitch", link);
                if (formant != null) o.put("preserve_formant", formant);
            } catch (Exception ignored) {}
        }, null);
    }

    private void sendEq(String cmd, int delta) {
        client.sendWith(cmd, o -> { try { o.put("delta", delta); } catch (Exception ignored) {} }, null);
    }

    private void sendAb(String action) {
        client.sendWith("ab_loop", o -> { try { o.put("action", action); } catch (Exception ignored) {} }, null);
    }

    private void sendSleep(Integer mins) {
        client.sendWith("sleep", o -> {
            try {
                if (mins != null) o.put("minutes", mins);
                else o.put("minutes", JSONObject.NULL);
            } catch (Exception ignored) {}
        }, null);
    }

    private void switchSource(String src) {
        client.sendWith("switch_audio_source", o -> { try { o.put("source", src); } catch (Exception ignored) {} },
                r -> refreshAndroidStatus());
    }

    private void sendAndroidMedia(String action) {
        client.sendWith("android_media", o -> { try { o.put("action", action); } catch (Exception ignored) {} },
                r -> refreshAndroidStatus());
    }

    private void refreshLibrary() {
        String q = searchInput != null ? searchInput.getText().toString().trim() : "";
        client.sendWith("get_library", o -> {
            try {
                if (!q.isEmpty()) o.put("query", q);
                o.put("limit", 80);
            } catch (Exception ignored) {}
        }, resp -> {
            if (resp != null && resp.has("library") && !resp.isNull("library")) {
                lastLibrary = resp.optJSONObject("library");
                renderLibraryList();
            }
        });
    }

    private void renderLibraryList() {
        libraryListContainer.removeAllViews();
        int rowStroke = uiStyle.isLight ? 0x18000000 : 0x18FFFFFF;
        if (libMode == 0) {
            JSONArray tracks = lastLibrary.optJSONArray("tracks");
            if (tracks == null || tracks.length() == 0) {
                libraryListContainer.addView(makeMutedLabel("No tracks found."));
                return;
            }
            for (int i = 0; i < tracks.length(); i++) {
                JSONObject t = tracks.optJSONObject(i);
                if (t == null) continue;
                String path = t.optString("path", "");
                LinearLayout row = makeRow();
                row.setBackground(roundedBg(uiStyle.card, rowStroke, 10));
                row.setPadding(dp(10), dp(8), dp(8), dp(8));

                LinearLayout info = new LinearLayout(this);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView tv1 = new TextView(this);
                tv1.setText(t.optString("title", "Track"));
                tv1.setTextColor(uiStyle.text);
                tv1.setTextSize(13f);
                tv1.setMaxLines(1);
                tv1.setEllipsize(TextUtils.TruncateAt.END);
                TextView tv2 = new TextView(this);
                tv2.setText(t.optString("artist", "") + " · " + ThemeColors.formatTime(t.optDouble("duration", 0)));
                tv2.setTextColor(uiStyle.muted);
                tv2.setTextSize(11f);
                tv2.setMaxLines(1);
                info.addView(tv1);
                info.addView(tv2);
                info.setOnClickListener(v -> client.sendWith("play_path", o -> { try { o.put("path", path); } catch (Exception ignored) {} }, null));
                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(makeDynamicBtn("+Q", false, v -> client.sendWith("add_to_queue", o -> { try { o.put("path", path); } catch (Exception ignored) {} }, null)));
                libraryListContainer.addView(row);
            }
        } else if (libMode == 1) {
            JSONArray folders = lastLibrary.optJSONArray("folders");
            if (folders == null || folders.length() == 0) {
                libraryListContainer.addView(makeMutedLabel("No folders found."));
                return;
            }
            for (int i = 0; i < folders.length(); i++) {
                JSONObject f = folders.optJSONObject(i);
                if (f == null) continue;
                String path = f.optString("path", "");
                LinearLayout row = makeRow();
                row.setBackground(roundedBg(uiStyle.card, rowStroke, 10));
                row.setPadding(dp(10), dp(8), dp(8), dp(8));
                TextView tv = new TextView(this);
                tv.setText("📁 " + f.optString("name", "Folder") + " (" + f.optInt("track_count", 0) + ")");
                tv.setTextColor(uiStyle.text);
                tv.setTextSize(13f);
                row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(makeDynamicBtn("▶ Play", true, v -> client.sendWith("play_folder", o -> { try { o.put("path", path); o.put("shuffle", false); } catch (Exception ignored) {} }, null)));
                row.addView(makeDynamicBtn("🔀", false, v -> client.sendWith("play_folder", o -> { try { o.put("path", path); o.put("shuffle", true); } catch (Exception ignored) {} }, null)));
                libraryListContainer.addView(row);
            }
        } else {
            libraryListContainer.addView(makeDynamicBtn("Clear Queue", false, v -> client.sendCmd("clear_queue")));
            addQueueItems(lastStatus.optJSONArray("queue_items"), true, rowStroke);
            addQueueItems(lastStatus.optJSONArray("playlist_items"), false, rowStroke);
        }
    }

    private void addQueueItems(JSONArray arr, boolean queued, int rowStroke) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            int idx = item.optInt("playlist_index", i);
            LinearLayout row = makeRow();
            row.setBackground(roundedBg(uiStyle.card, rowStroke, 10));
            row.setPadding(dp(10), dp(8), dp(8), dp(8));
            TextView tv = new TextView(this);
            String prefix = queued ? "[Q] " : (item.optBoolean("is_current", false) ? "▶ " : "");
            tv.setText(prefix + item.optString("title", ""));
            tv.setTextColor(item.optBoolean("is_current", false) ? uiStyle.accent : uiStyle.text);
            tv.setTextSize(13f);
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(makeDynamicBtn("▶", false, v -> client.sendWith(queued ? "play_queue_item" : "play_upcoming",
                    o -> { try { o.put("index", idx); } catch (Exception ignored) {} }, null)));
            libraryListContainer.addView(row);
        }
    }

    private void refreshAndroidStatus() {
        client.sendWith("get_android_status", null, resp -> {
            if (resp != null && resp.has("android") && !resp.isNull("android")) {
                lastAndroidStatus = resp.optJSONObject("android");
                renderAudioBtStatus();
            }
        });
    }

    private void renderAudioBtStatus() {
        String src = lastAndroidStatus.optString("active_source", "pc");
        boolean rev = lastAndroidStatus.optBoolean("reverse_bt_active", false);
        audioSourceSummary.setText("Active Source: " + ("android".equals(src) ? "Android (Reverse BT)" : "PC (tntron)")
                + (rev ? " · A2DP Stream Active" : ""));

        JSONArray players = lastAndroidStatus.optJSONArray("media_players");
        if (players != null && players.length() > 0) {
            JSONObject p = players.optJSONObject(0);
            String title = p.optString("title", "");
            avrcpTitleView.setText(title.isEmpty() ? p.optString("device_name", "Bluetooth Player") : title);
            avrcpSubView.setText(p.optString("artist", "") + " · " + p.optString("status", "idle").toUpperCase());
        } else {
            avrcpTitleView.setText("No active Bluetooth media player");
            avrcpSubView.setText("Connect phone via Bluetooth & play audio to control via AVRCP");
        }

        sinksContainer.removeAllViews();
        JSONArray sinks = lastAndroidStatus.optJSONArray("sinks");
        if (sinks != null && sinks.length() > 0) {
            for (int i = 0; i < sinks.length(); i++) {
                JSONObject s = sinks.optJSONObject(i);
                if (s == null) continue;
                String name = s.optString("name", "");
                String desc = s.optString("description", name);
                boolean def = s.optBoolean("is_default", false);
                Button b = makeDynamicBtn((def ? "✓ " : "") + (s.optBoolean("is_bluetooth", false) ? "[BT] " : "") + desc,
                        def, v -> client.sendWith("set_audio_sink", o -> { try { o.put("sink_name", name); } catch (Exception ignored) {} },
                                r -> refreshAndroidStatus()));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(6);
                sinksContainer.addView(b, lp);
            }
        } else {
            sinksContainer.addView(makeMutedLabel("No PipeWire sinks reported."));
        }

        btDevicesContainer.removeAllViews();
        JSONArray devs = lastAndroidStatus.optJSONArray("devices");
        if (devs != null && devs.length() > 0) {
            for (int i = 0; i < devs.length(); i++) {
                JSONObject d = devs.optJSONObject(i);
                if (d == null) continue;
                String path = d.optString("object_path", "");
                String name = d.optString("alias", d.optString("name", d.optString("address", "Device")));
                boolean conn = d.optBoolean("connected", false);
                LinearLayout row = makeRow();
                TextView tv = new TextView(this);
                tv.setText((conn ? "● " : "○ ") + name);
                tv.setTextColor(conn ? uiStyle.accent : uiStyle.text);
                tv.setTextSize(13f);
                row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(makeDynamicBtn(conn ? "Disconnect" : "Connect", false, v ->
                        client.sendWith(conn ? "bt_disconnect" : "bt_connect",
                                o -> { try { o.put("device_path", path); } catch (Exception ignored) {} },
                                r -> refreshAndroidStatus())));
                row.addView(makeDynamicBtn("Stream -> PC", true, v ->
                        client.sendWith("bt_reverse_audio",
                                o -> { try { o.put("device_path", path); } catch (Exception ignored) {} },
                                r -> refreshAndroidStatus())));
                btDevicesContainer.addView(row);
            }
        } else {
            btDevicesContainer.addView(makeMutedLabel("No paired Bluetooth devices."));
        }
    }

    private void refreshThemes() {
        client.sendWith("get_themes", null, resp -> {
            if (resp != null && resp.has("themes") && !resp.isNull("themes")) {
                lastThemes = resp.optJSONArray("themes");
                themesContainer.removeAllViews();
                if (lastThemes == null) return;
                LinearLayout curRow = null;
                for (int i = 0; i < lastThemes.length(); i++) {
                    if (i % 3 == 0) {
                        curRow = makeRow();
                        themesContainer.addView(curRow);
                    }
                    JSONObject th = lastThemes.optJSONObject(i);
                    if (th == null) continue;
                    String slug = th.optString("slug", "openify");
                    String lbl = th.optString("label", slug);
                    boolean active = slug.equalsIgnoreCase(lastStatus.optString("active_theme", ""));
                    addWeightedBtn(curRow, makeDynamicBtn((active ? "✓ " : "") + lbl, active, v ->
                            client.sendWith("set_theme", o -> { try { o.put("slug", slug); } catch (Exception ignored) {} }, null)), 1f);
                }
            }
        });
    }

    private void refreshExtensions() {
        client.sendWith("get_extensions", null, resp -> {
            if (resp != null && resp.has("extensions") && !resp.isNull("extensions")) {
                lastExtensions = resp.optJSONArray("extensions");
                extensionsContainer.removeAllViews();
                if (lastExtensions == null) return;
                for (int i = 0; i < lastExtensions.length(); i++) {
                    JSONObject ext = lastExtensions.optJSONObject(i);
                    if (ext == null) continue;
                    String id = ext.optString("id", "");
                    String name = ext.optString("name", id);
                    boolean en = ext.optBoolean("enabled", false);
                    LinearLayout row = makeRow();
                    TextView tv = new TextView(this);
                    tv.setText(name);
                    tv.setTextColor(en ? uiStyle.accent : uiStyle.text);
                    tv.setTextSize(13f);
                    row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.addView(makeDynamicBtn(en ? "ON" : "OFF", en, v ->
                            client.sendWith("toggle_extension", o -> { try { o.put("id", id); } catch (Exception ignored) {} },
                                    r -> refreshExtensions())));
                    extensionsContainer.addView(row);
                }
            }
        });
    }
}
