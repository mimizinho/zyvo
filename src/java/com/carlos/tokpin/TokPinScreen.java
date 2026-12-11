package com.carlos.tokpin;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Tela 100% nativa do TokPin (sem WebView).
 * Reaproveita o AndroidDownloader do MainActivity para baixar, checar e abrir arquivos.
 */
public class TokPinScreen {

    // ---- paleta (a mesma do index.html) ----
    static final int CYAN = 0xFF00E5FF;      // --violet no CSS
    static final int VIOLET = 0xFF9B7BE0;    // --blue no CSS
    static final int PINK = 0xFFFF1F6B;      // --cyan no CSS
    static final int WHITE = 0xFFF5F4F7;
    static final int MUTED = 0xFF928FA0;
    static final int LINE = 0x1AF5F4F7;
    static final int LILAC = 0xFFA78BFA;

    static final String API_PINTEREST = "https://pintt-resolver.franciscoviei123.workers.dev/api/resolve";
    static final String API_PINTEREST_DOWNLOAD = "https://pintt-resolver.franciscoviei123.workers.dev/api/download";
    static final String API_TIKWM = "https://www.tikwm.com/api/";
    static final String UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36 TokPinApp/1.0.0";
    static final String PREF_KEY = "downloaded_videos_v1";

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final MainActivity act;
    private final MainActivity.AndroidDownloader dl;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newFixedThreadPool(3);
    private final float density;
    private final SharedPreferences prefs;
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    // ---- views ----
    private FrameLayout rootView;
    private LinearLayout page;
    private EditText input;
    private View pasteBtn, clearBtn;
    private Chip chipPin, chipTok;
    private LinearLayout goBtn;
    private TextView goLabel;
    private TextView statusEl;
    private LinearLayout resultEl;
    private TextView resultTitle, dlBtn;

    private FrameLayout playerBox, playBig;
    private VideoView vv;
    private ImageView poster, pcPlayIcon, pcMuteIcon;
    private TextView curTime, durTime, playerMsg;
    private LinearLayout controls;
    private SeekBar seek;
    private MediaPlayer mp;
    private boolean playing = false, muted = false;

    private FrameLayout historyScreen;
    private LinearLayout historyList;
    private TextView historyCount, historyClear;
    private View backdrop;
    private LinearLayout sheet;
    private boolean historyOpen = false, sheetOpen = false;

    // ---- estado do vídeo atual ----
    private String curDownloadUrl, curFilename, curTitle, curVideoUrl, curThumb;

    private static class Resolved {
        String previewUrl, thumbUrl, videoUrl, title, downloadUrl, filename;
    }

    public TokPinScreen(MainActivity activity, MainActivity.AndroidDownloader downloader) {
        act = activity;
        dl = downloader;
        density = act.getResources().getDisplayMetrics().density;
        prefs = act.getSharedPreferences("tokpin", Context.MODE_PRIVATE);
        act.getWindow().setStatusBarColor(0xFF08060D);
        act.getWindow().setNavigationBarColor(0xFF120A1F);
        build();
    }

    public View root() { return rootView; }

    /** Retorna true se consumiu o "voltar". */
    public boolean onBack() {
        if (sheetOpen) { closeSheet(); return true; }
        if (historyOpen) { closeHistory(); return true; }
        return false;
    }

    // =====================================================================
    //  helpers de UI
    // =====================================================================
    private int dp(float v) { return Math.round(v * density); }

    private GradientDrawable shape(int fill, float radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(Math.max(1, dp(1)), stroke);
        return d;
    }

    private GradientDrawable brand(float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{CYAN, VIOLET, PINK});
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable oval(int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        return d;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private ImageView icon(int res, int color) {
        ImageView v = new ImageView(act);
        v.setImageResource(res);
        v.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        return v;
    }

    private void gradientText(TextView t, int[] colors, float[] pos) {
        float w = t.getPaint().measureText(t.getText().toString());
        t.getPaint().setShader(new LinearGradient(0, 0, Math.max(w, 1f), 0, colors, pos, Shader.TileMode.CLAMP));
    }

    private View glow(int color) {
        View v = new View(act);
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(dp(300));
        g.setGradientCenter(0.5f, 0f);
        g.setColors(new int[]{color, color & 0x00FFFFFF});
        v.setBackground(g);
        return v;
    }

    private GradientDrawable screenBg() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF08060D, 0xFF0D0A16, 0xFF120A1F});
    }

    private void roundClip(View v, final int radiusPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);
    }

    private void press(View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View x, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) x.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start();
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                    x.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                return false;
            }
        });
    }

    private FrameLayout circleButton(int iconRes, int tint, float iconDp, int fill, float sizeDp) {
        FrameLayout f = new FrameLayout(act);
        f.setBackground(oval(fill));
        ImageView ic = icon(iconRes, tint);
        f.addView(ic, new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return f;
    }

    private Bitmap assetBitmap(String name) {
        try {
            InputStream in = act.getAssets().open(name);
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Exception e) { return null; }
    }

    // ---- chip de plataforma ----
    private class Chip {
        LinearLayout box;
        View dot;
        TextView label;
        int onStroke, onFill;
        boolean gradientDot;

        Chip(String name, int onStroke, int onFill, boolean gradientDot) {
            this.onStroke = onStroke;
            this.onFill = onFill;
            this.gradientDot = gradientDot;
            box = new LinearLayout(act);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setPadding(dp(12), dp(7), dp(12), dp(7));
            dot = new View(act);
            box.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            label = text(name, 12.5f, MUTED, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.leftMargin = dp(7);
            box.addView(label, lp);
            set(false);
        }

        void set(boolean on) {
            box.setBackground(shape(on ? onFill : 0xFF161325, 99, on ? onStroke : LINE));
            label.setTextColor(on ? WHITE : MUTED);
            if (!on) dot.setBackground(oval(0xFF2B2644));
            else if (gradientDot) {
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{CYAN, PINK});
                g.setShape(GradientDrawable.OVAL);
                dot.setBackground(g);
            } else dot.setBackground(oval(onStroke));
        }
    }

    // =====================================================================
    //  construção da tela
    // =====================================================================
    private void build() {
        rootView = new FrameLayout(act);
        rootView.setBackground(screenBg());
        rootView.addView(glow(0x4D00E5FF), new FrameLayout.LayoutParams(MATCH, dp(420)));

        ScrollView sv = new ScrollView(act);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rootView.addView(sv, new FrameLayout.LayoutParams(MATCH, MATCH));

        FrameLayout wrap = new FrameLayout(act);
        sv.addView(wrap, new ViewGroup.LayoutParams(MATCH, WRAP));

        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        page = new LinearLayout(act);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(dp(22), dp(34), dp(22), dp(40));
        wrap.addView(page, new FrameLayout.LayoutParams(Math.min(screenW, dp(460)), WRAP,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        buildHeader();
        buildCard();
        buildStatusAndResult();
        buildTrust();

        buildFab();
        buildHistory();
        buildSheet();

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) { syncInput(); }
        });
        syncInput();

        // entrada animada, escalonada
        for (int i = 0; i < page.getChildCount(); i++) {
            View c = page.getChildAt(i);
            c.setAlpha(0f);
            c.setTranslationY(dp(16));
            c.animate().alpha(1f).translationY(0f).setStartDelay(80L * i).setDuration(550)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private void buildHeader() {
        ImageView logo = new ImageView(act);
        logo.setImageBitmap(assetBitmap("tokpin-icon.png"));
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        roundClip(logo, dp(22));
        LinearLayout.LayoutParams lpLogo = new LinearLayout.LayoutParams(dp(88), dp(88));
        lpLogo.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(logo, lpLogo);

        TextView word = text("TokPin", 26, WHITE, true);
        gradientText(word, new int[]{CYAN, VIOLET, PINK}, new float[]{0f, 0.55f, 1f});
        LinearLayout.LayoutParams lpWord = new LinearLayout.LayoutParams(WRAP, WRAP);
        lpWord.gravity = Gravity.CENTER_HORIZONTAL;
        lpWord.topMargin = dp(10);
        lpWord.bottomMargin = dp(26);
        page.addView(word, lpWord);

        TextView h1a = text("Cole o link.", 32, WHITE, true);
        h1a.setLetterSpacing(-0.025f);
        LinearLayout.LayoutParams lpA = new LinearLayout.LayoutParams(WRAP, WRAP);
        lpA.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(h1a, lpA);

        TextView h1b = text("Baixe o vídeo.", 32, WHITE, true);
        h1b.setLetterSpacing(-0.025f);
        gradientText(h1b, new int[]{WHITE, VIOLET, PINK}, new float[]{0.25f, 0.7f, 1f});
        LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(WRAP, WRAP);
        lpB.gravity = Gravity.CENTER_HORIZONTAL;
        lpB.bottomMargin = dp(8);
        page.addView(h1b, lpB);

        TextView sub = text("Pinterest e TikTok em um só lugar, direto na sua galeria.", 15, MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams lpSub = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpSub.bottomMargin = dp(18);
        page.addView(sub, lpSub);

        LinearLayout chips = new LinearLayout(act);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_HORIZONTAL);
        chipPin = new Chip("Pinterest", 0xFFE60023, 0x1FE60023, false);
        chipTok = new Chip("TikTok", CYAN, 0x1A00E5FF, true);
        LinearLayout.LayoutParams lpc = new LinearLayout.LayoutParams(WRAP, WRAP);
        lpc.setMargins(dp(4), 0, dp(4), 0);
        chips.addView(chipPin.box, lpc);
        chips.addView(chipTok.box, lpc);
        LinearLayout.LayoutParams lpChips = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpChips.bottomMargin = dp(14);
        page.addView(chips, lpChips);
    }

    private GradientDrawable inputBg(boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x00000000);
        d.setCornerRadius(dp(18));
        if (focused) d.setStroke(dp(1.5f), 0xAAA78BFA);
        return d;
    }

    private void buildCard() {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(8), dp(8), dp(8), dp(8));
        card.setBackground(shape(0xA6100E17, 18, LINE));
        page.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));

        final FrameLayout inputWrap = new FrameLayout(act);
        inputWrap.setBackground(inputBg(false));
        LinearLayout.LayoutParams lpIw = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpIw.bottomMargin = dp(8);
        card.addView(inputWrap, lpIw);

        input = new EditText(act);
        input.setHint("Cole o link aqui");
        input.setHintTextColor(0xFF726F80);
        input.setTextColor(WHITE);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setBackground(null);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setPadding(dp(14), dp(14), dp(100), dp(14));
        input.setMinHeight(dp(58));
        input.setEllipsize(TextUtils.TruncateAt.END);
        inputWrap.addView(input, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL));
        input.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) { inputWrap.setBackground(inputBg(has)); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent ev) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_NULL) {
                    handleFetch();
                    return true;
                }
                return false;
            }
        });

        // botão "Colar"
        LinearLayout paste = new LinearLayout(act);
        paste.setOrientation(LinearLayout.HORIZONTAL);
        paste.setGravity(Gravity.CENTER);
        paste.setPadding(dp(12), 0, dp(14), 0);
        paste.setBackground(shape(0xFF1D1932, 12, 0));
        ImageView pi = icon(R.drawable.ic_paste, CYAN);
        paste.addView(pi, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView pt = text("Colar", 13, WHITE, true);
        LinearLayout.LayoutParams lpPt = new LinearLayout.LayoutParams(WRAP, WRAP);
        lpPt.leftMargin = dp(6);
        paste.addView(pt, lpPt);
        FrameLayout.LayoutParams lpPaste = new FrameLayout.LayoutParams(WRAP, dp(40), Gravity.END | Gravity.CENTER_VERTICAL);
        lpPaste.rightMargin = dp(8);
        inputWrap.addView(paste, lpPaste);
        pasteBtn = paste;
        press(paste);
        paste.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pasteFromClipboard(); }
        });

        // botão limpar (X)
        FrameLayout clear = new FrameLayout(act);
        clear.setBackground(oval(0x14F5F4F7));
        clear.addView(icon(R.drawable.ic_x, MUTED), new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        FrameLayout.LayoutParams lpClear = new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.END | Gravity.CENTER_VERTICAL);
        lpClear.rightMargin = dp(10);
        inputWrap.addView(clear, lpClear);
        clearBtn = clear;
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { input.setText(""); input.requestFocus(); }
        });

        // botão principal
        goBtn = new LinearLayout(act);
        goBtn.setOrientation(LinearLayout.HORIZONTAL);
        goBtn.setGravity(Gravity.CENTER);
        goBtn.setBackground(brand(18));
        goBtn.setMinimumHeight(dp(58));
        goBtn.addView(icon(R.drawable.ic_download, 0xFFFFFFFF), new LinearLayout.LayoutParams(dp(18), dp(18)));
        goLabel = text("Baixar vídeo", 17, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams lpGl = new LinearLayout.LayoutParams(WRAP, WRAP);
        lpGl.leftMargin = dp(8);
        goBtn.addView(goLabel, lpGl);
        card.addView(goBtn, new LinearLayout.LayoutParams(MATCH, dp(58)));
        press(goBtn);
        goBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { handleFetch(); }
        });
    }

    private void buildStatusAndResult() {
        statusEl = text("", 13.5f, 0xFFCFD0F7, false);
        statusEl.setPadding(dp(14), dp(12), dp(14), dp(12));
        statusEl.setBackground(shape(0x1A9B7BE0, 10, 0x409B7BE0));
        statusEl.setLineSpacing(0, 1.15f);
        statusEl.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpS = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpS.topMargin = dp(12);
        page.addView(statusEl, lpS);

        resultEl = new LinearLayout(act);
        resultEl.setOrientation(LinearLayout.VERTICAL);
        resultEl.setPadding(dp(8), dp(8), dp(8), dp(8));
        resultEl.setBackground(shape(0xA6100E17, 20, LINE));
        resultEl.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpR.topMargin = dp(16);
        page.addView(resultEl, lpR);

        buildPlayer();

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(6), dp(14), dp(6), dp(6));
        resultEl.addView(body, new LinearLayout.LayoutParams(MATCH, WRAP));

        resultTitle = text("vídeo encontrado", 14, WHITE, true);
        resultTitle.setMaxLines(2);
        resultTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lpT = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpT.bottomMargin = dp(12);
        body.addView(resultTitle, lpT);

        dlBtn = text("Salvar MP4", 15.5f, 0xFFFFFFFF, true);
        dlBtn.setGravity(Gravity.CENTER);
        dlBtn.setPadding(dp(14), dp(14), dp(14), dp(14));
        body.addView(dlBtn, new LinearLayout.LayoutParams(MATCH, WRAP));
        press(dlBtn);
        setDlButton(true, "Salvar MP4");
        dlBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { handleDownloadClick(); }
        });
    }

    private void buildPlayer() {
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        int playerH = Math.min((int) (screenH * 0.58f), dp(430));

        playerBox = new FrameLayout(act);
        playerBox.setBackgroundColor(0xFF000000);
        resultEl.addView(playerBox, new LinearLayout.LayoutParams(MATCH, playerH));

        vv = new VideoView(act);
        playerBox.addView(vv, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));

        poster = new ImageView(act);
        poster.setScaleType(ImageView.ScaleType.FIT_CENTER);
        poster.setBackgroundColor(0xFF000000);
        poster.setVisibility(View.GONE);
        playerBox.addView(poster, new FrameLayout.LayoutParams(MATCH, MATCH));

        playBig = new FrameLayout(act);
        GradientDrawable pb = brand(0);
        pb.setShape(GradientDrawable.OVAL);
        playBig.setBackground(pb);
        FrameLayout.LayoutParams lpIc = new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER);
        lpIc.leftMargin = dp(3);
        playBig.addView(icon(R.drawable.ic_play, 0xFFFFFFFF), lpIc);
        playerBox.addView(playBig, new FrameLayout.LayoutParams(dp(68), dp(68), Gravity.CENTER));
        playBig.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { togglePlay(); }
        });

        // barra de controles
        controls = new LinearLayout(act);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(10), dp(28), dp(10), dp(8));
        controls.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xC7000000, 0x00000000}));
        playerBox.addView(controls, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));

        FrameLayout pcPlay = new FrameLayout(act);
        pcPlayIcon = icon(R.drawable.ic_play, 0xFFFFFFFF);
        pcPlay.addView(pcPlayIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        controls.addView(pcPlay, new LinearLayout.LayoutParams(dp(32), dp(32)));
        pcPlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { togglePlay(); }
        });

        curTime = text("0:00", 11.5f, 0xD9F5F4F7, false);
        curTime.setGravity(Gravity.CENTER);
        controls.addView(curTime, new LinearLayout.LayoutParams(dp(34), WRAP));

        seek = new SeekBar(act);
        seek.setMax(1000);
        seek.setProgressTintList(ColorStateList.valueOf(VIOLET));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x38F5F4F7));
        seek.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        controls.addView(seek, new LinearLayout.LayoutParams(0, WRAP, 1f));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                int d = vv.getDuration();
                if (d > 0) {
                    int pos = (int) ((long) d * p / 1000L);
                    vv.seekTo(pos);
                    curTime.setText(fmt(pos));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        durTime = text("0:00", 11.5f, 0xD9F5F4F7, false);
        durTime.setGravity(Gravity.CENTER);
        controls.addView(durTime, new LinearLayout.LayoutParams(dp(34), WRAP));

        FrameLayout pcMute = new FrameLayout(act);
        pcMuteIcon = icon(R.drawable.ic_volume, 0xFFFFFFFF);
        pcMute.addView(pcMuteIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        controls.addView(pcMute, new LinearLayout.LayoutParams(dp(32), dp(32)));
        pcMute.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                muted = !muted;
                applyVolume();
                pcMuteIcon.setImageResource(muted ? R.drawable.ic_mute : R.drawable.ic_volume);
            }
        });

        // mensagem de erro
        playerMsg = new TextView(act);
        playerMsg.setText("Não deu para mostrar a prévia\nVocê ainda pode salvar o vídeo normalmente.");
        playerMsg.setTextColor(WHITE);
        playerMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        playerMsg.setGravity(Gravity.CENTER);
        playerMsg.setPadding(dp(24), dp(24), dp(24), dp(24));
        playerMsg.setBackgroundColor(0xE606050A);
        playerMsg.setVisibility(View.GONE);
        playerBox.addView(playerMsg, new FrameLayout.LayoutParams(MATCH, MATCH));

        playerBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { togglePlay(); }
        });

        vv.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer m) {
                mp = m;
                applyVolume();
                durTime.setText(fmt(vv.getDuration()));
                if (!playing) vv.seekTo(1);
            }
        });
        vv.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override public void onCompletion(MediaPlayer m) {
                playing = false;
                ui.removeCallbacks(tick);
                seek.setProgress(0);
                curTime.setText("0:00");
                updatePlayUi();
            }
        });
        vv.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer m, int what, int extra) {
                playing = false;
                ui.removeCallbacks(tick);
                playerMsg.setVisibility(View.VISIBLE);
                playBig.setVisibility(View.GONE);
                controls.setVisibility(View.GONE);
                return true;
            }
        });
    }

    private void buildTrust() {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpRow = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpRow.topMargin = dp(30);
        page.addView(row, lpRow);
        row.addView(trustItem(R.drawable.ic_lock, PINK, 0x24FF1F6B, "Sem login", "Cole e baixe"));
        row.addView(trustItem(R.drawable.ic_check, CYAN, 0x1F00E5FF, "Sem marca d’água", "Qualidade original"));
        row.addView(trustItem(R.drawable.ic_bolt, LILAC, 0x26A78BFA, "Rápido", "Em segundos"));
    }

    private View trustItem(int res, int tint, int tintBg, String title, String small) {
        LinearLayout it = new LinearLayout(act);
        it.setOrientation(LinearLayout.VERTICAL);
        it.setPadding(dp(10), dp(14), dp(10), dp(14));
        it.setBackground(shape(0xFF161325, 16, LINE));
        FrameLayout box = new FrameLayout(act);
        box.setBackground(shape(tintBg, 11, 0));
        box.addView(icon(res, tint), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        LinearLayout.LayoutParams lpBox = new LinearLayout.LayoutParams(dp(34), dp(34));
        lpBox.bottomMargin = dp(8);
        it.addView(box, lpBox);
        it.addView(text(title, 12, WHITE, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        it.addView(text(small, 11.5f, MUTED, false), new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        lp.setMargins(dp(5), 0, dp(5), 0);
        it.setLayoutParams(lp);
        return it;
    }

    private void buildFab() {
        FrameLayout fab = new FrameLayout(act);
        fab.setBackground(oval(0xFF100E17));
        fab.setElevation(dp(6));
        fab.addView(icon(R.drawable.ic_history, WHITE), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        lp.topMargin = dp(14);
        lp.rightMargin = dp(18);
        rootView.addView(fab, lp);
        press(fab);
        fab.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openHistory(); }
        });
    }

    private void buildHistory() {
        historyScreen = new FrameLayout(act);
        historyScreen.setBackground(screenBg());
        historyScreen.setClickable(true);
        historyScreen.setVisibility(View.GONE);
        historyScreen.addView(glow(0x3800E5FF), new FrameLayout.LayoutParams(MATCH, dp(300)));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        historyScreen.addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(20), dp(16), dp(8));
        col.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        FrameLayout back = circleButton(R.drawable.ic_back, WHITE, 20, 0x12F5F4F7, 40);
        header.addView(back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeHistory(); }
        });

        LinearLayout titles = new LinearLayout(act);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpTi = new LinearLayout.LayoutParams(0, WRAP, 1f);
        lpTi.leftMargin = dp(12);
        header.addView(titles, lpTi);
        titles.addView(text("Histórico", 22, WHITE, true));
        historyCount = text("", 12.5f, MUTED, false);
        historyCount.setMinHeight(dp(16));
        titles.addView(historyCount);

        historyClear = text("Limpar", 13, 0xFFFF8FA3, true);
        historyClear.setPadding(dp(14), dp(9), dp(14), dp(9));
        historyClear.setBackground(shape(0x1FFF8FA3, 99, 0));
        header.addView(historyClear, new LinearLayout.LayoutParams(WRAP, WRAP));
        historyClear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSheet(); }
        });

        ScrollView hs = new ScrollView(act);
        hs.setVerticalScrollBarEnabled(false);
        col.addView(hs, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        historyList = new LinearLayout(act);
        historyList.setOrientation(LinearLayout.VERTICAL);
        historyList.setPadding(dp(16), dp(12), dp(16), dp(28));
        hs.addView(historyList, new ViewGroup.LayoutParams(MATCH, WRAP));

        rootView.addView(historyScreen, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private void buildSheet() {
        backdrop = new View(act);
        backdrop.setBackgroundColor(0x8C000000);
        backdrop.setAlpha(0f);
        backdrop.setVisibility(View.GONE);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeSheet(); }
        });
        rootView.addView(backdrop, new FrameLayout.LayoutParams(MATCH, MATCH));

        sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(20), dp(22), dp(20), dp(26));
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(0xFF14111D);
        float r = dp(24);
        sb.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sb.setStroke(Math.max(1, dp(1)), LINE);
        sheet.setBackground(sb);
        sheet.setClickable(true);
        sheet.setVisibility(View.GONE);

        TextView h = text("Limpar o histórico?", 17, WHITE, true);
        LinearLayout.LayoutParams lph = new LinearLayout.LayoutParams(MATCH, WRAP);
        lph.bottomMargin = dp(6);
        sheet.addView(h, lph);
        TextView p = text("Isso apaga só a lista aqui no app. Os vídeos que você já salvou continuam no aparelho.", 14, MUTED, false);
        p.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams lpp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpp.bottomMargin = dp(18);
        sheet.addView(p, lpp);

        LinearLayout actions = new LinearLayout(act);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        sheet.addView(actions, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView cancel = text("Cancelar", 15, WHITE, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(14), 0, dp(14));
        cancel.setBackground(shape(0x14F5F4F7, 12, 0));
        LinearLayout.LayoutParams lpc = new LinearLayout.LayoutParams(0, WRAP, 1f);
        lpc.rightMargin = dp(5);
        actions.addView(cancel, lpc);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeSheet(); }
        });

        TextView ok = text("Limpar", 15, 0xFFFFFFFF, true);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(0, dp(14), 0, dp(14));
        ok.setBackground(shape(0xFFFF5C7A, 12, 0));
        LinearLayout.LayoutParams lpo = new LinearLayout.LayoutParams(0, WRAP, 1f);
        lpo.leftMargin = dp(5);
        actions.addView(ok, lpo);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.edit().remove(PREF_KEY).apply();
                closeSheet();
                renderHistory();
            }
        });

        rootView.addView(sheet, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));
    }

    // =====================================================================
    //  entrada / chips / status
    // =====================================================================
    private void syncInput() {
        String v = input.getText().toString();
        chipPin.set(Pattern.compile("pin\\.it|pinterest\\.", Pattern.CASE_INSENSITIVE).matcher(v).find());
        chipTok.set(Pattern.compile("tiktok\\.com", Pattern.CASE_INSENSITIVE).matcher(v).find());
        boolean has = v.length() > 0;
        clearBtn.setVisibility(has ? View.VISIBLE : View.GONE);
        pasteBtn.setVisibility(has ? View.GONE : View.VISIBLE);
    }

    private void pasteFromClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData cd = cm.getPrimaryClip();
                if (cd != null && cd.getItemCount() > 0) {
                    CharSequence t = cd.getItemAt(0).coerceToText(act);
                    if (t != null && t.toString().trim().length() > 0) {
                        input.setText(t.toString().trim());
                        input.setSelection(input.getText().length());
                    }
                }
            }
        } catch (Exception ignored) {}
        input.requestFocus();
    }

    private void showStatus(String m) {
        statusEl.setText(m);
        statusEl.setVisibility(View.VISIBLE);
    }

    private void hideStatus() { statusEl.setVisibility(View.GONE); }

    private void setDlButton(boolean enabled, String label) {
        dlBtn.setText(label);
        if (enabled) {
            dlBtn.setBackground(brand(12));
            dlBtn.setTextColor(0xFFFFFFFF);
            dlBtn.setEnabled(true);
        } else {
            dlBtn.setBackground(shape(0x1AF5F4F7, 12, 0));
            dlBtn.setTextColor(MUTED);
            dlBtn.setEnabled(false);
        }
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Exception ignored) {}
    }

    // =====================================================================
    //  buscar link
    // =====================================================================
    private String detectPlatform(String u) {
        if (Pattern.compile("pinterest\\.[a-z.]+/pin/", Pattern.CASE_INSENSITIVE).matcher(u).find()
                || Pattern.compile("pin\\.it/", Pattern.CASE_INSENSITIVE).matcher(u).find()) return "pinterest";
        if (Pattern.compile("tiktok\\.com/", Pattern.CASE_INSENSITIVE).matcher(u).find()) return "tiktok";
        return null;
    }

    private void handleFetch() {
        final String url = input.getText().toString().trim();
        hideStatus();
        hideKeyboard();
        stopPlayer();
        resultEl.setVisibility(View.GONE);

        if (url.length() == 0) {
            showStatus("Cole o link de um vídeo do Pinterest ou do TikTok para continuar.");
            return;
        }
        final String platform = detectPlatform(url);
        if (platform == null) {
            showStatus("Esse link não parece ser do Pinterest nem do TikTok.");
            return;
        }

        goBtn.setEnabled(false);
        goBtn.setAlpha(0.55f);
        goLabel.setText("Buscando...");

        net.execute(new Runnable() {
            @Override public void run() {
                Resolved r = null;
                try {
                    r = platform.equals("pinterest") ? resolvePinterest(url) : resolveTikTok(url);
                } catch (Exception e) {
                    r = null;
                }
                final Resolved res = r;
                ui.post(new Runnable() {
                    @Override public void run() { onResolved(res); }
                });
            }
        });
    }

    private void onResolved(Resolved r) {
        goBtn.setEnabled(true);
        goBtn.setAlpha(1f);
        goLabel.setText("Baixar vídeo");
        if (r == null) {
            showStatus("Não foi possível buscar esse vídeo. Confira o link e tente de novo.");
            return;
        }
        curDownloadUrl = r.downloadUrl;
        curFilename = r.filename;
        curTitle = r.title;
        curVideoUrl = r.videoUrl;
        curThumb = r.thumbUrl;

        startPlayer(r.previewUrl, r.thumbUrl);
        resultTitle.setText(r.title);
        resultEl.setVisibility(View.VISIBLE);
        resultEl.setAlpha(0f);
        resultEl.setTranslationY(dp(10));
        resultEl.animate().alpha(1f).translationY(0f).setDuration(350).start();

        if (isDownloaded(curVideoUrl)) {
            setDlButton(false, "Já baixado");
            showStatus("Você já baixou esse vídeo antes. Cole outro link para baixar um vídeo novo.");
        } else {
            setDlButton(true, "Salvar MP4");
        }
    }

    private Resolved resolvePinterest(String url) throws Exception {
        String body = http(API_PINTEREST + "?url=" + URLEncoder.encode(url, "UTF-8"), null);
        JSONObject data = new JSONObject(body);
        String videoUrl = data.optString("videoUrl", "");
        if (videoUrl.length() == 0) throw new Exception("no_video");
        String title = data.optString("title", "");
        Resolved r = new Resolved();
        r.previewUrl = videoUrl;
        r.thumbUrl = null;
        r.videoUrl = videoUrl;
        r.title = title.length() > 0 ? title : "vídeo do Pinterest";
        r.downloadUrl = hdPinterest(videoUrl);
        r.filename = cleanName(title, "zyvo-video") + ".mp4";
        return r;
    }

        private String hdPinterest(String mp4) {
        try {
            if (mp4 == null || !mp4.contains("pinimg.com/videos/mc/")) return mp4;
            String hls = mp4.replaceAll("/videos/mc/[^/]+/", "/videos/mc/hls/").replaceAll("\\.mp4$", ".m3u8");
            String[] ln = http(hls, null).split("\n");
            String best = null; long bestPx = 0;
            for (int i = 0; i + 1 < ln.length; i++) {
                if (!ln[i].startsWith("#EXT-X-STREAM-INF") || !ln[i].contains("avc1")) continue;
                java.util.regex.Matcher m = Pattern.compile("RESOLUTION=(\\d+)x(\\d+)").matcher(ln[i]);
                if (!m.find()) continue;
                long px = Long.parseLong(m.group(1)) * Long.parseLong(m.group(2));
                String u = ln[i + 1].trim();
                if (px > bestPx && u.endsWith(".m3u8")) { bestPx = px; best = u; }
            }
            if (best == null) return mp4;
            return hls.substring(0, hls.lastIndexOf('/') + 1) + best.replace(".m3u8", ".cmfv");
        } catch (Exception e) { return mp4; }
    }

    private Resolved resolveTikTok(String url) throws Exception {
        String res = http(API_TIKWM, "url=" + URLEncoder.encode(url, "UTF-8") + "&hd=1");
        JSONObject json = new JSONObject(res);
        JSONObject d = json.optJSONObject("data");
        if (json.optInt("code", -1) != 0 || d == null) throw new Exception(json.optString("msg", "backend_error"));
        String play = d.optString("play", "");
        if (play.length() == 0) play = d.optString("hdplay", "");
        String media = absTikwm(play);
        if (media == null || media.length() == 0) throw new Exception("backend_error");
        String cover = absTikwm(d.optString("cover", ""));
        String title = d.optString("title", "");
        Resolved r = new Resolved();
        r.previewUrl = media;
        r.thumbUrl = (cover != null && cover.length() > 0) ? cover : null;
        r.videoUrl = media;
        r.title = title.length() > 0 ? title : "vídeo do TikTok";
        r.downloadUrl = media;
        r.filename = cleanName(title, "tiktok") + ".mp4";
        return r;
    }

    private String absTikwm(String u) {
        if (u != null && u.length() > 0 && u.charAt(0) == '/') return "https://www.tikwm.com" + u;
        return u;
    }

    private String cleanName(String t, String fallback) {
        String n = (t == null ? "" : t).replaceAll("\\s+", " ").replaceAll("[^a-zA-Z0-9\\u00C0-\\u00FF ]+", "").trim();
        if (n.length() > 60) n = n.substring(0, 60).trim();
        return n.length() > 0 ? n : fallback;
    }

    /** GET quando body == null, POST form quando body != null. */
    private String http(String u, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json, */*");
            if (body != null) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.close();
            }
            int code = c.getResponseCode();
            if (code >= 400) throw new IOException("http " + code);
            return new String(readAll(c.getInputStream(), 2 * 1024 * 1024), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n, total = 0;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            total += n;
            if (total > max) break;
        }
        in.close();
        return out.toByteArray();
    }

    // =====================================================================
    //  download
    // =====================================================================
    private void handleDownloadClick() {
        if (curDownloadUrl == null) return;
        if (isDownloaded(curVideoUrl)) {
            setDlButton(false, "Já baixado");
            showStatus("Você já baixou esse vídeo antes. Cole outro link para baixar um vídeo novo.");
            return;
        }
        long id = dl.downloadFile(curDownloadUrl, curFilename);
        if (id <= 0) {
            showStatus("Não foi possível baixar o vídeo. Tente novamente.");
            return;
        }
        markDownloaded(curVideoUrl, curTitle, curFilename, id, curThumb);
        setDlButton(false, "Já baixado");
    }

    // =====================================================================
    //  histórico (SharedPreferences)
    // =====================================================================
    private JSONArray readHistory() {
        try {
            String s = prefs.getString(PREF_KEY, null);
            if (s != null) return new JSONArray(s);
        } catch (Exception ignored) {}
        return new JSONArray();
    }

    private boolean isDownloaded(String videoUrl) {
        if (videoUrl == null || videoUrl.length() == 0) return false;
        JSONArray a = readHistory();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && videoUrl.equals(o.optString("videoUrl"))) return true;
        }
        return false;
    }

    private void markDownloaded(String videoUrl, String title, String filename, long id, String thumb) {
        if (videoUrl == null || isDownloaded(videoUrl)) return;
        try {
            JSONArray a = readHistory();
            JSONObject o = new JSONObject();
            o.put("videoUrl", videoUrl);
            o.put("title", title == null ? "vídeo salvo" : title);
            o.put("filename", filename == null ? JSONObject.NULL : filename);
            o.put("downloadId", id);
            o.put("thumb", thumb == null ? JSONObject.NULL : thumb);
            o.put("downloadedAt", System.currentTimeMillis());
            a.put(o);
            prefs.edit().putString(PREF_KEY, a.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void renderHistory() {
        JSONArray arr = readHistory();
        int n = arr.length();
        historyCount.setText(n == 0 ? "" : (n == 1 ? "1 vídeo baixado" : n + " vídeos baixados"));
        historyClear.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
        historyList.removeAllViews();

        if (n == 0) {
            LinearLayout empty = new LinearLayout(act);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(dp(24), dp(80), dp(24), dp(80));
            FrameLayout ic = new FrameLayout(act);
            ic.setBackground(shape(0x0FF5F4F7, 20, 0));
            ic.addView(icon(R.drawable.ic_film, CYAN), new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
            LinearLayout.LayoutParams lpi = new LinearLayout.LayoutParams(dp(64), dp(64));
            lpi.bottomMargin = dp(12);
            empty.addView(ic, lpi);
            empty.addView(text("Nada por aqui ainda", 16, WHITE, true));
            TextView sub = text("Os vídeos que você baixar aparecem aqui, prontos para abrir.", 14, MUTED, false);
            sub.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lps = new LinearLayout.LayoutParams(WRAP, WRAP);
            lps.topMargin = dp(8);
            empty.addView(sub, lps);
            historyList.addView(empty, new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", new Locale("pt", "BR"));
        for (int i = n - 1; i >= 0; i--) {
            JSONObject it = arr.optJSONObject(i);
            if (it != null) historyList.addView(historyItem(it, fmt));
        }
    }

    private View historyItem(JSONObject it, SimpleDateFormat fmt) {
        final long id = it.optLong("downloadId", 0);
        final boolean available = id > 0 && dl.fileExistsForDownload(id);
        String thumb = it.isNull("thumb") ? null : it.optString("thumb", null);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setBackground(shape(0xB3100E17, 18, LINE));
        if (!available) row.setAlpha(0.55f);
        LinearLayout.LayoutParams lpRow = new LinearLayout.LayoutParams(MATCH, WRAP);
        lpRow.bottomMargin = dp(10);
        row.setLayoutParams(lpRow);

        FrameLayout tw = new FrameLayout(act);
        GradientDrawable tbg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0x4700E5FF, 0x24FF1F6B});
        tbg.setCornerRadius(dp(12));
        tw.setBackground(tbg);
        roundClip(tw, dp(12));
        if (thumb != null && thumb.length() > 0) {
            ImageView iv = new ImageView(act);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tw.addView(iv, new FrameLayout.LayoutParams(MATCH, MATCH));
            loadImage(iv, thumb);
        } else {
            tw.addView(icon(R.drawable.ic_film, CYAN), new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        }
        if (available) {
            FrameLayout badge = new FrameLayout(act);
            badge.setBackground(oval(0xB806050A));
            badge.addView(icon(R.drawable.ic_play, 0xFFFFFFFF), new FrameLayout.LayoutParams(dp(11), dp(11), Gravity.CENTER));
            FrameLayout.LayoutParams lpb = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.BOTTOM | Gravity.END);
            lpb.setMargins(0, 0, dp(5), dp(5));
            tw.addView(badge, lpb);
        }
        row.addView(tw, new LinearLayout.LayoutParams(dp(64), dp(84)));

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpBody = new LinearLayout.LayoutParams(0, WRAP, 1f);
        lpBody.leftMargin = dp(14);
        row.addView(body, lpBody);

        TextView title = text(it.optString("title", "vídeo salvo"), 14, WHITE, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(title, new LinearLayout.LayoutParams(MATCH, WRAP));

        long ts = it.optLong("downloadedAt", 0);
        if (ts > 0) {
            TextView date = text(fmt.format(new Date(ts)), 12, MUTED, false);
            LinearLayout.LayoutParams lpd = new LinearLayout.LayoutParams(WRAP, WRAP);
            lpd.topMargin = dp(5);
            body.addView(date, lpd);
        }

        TextView chip = text(available ? "No aparelho" : "Não está mais no aparelho", 11, available ? PINK : 0xFFFF8FA3, true);
        chip.setPadding(dp(9), dp(3), dp(9), dp(3));
        chip.setBackground(shape(available ? 0x1FFF1F6B : 0x1FFF8FA3, 99, 0));
        LinearLayout.LayoutParams lpch = new LinearLayout.LayoutParams(WRAP, WRAP);
        lpch.topMargin = dp(5);
        body.addView(chip, lpch);

        if (available) {
            LinearLayout.LayoutParams lpa = new LinearLayout.LayoutParams(dp(18), dp(18));
            lpa.leftMargin = dp(8);
            row.addView(icon(R.drawable.ic_chevron, MUTED), lpa);
            press(row);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dl.openDownload(id); }
            });
        }
        return row;
    }

    // ---- carregador de imagens com cache ----
    private void loadImage(final ImageView iv, final String url) {
        iv.setTag(url);
        Bitmap c = cache.get(url);
        if (c != null) { iv.setImageBitmap(c); return; }
        iv.setImageDrawable(null);
        net.execute(new Runnable() {
            @Override public void run() {
                Bitmap bmp = null;
                try {
                    HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
                    con.setConnectTimeout(15000);
                    con.setReadTimeout(20000);
                    con.setRequestProperty("User-Agent", UA);
                    byte[] data = readAll(con.getInputStream(), 6 * 1024 * 1024);
                    con.disconnect();
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    int sample = 1;
                    while (o.outWidth / (sample * 2) >= 720) sample *= 2;
                    BitmapFactory.Options o2 = new BitmapFactory.Options();
                    o2.inSampleSize = sample;
                    bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
                } catch (Exception ignored) {}
                final Bitmap fb = bmp;
                if (fb != null) cache.put(url, fb);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (fb != null && url.equals(iv.getTag())) iv.setImageBitmap(fb);
                    }
                });
            }
        });
    }

    // =====================================================================
    //  histórico / sheet: abrir e fechar
    // =====================================================================
    private void openHistory() {
        renderHistory();
        pausePlayer();
        historyOpen = true;
        historyScreen.animate().cancel();
        historyScreen.setVisibility(View.VISIBLE);
        historyScreen.setTranslationY(rootView.getHeight());
        historyScreen.animate().translationY(0f).setDuration(320)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void closeHistory() {
        historyOpen = false;
        historyScreen.animate().cancel();
        historyScreen.animate().translationY(rootView.getHeight()).setDuration(260)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!historyOpen) historyScreen.setVisibility(View.GONE);
                    }
                }).start();
    }

    private void openSheet() {
        sheetOpen = true;
        backdrop.animate().cancel();
        sheet.animate().cancel();
        backdrop.setVisibility(View.VISIBLE);
        sheet.setVisibility(View.VISIBLE);
        sheet.setTranslationY(dp(420));
        backdrop.animate().alpha(1f).setDuration(200).start();
        sheet.animate().translationY(0f).setDuration(280).setInterpolator(new DecelerateInterpolator()).start();
    }

    private void closeSheet() {
        sheetOpen = false;
        backdrop.animate().cancel();
        sheet.animate().cancel();
        backdrop.animate().alpha(0f).setDuration(200).start();
        sheet.animate().translationY(dp(420)).setDuration(240).withEndAction(new Runnable() {
            @Override public void run() {
                if (!sheetOpen) {
                    sheet.setVisibility(View.GONE);
                    backdrop.setVisibility(View.GONE);
                }
            }
        }).start();
    }

    // =====================================================================
    //  player
    // =====================================================================
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!playing) return;
            int d = vv.getDuration();
            int p = vv.getCurrentPosition();
            if (d > 0) {
                seek.setProgress((int) ((long) p * 1000L / d));
                curTime.setText(fmt(p));
                durTime.setText(fmt(d));
            }
            ui.postDelayed(this, 250);
        }
    };

    private String fmt(int ms) {
        if (ms < 0) ms = 0;
        int s = ms / 1000;
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    private void applyVolume() {
        if (mp != null) {
            try { mp.setVolume(muted ? 0f : 1f, muted ? 0f : 1f); } catch (Exception ignored) {}
        }
    }

    private void updatePlayUi() {
        pcPlayIcon.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        playBig.setVisibility(playing ? View.GONE : View.VISIBLE);
    }

    private void startPlayer(String previewUrl, String thumbUrl) {
        ui.removeCallbacks(tick);
        playing = false;
        mp = null;
        try { vv.stopPlayback(); } catch (Exception ignored) {}
        playerMsg.setVisibility(View.GONE);
        controls.setVisibility(View.VISIBLE);
        seek.setProgress(0);
        curTime.setText("0:00");
        durTime.setText("0:00");
        updatePlayUi();
        if (thumbUrl != null) {
            poster.setVisibility(View.VISIBLE);
            loadImage(poster, thumbUrl);
        } else {
            poster.setVisibility(View.GONE);
        }
        vv.setVideoURI(Uri.parse(previewUrl));
    }

    private void togglePlay() {
        if (playerMsg.getVisibility() == View.VISIBLE) return;
        if (playing) {
            vv.pause();
            playing = false;
            ui.removeCallbacks(tick);
        } else {
            poster.setVisibility(View.GONE);
            vv.start();
            playing = true;
            ui.post(tick);
        }
        updatePlayUi();
    }

    private void pausePlayer() {
        if (playing) {
            try { vv.pause(); } catch (Exception ignored) {}
            playing = false;
            ui.removeCallbacks(tick);
            updatePlayUi();
        }
    }

    private void stopPlayer() {
        ui.removeCallbacks(tick);
        playing = false;
        try { vv.stopPlayback(); } catch (Exception ignored) {}
        updatePlayUi();
    }
}
