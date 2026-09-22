package com.carlos.zyvo;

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

public class MainActivity extends Activity {

    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webview);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setBackgroundColor(android.graphics.Color.parseColor("#08060d"));
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUserAgentString(settings.getUserAgentString() + " PinttApp/1.0.0");

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());

        webView.addJavascriptInterface(new AndroidDownloader(this), "AndroidDownloader");

        webView.loadUrl("file:///android_asset/index.html");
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
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }
}
