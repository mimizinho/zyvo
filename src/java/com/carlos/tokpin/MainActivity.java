package com.carlos.tokpin;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaMetadataRetriever;
import java.io.*;
import java.nio.ByteBuffer;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaScannerConnection;
import java.nio.ByteBuffer;

public class MainActivity extends Activity {

    private WebView webView;
    private TokPinScreen screen;

    private final BroadcastReceiver dlDone = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            final long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id < 0) return;
            new Thread(new Runnable() { public void run() { fastStart(id); } }).start();
        }
    };


    private void fastStart(long id) {
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        File tmp = new File(getCacheDir(), "fs_" + id + ".mp4");
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mx = null;
        ParcelFileDescriptor pfd = null;
        try {
            String path = null, mime = null, src = null;
            Cursor c = dm.query(new DownloadManager.Query().setFilterById(id));
            if (c != null) {
                if (c.moveToFirst() && c.getInt(c.getColumnIndex(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL) {
                    String u = c.getString(c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI));
                    if (u != null) path = Uri.parse(u).getPath();
                    mime = c.getString(c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE));
                    src = c.getString(c.getColumnIndex(DownloadManager.COLUMN_URI));
                }
                c.close();
            }
            boolean hls = src != null && src.contains(".cmfv");
            if (path == null || (!hls && (mime == null || !mime.startsWith("video/")))) return;
            if (hls) { mergeHls(id, path, src); return; }

            pfd = dm.openDownloadedFile(id);
            ex.setDataSource(pfd.getFileDescriptor());
            mx = new MediaMuxer(tmp.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int n = ex.getTrackCount();
            int[] map = new int[n];
            for (int t = 0; t < n; t++) {
                MediaFormat f = ex.getTrackFormat(t);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && (m.startsWith("video/") || m.startsWith("audio/"))) {
                    map[t] = mx.addTrack(f);
                    ex.selectTrack(t);
                } else map[t] = -1;
            }
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(pfd.getFileDescriptor());
            String rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            r.release();
            if (rot != null) mx.setOrientationHint(Integer.parseInt(rot));
            mx.start();
            ByteBuffer buf = ByteBuffer.allocate(2 * 1024 * 1024);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while (true) {
                buf.clear();
                int sz = ex.readSampleData(buf, 0);
                if (sz < 0) break;
                bi.set(0, sz, ex.getSampleTime(),
                    (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                mx.writeSampleData(map[ex.getSampleTrackIndex()], buf, bi);
                ex.advance();
            }
            mx.stop(); mx.release(); mx = null;
            if (tmp.length() < 1000) return;

            FileInputStream in = new FileInputStream(tmp);
            java.io.OutputStream out = getContentResolver().openOutputStream(dm.getUriForDownloadedFile(id), "wt");
            byte[] b = new byte[65536]; int k;
            while ((k = in.read(b)) > 0) out.write(b, 0, k);
            in.close(); out.close();
            android.media.MediaScannerConnection.scanFile(this, new String[]{path}, null, null);
            runOnUiThread(new Runnable() { public void run() {
                Toast.makeText(MainActivity.this, "Vídeo otimizado p/ Instagram", Toast.LENGTH_SHORT).show(); } });
        } catch (final Exception e) {
            runOnUiThread(new Runnable() { public void run() {
                Toast.makeText(MainActivity.this, "Remux falhou: " + e.getMessage(), Toast.LENGTH_LONG).show(); } });
        } finally {
            try { ex.release(); } catch (Exception e) {}
            try { if (mx != null) mx.release(); } catch (Exception e) {}
            try { if (pfd != null) pfd.close(); } catch (Exception e) {}
            tmp.delete();
        }
    }
        private void fetchTo(String u, File f) throws Exception {
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
        h.setConnectTimeout(15000); h.setReadTimeout(30000);
        h.setRequestProperty("User-Agent", "Mozilla/5.0");
        if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
        java.io.InputStream is = h.getInputStream();
        FileOutputStream fo = new FileOutputStream(f);
        byte[] b = new byte[65536]; int k;
        while ((k = is.read(b)) > 0) fo.write(b, 0, k);
        fo.close(); is.close(); h.disconnect();
    }

    private void putBack(long id, File f) throws Exception {
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        FileInputStream in = new FileInputStream(f);
        java.io.OutputStream out = getContentResolver().openOutputStream(dm.getUriForDownloadedFile(id), "wt");
        byte[] b = new byte[65536]; int k;
        while ((k = in.read(b)) > 0) out.write(b, 0, k);
        in.close(); out.close();
    }

    private void mergeHls(long id, String path, String src) {
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        File aud = new File(getCacheDir(), "a_" + id + ".cmfa");
        File tmp = new File(getCacheDir(), "hd_" + id + ".mp4");
        MediaExtractor ev = new MediaExtractor(), ea = new MediaExtractor();
        MediaMuxer mx = null;
        ParcelFileDescriptor pfd = null;
        try {
            fetchTo(src.replaceAll("_\\d+w\\.cmfv.*$", "_audio.cmfa"), aud);
            pfd = dm.openDownloadedFile(id);
            ev.setDataSource(pfd.getFileDescriptor());
            ea.setDataSource(aud.getAbsolutePath());
            int vt = -1, at = -1;
            for (int t = 0; t < ev.getTrackCount(); t++) {
                String m = ev.getTrackFormat(t).getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { vt = t; break; }
            }
            for (int t = 0; t < ea.getTrackCount(); t++) {
                String m = ea.getTrackFormat(t).getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { at = t; break; }
            }
            if (vt < 0 || at < 0) throw new Exception("faixas nao encontradas");
            mx = new MediaMuxer(tmp.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int vi = mx.addTrack(ev.getTrackFormat(vt));
            int ai = mx.addTrack(ea.getTrackFormat(at));
            ev.selectTrack(vt); ea.selectTrack(at);
            mx.start();
            ByteBuffer buf = ByteBuffer.allocate(2 * 1024 * 1024);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while (true) {
                long tv = ev.getSampleTime(), ta = ea.getSampleTime();
                if (tv < 0 && ta < 0) break;
                MediaExtractor e = (ta < 0 || (tv >= 0 && tv <= ta)) ? ev : ea;
                int ti = (e == ev) ? vi : ai;
                buf.clear();
                int sz = e.readSampleData(buf, 0);
                if (sz < 0) break;
                bi.set(0, sz, e.getSampleTime(),
                    (e.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                mx.writeSampleData(ti, buf, bi);
                e.advance();
            }
            mx.stop(); mx.release(); mx = null;
            if (tmp.length() < 1000) throw new Exception("arquivo vazio");
            ev.release(); ea.release();
            pfd.close(); pfd = null;
            putBack(id, tmp);
            android.media.MediaScannerConnection.scanFile(this, new String[]{path}, null, null);
            runOnUiThread(new Runnable() { public void run() {
                Toast.makeText(MainActivity.this, "Vídeo HD pronto", Toast.LENGTH_SHORT).show(); } });
        } catch (final Exception e) {
            try {
                if (pfd != null) { pfd.close(); pfd = null; }
                File fb = new File(getCacheDir(), "fb_" + id + ".mp4");
                fetchTo(src.replace("/hls/", "/720p/").replaceAll("_\\d+w\\.cmfv.*$", ".mp4"), fb);
                putBack(id, fb);
                fb.delete();
            } catch (Exception x) {}
            runOnUiThread(new Runnable() { public void run() {
                Toast.makeText(MainActivity.this, "HD falhou, salvo em qualidade baixa: " + e, Toast.LENGTH_LONG).show(); } });
        } finally {
            try { ev.release(); } catch (Exception x) {}
            try { ea.release(); } catch (Exception x) {}
            try { if (mx != null) mx.release(); } catch (Exception x) {}
            try { if (pfd != null) pfd.close(); } catch (Exception x) {}
            aud.delete(); tmp.delete();
        }
    }

    private BroadcastReceiver downloadCompleteReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                java.io.StringWriter sw = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(sw));
                try { java.io.FileWriter fw = new java.io.FileWriter(new java.io.File(getFilesDir(), "crash.txt")); fw.write(sw.toString()); fw.close(); } catch (Exception x) {}
                try { Thread.sleep(1500); } catch (Exception x) {}
                System.exit(1);
            }
        });
        File crashF = new File(getFilesDir(), "crash.txt");
        if (crashF.exists()) {
            try {
                BufferedReader br = new BufferedReader(new FileReader(crashF));
                StringBuilder sb = new StringBuilder(); String ln;
                while ((ln = br.readLine()) != null) sb.append(ln).append("\n");
                br.close(); crashF.delete();
                android.widget.TextView tv = new android.widget.TextView(this);
                tv.setText(sb.toString()); tv.setTextIsSelectable(true); tv.setTextSize(11);
                android.widget.ScrollView sv = new android.widget.ScrollView(this);
                sv.addView(tv); setContentView(sv); return;
            } catch (Exception ex) {}
        }
        final long splashStartTime = System.currentTimeMillis();
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            final android.window.SplashScreen splashScreen = getSplashScreen();
            splashScreen.setOnExitAnimationListener(new android.window.SplashScreen.OnExitAnimationListener() {
                @Override
                public void onSplashScreenExit(final android.window.SplashScreenView splashScreenView) {
                    long remaining = 1200 - (System.currentTimeMillis() - splashStartTime);
                    if (remaining > 0) {
                        splashScreenView.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                splashScreenView.remove();
                            }
                        }, remaining);
                    } else {
                        splashScreenView.remove();
                    }
                }
            });
        }
        screen = new TokPinScreen(this, new AndroidDownloader(this));
        setContentView(screen.root());

        downloadCompleteReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != -1) {
                    handleDownloadComplete(id);
                }
            }
        };
        IntentFilter dlFilter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(downloadCompleteReceiver, dlFilter, 2);
        else registerReceiver(downloadCompleteReceiver, dlFilter);
    }

    public class AndroidDownloader {
        Context ctx;
        AndroidDownloader(Context c) { ctx = c; }

        // Agora devolve o ID do download (long) pro JS guardar junto do
        // histórico. Com esse ID dá pra checar depois se o arquivo ainda
        // existe e pra abrir ele direto, usando a própria API do
        // DownloadManager (sem precisar de FileProvider próprio).
        @JavascriptInterface
        public long downloadFile(final String url, final String filename) {
            long id = -1;
            try {
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                request.setMimeType("video/mp4");
                request.setTitle(filename);
                request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, filename);
                request.setAllowedOverMetered(true);
                request.setAllowedOverRoaming(true);

                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                id = dm.enqueue(request);
                final long finalId = id;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(ctx, "Baixando " + filename + "...", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (final Exception e) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(ctx, "Erro ao baixar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            }
            return id;
        }

        // Checa se o vídeo baixado (pelo ID do download) ainda existe de
        // verdade no aparelho — o usuário pode ter apagado manualmente.
        @JavascriptInterface
        public boolean fileExistsForDownload(long downloadId) {
            if (downloadId <= 0) return false;
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Query query = new DownloadManager.Query();
            query.setFilterById(downloadId);
            Cursor cursor = null;
            try {
                cursor = dm.query(query);
                if (cursor == null || !cursor.moveToFirst()) return false;

                int statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                if (statusCol < 0 || cursor.getInt(statusCol) != DownloadManager.STATUS_SUCCESSFUL) {
                    return false;
                }

                int uriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                String localUriStr = uriCol >= 0 ? cursor.getString(uriCol) : null;
                if (localUriStr == null) return false;

                Uri localUri = Uri.parse(localUriStr);
                if ("file".equals(localUri.getScheme())) {
                    java.io.File f = new java.io.File(localUri.getPath());
                    return f.exists();
                }

                // content:// (armazenamento com escopo) — tenta abrir de fato
                ParcelFileDescriptor pfd = null;
                try {
                    pfd = ctx.getContentResolver().openFileDescriptor(localUri, "r");
                    return pfd != null;
                } catch (Exception e) {
                    return false;
                } finally {
                    if (pfd != null) {
                        try { pfd.close(); } catch (Exception ignored) {}
                    }
                }
            } catch (Exception e) {
                return false;
            } finally {
                if (cursor != null) cursor.close();
            }
        }

        // Abre o vídeo baixado no player padrão do aparelho.
        @JavascriptInterface
        public void openDownload(final long downloadId) {
            try {
                final DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                final Uri uri = dm.getUriForDownloadedFile(downloadId);
                if (uri == null) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(ctx, "Vídeo não encontrado no aparelho.", Toast.LENGTH_SHORT).show();
                        }
                    });
                    return;
                }
                String mime = dm.getMimeTypeForDownloadedFile(downloadId);
                if (mime == null) mime = "video/mp4";

                final Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, mime);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ctx.startActivity(intent);
            } catch (final Exception e) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(ctx, "Não foi possível abrir: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            }
        }

        @JavascriptInterface
        public int getVersionCode() {
            try {
                return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode;
            } catch (Exception e) {
                return -1;
            }
        }

        @JavascriptInterface
        public void openUrl(final String url) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(ctx, "Não foi possível abrir o link de atualização.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void handleDownloadComplete(long downloadId) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Query query = new DownloadManager.Query();
            query.setFilterById(downloadId);
            Cursor cursor = dm.query(query);
            if (cursor == null) return;
            try {
                if (!cursor.moveToFirst()) return;
                int statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                if (statusCol < 0 || cursor.getInt(statusCol) != DownloadManager.STATUS_SUCCESSFUL) return;
                int uriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                String localUriStr = uriCol >= 0 ? cursor.getString(uriCol) : null;
                if (localUriStr == null) return;
                Uri localUri = Uri.parse(localUriStr);
                if (!"file".equals(localUri.getScheme())) return;
                String path = localUri.getPath();
                if (path == null || !path.toLowerCase().endsWith(".mp4")) return;
                final long fid = downloadId; new Thread(new Runnable() { public void run() { fastStart(fid); } }).start();
            } finally {
                cursor.close();
            }
        } catch (Exception ignored) {}
    }

    // Reescreve o MP4 baixado (sem recodificar, sem perder qualidade) pra
    // colocar os metadados no inicio do arquivo. Corrige videos HD do
    // TikTok que o Instagram recusa por terem o "moov" no final.
    private void remuxToFaststart(final String path) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String tempPath = path + ".remux.mp4";
                MediaExtractor extractor = null;
                MediaMuxer muxer = null;
                boolean success = false;
                try {
                    extractor = new MediaExtractor();
                    extractor.setDataSource(path);
                    int trackCount = extractor.getTrackCount();
                    if (trackCount <= 0) return;
                    muxer = new MediaMuxer(tempPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                    int[] indexMap = new int[trackCount];
                    for (int i = 0; i < trackCount; i++) {
                        MediaFormat format = extractor.getTrackFormat(i);
                        indexMap[i] = muxer.addTrack(format);
                        extractor.selectTrack(i);
                    }
                    muxer.start();
                    ByteBuffer buffer = ByteBuffer.allocate(4 * 1024 * 1024);
                    MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
                    while (true) {
                        int trackIndex = extractor.getSampleTrackIndex();
                        if (trackIndex < 0) break;
                        buffer.clear();
                        int sampleSize = extractor.readSampleData(buffer, 0);
                        if (sampleSize < 0) break;
                        bufferInfo.offset = 0;
                        bufferInfo.size = sampleSize;
                        bufferInfo.presentationTimeUs = extractor.getSampleTime();
                        bufferInfo.flags = extractor.getSampleFlags();
                        muxer.writeSampleData(indexMap[trackIndex], buffer, bufferInfo);
                        extractor.advance();
                    }
                    muxer.stop();
                    success = true;
                } catch (final Exception e) {
                    success = false;
                    runOnUiThread(new Runnable() { public void run() { Toast.makeText(MainActivity.this, "Remux: " + e, Toast.LENGTH_LONG).show(); } });
                } finally {
                    if (muxer != null) {
                        try { muxer.release(); } catch (Exception ignored) {}
                    }
                    if (extractor != null) {
                        try { extractor.release(); } catch (Exception ignored) {}
                    }
                }

                java.io.File tempFile = new java.io.File(tempPath);
                if (success && tempFile.exists() && tempFile.length() > 0) {
                    java.io.File original = new java.io.File(path);
                    if (original.delete() && tempFile.renameTo(original)) {
                        MediaScannerConnection.scanFile(MainActivity.this, new String[]{ path }, null, null);
                    }
                } else if (tempFile.exists()) {
                    tempFile.delete();
                }
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (downloadCompleteReceiver != null) {
            try { unregisterReceiver(downloadCompleteReceiver); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onBackPressed() {
        if (screen != null && screen.onBack()) return;
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }
}
