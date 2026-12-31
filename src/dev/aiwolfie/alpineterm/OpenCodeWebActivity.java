package dev.aiwolfie.alpineterm;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.ConsoleMessage;
import android.webkit.HttpAuthHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Full OpenCode Web UI hosted inside Alpine's PRoot service, with automatic pairing auth,
 * native image/camera upload chooser support, and one-tap switching back to an attached
 * OpenCode terminal session or native chat UI.
 */
public final class OpenCodeWebActivity extends Activity {
    private static final int FILE_CHOOSER_CODE = 901;
    private static final int IMPORT_IMAGE_CODE = 902;

    private WebView webView;
    private TextView statusLabel;
    private View loadingOverlay;
    private OpenCodeBridge.SessionEndpoint endpoint;
    private ValueCallback<Uri[]> pendingUpload;
    private File pendingCameraFile;
    private VScreenFab vscreenFab;

    static void open(Activity activity) {
        activity.startActivity(new Intent(activity, OpenCodeWebActivity.class));
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(AlpineUi.SURFACE);
        getWindow().setNavigationBarColor(AlpineUi.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(AlpineUi.BG);

        // Header bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(AlpineUi.SURFACE);
        bar.setPadding(dp(6), dp(4), dp(10), dp(4));

        Controls.addBack(this,bar);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(6), 0, dp(6), 0);
        TextView title = AlpineUi.label(this, "OpenCode Web UI", 15, AlpineUi.INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(title);
        statusLabel = AlpineUi.label(this, "Connecting to local service…", 11, AlpineUi.MUTED);
        titleBox.addView(statusLabel);
        bar.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));

        TextView imgBtn = pill("Image +", 0xff1c323a, AlpineUi.BORDER_FROST, AlpineUi.ICE);
        imgBtn.setOnClickListener(v -> pickSharedImage());
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-2, dp(40));
        ilp.rightMargin = dp(6);
        LinearLayout actions=new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(imgBtn, ilp);

        TextView chatBtn = pill("Chat", 0xff1c323a, AlpineUi.BORDER_FROST, AlpineUi.INK);
        chatBtn.setOnClickListener(v -> {
            ChatActivity.open(this, null);
            finish();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(40));
        clp.rightMargin = dp(6);
        actions.addView(chatBtn, clp);

        TextView termBtn = pill("Terminal ↗", AlpineUi.PRIMARY, 0, Color.WHITE);
        termBtn.setOnClickListener(v -> switchToAttachedTerminal());
        actions.addView(termBtn, new LinearLayout.LayoutParams(-2, dp(40)));

        root.addView(bar, -1, -2);
        android.widget.HorizontalScrollView shortcuts=new android.widget.HorizontalScrollView(this);
        shortcuts.setHorizontalScrollBarEnabled(false);
        shortcuts.addView(actions);
        if(getResources().getConfiguration().screenWidthDp<540*getResources().getConfiguration().fontScale){
            shortcuts.setPadding(dp(12),0,dp(12),dp(8));
            root.addView(shortcuts,-1,-2);
        }else bar.addView(shortcuts,-2,-2);
        root.addView(AlpineUi.hairline(this, 0));

        FrameLayout content = new FrameLayout(this);
        webView = new WebView(this);
        webView.setBackgroundColor(AlpineUi.BG);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        if (Build.VERSION.SDK_INT >= 33) {
            ws.setAlgorithmicDarkeningAllowed(true);
        }

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler, String host, String realm) {
                if (endpoint != null && endpoint.password != null && !endpoint.password.isEmpty()) {
                    handler.proceed("opencode", endpoint.password);
                } else {
                    super.onReceivedHttpAuthRequest(view, handler, host, realm);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                String host = u.getHost();
                if ("127.0.0.1".equals(host) || "localhost".equals(host)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) {}
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                loadingOverlay.setVisibility(View.GONE);
                statusLabel.setText("Live · " + (endpoint != null ? endpoint.baseUrl : "127.0.0.1"));
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame()) {
                    statusLabel.setText("Connection issue · tap Reload");
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                cancelPendingUpload();
                pendingUpload = filePathCallback;
                launchUploadChooser(fileChooserParams);
                return true;
            }
        });

        content.addView(webView, -1, -1);

        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(AlpineUi.BG);
        overlay.setPadding(dp(24), dp(24), dp(24), dp(24));
        ProgressBar spinner = new ProgressBar(this);
        overlay.addView(spinner, dp(36), dp(36));
        TextView waitText = AlpineUi.label(this, "Starting OpenCode Web UI…", 14, AlpineUi.ICE);
        waitText.setPadding(0, dp(12), 0, 0);
        waitText.setGravity(Gravity.CENTER);
        overlay.addView(waitText);
        loadingOverlay = overlay;
        content.addView(overlay, -1, -1);

        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        vscreenFab = VScreenFab.attach(this);

        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                int all = WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout();
                android.graphics.Insets p = insets.getInsets(all);
                v.setPadding(p.left, p.top, p.right, p.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        connect();
    }

    private TextView pill(String text, int fill, int stroke, int color) {
        TextView v = AlpineUi.label(this, text, 12, color);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(10), 0, dp(10), 0);
        if (stroke == 0 && fill == AlpineUi.PRIMARY) {
            v.setBackground(AlpineUi.ripple(this, AlpineUi.primaryGradient(this, 17), 17));
        } else {
            v.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, fill, stroke, 17), 17));
        }
        return v;
    }

    private void connect() {
        loadingOverlay.setVisibility(View.VISIBLE);
        OpenCodeBridge.connectWebAsync(this, new OpenCodeBridge.WebCallback() {
            @Override
            public void onProgress(String status) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) statusLabel.setText(status);
                });
            }

            @Override
            public void onReady(OpenCodeBridge.SessionEndpoint ep) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    endpoint = ep;
                    statusLabel.setText("Loading " + ep.baseUrl);
                    webView.loadUrl(ep.loadUrl);
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loadingOverlay.setVisibility(View.GONE);
                    statusLabel.setText("Unavailable");
                    new android.app.AlertDialog.Builder(OpenCodeWebActivity.this)
                            .setTitle("OpenCode Web UI")
                            .setMessage(message)
                            .setNegativeButton("Close", (d, w) -> finish())
                            .setPositiveButton("Retry", (d, w) -> connect())
                            .show();
                });
            }
        });
    }

    private void launchUploadChooser(WebChromeClient.FileChooserParams params) {
        try {
            boolean allowMultiple = params != null
                    && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
            String[] acceptTypes = params == null ? null : params.getAcceptTypes();
            String mime = "*/*";
            if (acceptTypes != null) {
                for (String t : acceptTypes) {
                    if (t != null && t.contains("image")) {
                        mime = "image/*";
                        break;
                    }
                }
            }
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple);

            Intent chooser = Intent.createChooser(pick, "Upload image or file");
            try {
                File home = new File(getFilesDir(), "rootfs/root");
                Rootfs.mkdirs(home);
                pendingCameraFile = File.createTempFile("web-cam-", ".jpg", home);
                Uri camUri = DocumentsContract.buildDocumentUri(
                        AlpineDocuments.AUTHORITY, "home:" + pendingCameraFile.getName());
                Intent camIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                        .putExtra(MediaStore.EXTRA_OUTPUT, camUri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                camIntent.setClipData(ClipData.newRawUri("Photo", camUri));
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camIntent});
            } catch (Exception ignored) {
                pendingCameraFile = null;
            }
            startActivityForResult(chooser, FILE_CHOOSER_CODE);
        } catch (Exception e) {
            cancelPendingUpload();
            Toast.makeText(this, "Cannot open file picker", Toast.LENGTH_SHORT).show();
        }
    }

    private void pickSharedImage() {
        try {
            String clipped = OpenCodeBridge.importImageClip(this);
            if (clipped != null) {
                Toast.makeText(this, "Saved clipboard image: " + clipped, Toast.LENGTH_LONG).show();
                return;
            }
        } catch (Exception ignored) {}
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), IMPORT_IMAGE_CODE);
        } catch (Exception e) {
            Toast.makeText(this, "No image picker installed", Toast.LENGTH_SHORT).show();
        }
    }

    private void switchToAttachedTerminal() {
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("attach_opencode", true);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_CODE) {
            ValueCallback<Uri[]> cb = pendingUpload;
            File cam = pendingCameraFile;
            pendingUpload = null;
            pendingCameraFile = null;
            if (cb == null) {
                if (cam != null) cam.delete();
                return;
            }
            if (resultCode != RESULT_OK) {
                if (cam != null) cam.delete();
                cb.onReceiveValue(null);
                return;
            }
            Uri[] result = extractUris(data);
            if ((result == null || result.length == 0) && cam != null && cam.isFile() && cam.length() > 0) {
                result = new Uri[]{Uri.fromFile(cam)};
            } else if (cam != null) {
                cam.delete();
            }
            cb.onReceiveValue(result);
        } else if (requestCode == IMPORT_IMAGE_CODE && resultCode == RESULT_OK && data != null) {
            Uri[] uris = extractUris(data);
            if (uris == null || uris.length == 0) return;
            new Thread(() -> {
                String lastPath = null;
                int count = 0;
                for (Uri u : uris) {
                    try {
                        lastPath = OpenCodeBridge.importImageUri(this, u);
                        count++;
                    } catch (Exception ignored) {}
                }
                final int saved = count;
                final String sample = lastPath;
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    Toast.makeText(this, saved > 0
                            ? ("Saved " + saved + " image(s) to " + sample)
                            : "Image import failed", Toast.LENGTH_LONG).show();
                });
            }, "oc-web-img").start();
        }
    }

    private static Uri[] extractUris(Intent data) {
        if (data == null) return null;
        if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
            ClipData clip = data.getClipData();
            Uri[] out = new Uri[clip.getItemCount()];
            for (int i = 0; i < clip.getItemCount(); i++) {
                out[i] = clip.getItemAt(i).getUri();
            }
            return out;
        }
        if (data.getData() != null) {
            return new Uri[]{data.getData()};
        }
        return null;
    }

    private void cancelPendingUpload() {
        if (pendingUpload != null) {
            pendingUpload.onReceiveValue(null);
            pendingUpload = null;
        }
        if (pendingCameraFile != null) {
            pendingCameraFile.delete();
            pendingCameraFile = null;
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

    @Override
    protected void onResume() {
        super.onResume();
        SessionService.webVisible=true;
        SessionService.scheduleIdle(this);
        if (vscreenFab != null) vscreenFab.onResume();
    }

    @Override
    protected void onPause() {
        if (vscreenFab != null) vscreenFab.onPause();
        SessionService.webVisible=false;
        SessionService.scheduleIdle(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        cancelPendingUpload();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
