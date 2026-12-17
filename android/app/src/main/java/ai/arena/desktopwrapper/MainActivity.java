package ai.arena.desktopwrapper;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final String START_URL = "https://arena.ai/agent";
    private static final String PREFS_NAME = "arena_desktop_preferences";
    private static final String KEY_DESKTOP_MODE = "desktop_mode";
    private static final String KEY_LAST_ARENA_URL = "last_arena_url";
    private static final int FILE_CHOOSER_REQUEST = 4101;
    private static final int WEB_PERMISSION_REQUEST = 4102;

    private static final int TOOLBAR_COLOR = Color.rgb(17, 19, 27);
    private static final int BUTTON_COLOR = Color.rgb(34, 37, 49);
    private static final int TEXT_COLOR = Color.rgb(244, 244, 248);
    private static final int MUTED_COLOR = Color.rgb(161, 163, 176);
    private static final int ACCENT_COLOR = Color.rgb(191, 161, 255);

    private WebView webView;
    private ProgressBar progressBar;
    private View errorPanel;
    private TextView errorDetails;
    private TextView backButton;
    private TextView forwardButton;
    private TextView desktopButton;
    private ValueCallback<Uri[]> fileChooserCallback;
    private PermissionRequest pendingWebPermission;
    private boolean desktopMode;
    private String lastArenaUrl = START_URL;
    private String lastChallengePromptKey = "";
    private String lastSignInPromptKey = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.setStatusBarColor(TOOLBAR_COLOR);
        window.setNavigationBarColor(TOOLBAR_COLOR);
        window.getDecorView().setSystemUiVisibility(0);

        SharedPreferences preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        desktopMode = preferences.getBoolean(KEY_DESKTOP_MODE, true);
        String savedUrl = preferences.getString(KEY_LAST_ARENA_URL, START_URL);
        if (isArenaUrl(savedUrl)) lastArenaUrl = savedUrl;

        createInterface();
        configureWebView();

        if (savedInstanceState != null) {
            android.webkit.WebBackForwardList restored = webView.restoreState(savedInstanceState);
            if (restored == null) webView.loadUrl(lastArenaUrl);
        } else {
            webView.loadUrl(lastArenaUrl);
        }
    }

    private void createInterface() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TOOLBAR_COLOR);
        root.setFocusableInTouchMode(true);

        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

        HorizontalScrollView toolbarScroll = new HorizontalScrollView(this);
        toolbarScroll.setHorizontalScrollBarEnabled(false);
        toolbarScroll.setFillViewport(true);
        toolbarScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        toolbarScroll.setBackgroundColor(TOOLBAR_COLOR);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(6), dp(4), dp(6), dp(4));
        toolbar.setMinimumWidth(getResources().getDisplayMetrics().widthPixels);

        backButton = addToolbarButton(toolbar, "‹", 40, "Go back", () -> {
            if (webView != null && webView.canGoBack()) webView.goBack();
        });
        forwardButton = addToolbarButton(toolbar, "›", 40, "Go forward", () -> {
            if (webView != null && webView.canGoForward()) webView.goForward();
        });
        addToolbarButton(toolbar, "↻", 42, "Reload Arena", () -> {
            if (webView != null) webView.reload();
        });

        TextView brand = new TextView(this);
        brand.setText("ARENA");
        brand.setTextColor(TEXT_COLOR);
        brand.setTextSize(11);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        brand.setGravity(Gravity.CENTER);
        brand.setLetterSpacing(0.08f);
        toolbar.addView(brand, new LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.MATCH_PARENT));

        desktopButton = addToolbarButton(toolbar, "Desktop ✓", 82, "Toggle desktop layout", this::toggleDesktopMode);
        addToolbarButton(toolbar, "Chrome", 72, "Open Arena in your browser", this::openInBrowser);

        toolbarScroll.addView(toolbar, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        root.addView(toolbarScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
        ));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT_COLOR));
        progressBar.setIndeterminate(false);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3)
        ));

        FrameLayout page = new FrameLayout(this);
        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        page.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        errorPanel = createErrorPanel();
        errorPanel.setVisibility(View.GONE);
        page.addView(errorPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        root.addView(page, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        ));
        setContentView(root);
        updateToolbarState();
    }

    private View createErrorPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(28), dp(24), dp(28), dp(24));
        panel.setBackgroundColor(Color.rgb(250, 250, 252));

        TextView title = new TextView(this);
        title.setText("Arena didn’t load");
        title.setTextColor(Color.rgb(28, 29, 38));
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        panel.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        errorDetails = new TextView(this);
        errorDetails.setText("Check your connection, then try again.");
        errorDetails.setTextColor(Color.rgb(105, 107, 117));
        errorDetails.setTextSize(14);
        errorDetails.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        detailsParams.topMargin = dp(10);
        panel.addView(errorDetails, detailsParams);

        TextView retry = new TextView(this);
        retry.setText("Try again");
        retry.setTextColor(Color.rgb(26, 20, 37));
        retry.setTextSize(14);
        retry.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        retry.setGravity(Gravity.CENTER);
        retry.setPadding(dp(22), dp(10), dp(22), dp(10));
        retry.setBackground(roundRect(ACCENT_COLOR, dp(12)));
        retry.setClickable(true);
        retry.setFocusable(true);
        retry.setOnClickListener(view -> {
            errorPanel.setVisibility(View.GONE);
            progressBar.setVisibility(View.VISIBLE);
            webView.loadUrl(isArenaUrl(webView.getUrl()) ? webView.getUrl() : lastArenaUrl);
        });
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        retryParams.topMargin = dp(20);
        panel.addView(retry, retryParams);
        return panel;
    }

    @SuppressLint({"SetJavaScriptEnabled", "SetDomStorageEnabled"})
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(desktopMode);
        settings.setGeolocationEnabled(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) settings.setSafeBrowsingEnabled(true);
        applyUserAgent();

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                return handleNavigation(request.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                progressBar.setVisibility(View.VISIBLE);
                errorPanel.setVisibility(View.GONE);
                if (isArenaUrl(url)) rememberArenaUrl(url);
                updateToolbarState();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                errorPanel.setVisibility(View.GONE);
                if (isArenaUrl(url)) {
                    rememberArenaUrl(url);
                    view.postDelayed(() -> checkForCloudflareChallenge(view, url), 700);
                }
                updateToolbarState();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) showLoadError();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
                fileChooserCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception exception) {
                    fileChooserCallback = null;
                    Toast.makeText(MainActivity.this, "Could not open the file picker", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermissionRequest(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermission == request) pendingWebPermission = null;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                request.setMimeType(mimeType);
                request.addRequestHeader("User-Agent", userAgent);
                String pageUrl = webView.getUrl();
                if (isArenaUrl(pageUrl)) request.addRequestHeader("Referer", pageUrl);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) request.addRequestHeader("Cookie", cookie);
                request.setDescription("Downloading from Arena");
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        URLUtil.guessFileName(url, contentDisposition, mimeType)
                );
                DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (manager != null) {
                    manager.enqueue(request);
                    Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show();
                }
            } catch (Exception exception) {
                Toast.makeText(this, "Could not start the download", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private boolean handleNavigation(Uri uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ("https".equals(scheme) && isArenaHost(uri.getHost())) return false;
        if ("https".equals(scheme) && isSignInHost(uri.getHost())) {
            promptToContinueInBrowser(
                    "signin:" + uri.getHost(),
                    "Continue sign-in in Chrome?",
                    "Some sign-in providers block embedded app browsers. Open Arena in Chrome to continue. Chrome and this app keep separate sign-in sessions."
            );
            return true;
        }

        if ("mailto".equals(scheme) || "tel".equals(scheme) || "https".equals(scheme) || "http".equals(scheme)) {
            openExternal(uri);
            return true;
        }

        if ("intent".equals(scheme)) {
            try {
                Intent intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                intent.setComponent(null);
                startActivity(intent);
            } catch (Exception ignored) {
                Toast.makeText(this, "This link can’t be opened", Toast.LENGTH_SHORT).show();
            }
            return true;
        }

        return true;
    }

    private void checkForCloudflareChallenge(WebView page, String url) {
        if (webView != page || !isArenaUrl(url) || !url.equals(page.getUrl())) return;

        String title = page.getTitle() == null ? "" : page.getTitle().toLowerCase(Locale.ROOT);
        boolean challengeDetected = title.contains("just a moment")
                || title.contains("checking your browser")
                || title.contains("verify you are human")
                || title.contains("security verification")
                || title.contains("attention required")
                || url.contains("/cdn-cgi/challenge-platform");
        if (!challengeDetected) return;

        promptToContinueInBrowser(
                "challenge:" + url + ":" + title,
                "Cloudflare verification",
                "Arena’s security check may not finish inside an embedded app browser. Open the same page in Chrome and complete the check there. This app will not bypass or solve the verification."
        );
    }

    private void promptToContinueInBrowser(String promptKey, String title, String message) {
        if (isFinishing() || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed())) return;

        if (promptKey.startsWith("challenge:")) {
            if (promptKey.equals(lastChallengePromptKey)) return;
            lastChallengePromptKey = promptKey;
        } else {
            if (promptKey.equals(lastSignInPromptKey)) return;
            lastSignInPromptKey = promptKey;
        }

        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Stay here", null)
                .setPositiveButton("Open Chrome", (dialog, which) -> openInBrowser())
                .show();
    }

    private void openExternal(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (Exception exception) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleWebPermissionRequest(PermissionRequest request) {
        if (request == null) return;
        Uri origin = request.getOrigin();
        if (origin == null || !"https".equalsIgnoreCase(origin.getScheme()) || !isArenaHost(origin.getHost())) {
            request.deny();
            return;
        }

        List<String> androidPermissions = new ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                androidPermissions.add(Manifest.permission.RECORD_AUDIO);
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                androidPermissions.add(Manifest.permission.CAMERA);
            } else {
                request.deny();
                return;
            }
        }

        List<String> missingPermissions = new ArrayList<>();
        for (String permission : androidPermissions) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                missingPermissions.add(permission);
            }
        }

        if (missingPermissions.isEmpty()) {
            request.grant(request.getResources());
            return;
        }

        if (pendingWebPermission != null) pendingWebPermission.deny();
        pendingWebPermission = request;
        requestPermissions(missingPermissions.toArray(new String[0]), WEB_PERMISSION_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != WEB_PERMISSION_REQUEST) return;

        PermissionRequest request = pendingWebPermission;
        pendingWebPermission = null;
        if (request == null) return;

        boolean granted = grantResults.length > 0;
        for (int result : grantResults) granted &= result == PackageManager.PERMISSION_GRANTED;
        if (granted) request.grant(request.getResources());
        else request.deny();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_CHOOSER_REQUEST || fileChooserCallback == null) return;

        Uri[] result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
        fileChooserCallback.onReceiveValue(result);
        fileChooserCallback = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (webView != null) webView.saveState(outState);
        super.onSaveInstanceState(outState);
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
    protected void onPause() {
        if (webView != null) CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) CookieManager.getInstance().flush();
        if (fileChooserCallback != null) {
            fileChooserCallback.onReceiveValue(null);
            fileChooserCallback = null;
        }
        if (pendingWebPermission != null) {
            pendingWebPermission.deny();
            pendingWebPermission = null;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private TextView addToolbarButton(LinearLayout toolbar, String label, int widthDp, String description, Runnable action) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(TEXT_COLOR);
        button.setTextSize(13);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setContentDescription(description);
        button.setBackground(roundRect(BUTTON_COLOR, dp(10)));
        button.setClickable(true);
        button.setFocusable(true);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.MATCH_PARENT);
        params.setMargins(dp(2), 0, dp(2), 0);
        toolbar.addView(button, params);
        return button;
    }

    private GradientDrawable roundRect(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        drawable.setStroke(dp(1), Color.rgb(55, 58, 72));
        return drawable;
    }

    private void updateToolbarState() {
        if (backButton != null) {
            boolean canBack = webView != null && webView.canGoBack();
            backButton.setEnabled(canBack);
            backButton.setTextColor(canBack ? TEXT_COLOR : MUTED_COLOR);
        }
        if (forwardButton != null) {
            boolean canForward = webView != null && webView.canGoForward();
            forwardButton.setEnabled(canForward);
            forwardButton.setTextColor(canForward ? TEXT_COLOR : MUTED_COLOR);
        }
        if (desktopButton != null) desktopButton.setText(desktopMode ? "Desktop ✓" : "Mobile");
    }

    private void toggleDesktopMode() {
        desktopMode = !desktopMode;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean(KEY_DESKTOP_MODE, desktopMode).apply();
        String currentUrl = webView != null && isArenaUrl(webView.getUrl()) ? webView.getUrl() : lastArenaUrl;
        applyUserAgent();
        updateToolbarState();
        if (webView != null) webView.loadUrl(currentUrl);
    }

    private void applyUserAgent() {
        if (webView == null) return;
        WebSettings settings = webView.getSettings();
        String mobileUserAgent = WebSettings.getDefaultUserAgent(this);
        if (!desktopMode) {
            settings.setUserAgentString(mobileUserAgent);
            settings.setLoadWithOverviewMode(false);
            return;
        }

        // Request desktop layout but keep the embedded WebView markers transparent to websites.
        String desktopUserAgent = mobileUserAgent
                .replaceFirst("\\(Linux; Android [^)]*\\)", "(X11; Linux x86_64)")
                .replace(" Mobile Safari", " Safari")
                .replace(" Mobile", "");
        settings.setUserAgentString(desktopUserAgent);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
    }

    private void openInBrowser() {
        String url = webView != null && isArenaUrl(webView.getUrl()) ? webView.getUrl() : lastArenaUrl;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (Exception exception) {
            Toast.makeText(this, "No browser is available", Toast.LENGTH_SHORT).show();
        }
    }

    private void showLoadError() {
        runOnUiThread(() -> {
            progressBar.setVisibility(View.GONE);
            errorDetails.setText("Check your internet connection, then try again.");
            errorPanel.setVisibility(View.VISIBLE);
        });
    }

    private void rememberArenaUrl(String url) {
        lastArenaUrl = url;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putString(KEY_LAST_ARENA_URL, url).apply();
    }

    private boolean isArenaUrl(String value) {
        if (value == null) return false;
        Uri uri = Uri.parse(value);
        return "https".equalsIgnoreCase(uri.getScheme()) && isArenaHost(uri.getHost());
    }

    private boolean isArenaHost(String host) {
        if (host == null) return false;
        String normalized = host.toLowerCase(Locale.ROOT);
        return normalized.equals("arena.ai") || normalized.endsWith(".arena.ai");
    }

    private boolean isSignInHost(String host) {
        if (host == null) return false;
        String normalized = host.toLowerCase(Locale.ROOT);
        return normalized.equals("accounts.google.com")
                || normalized.endsWith(".accounts.google.com")
                || normalized.equals("accounts.google.co.in")
                || normalized.equals("oauth2.googleapis.com")
                || normalized.equals("appleid.apple.com")
                || normalized.equals("login.microsoftonline.com")
                || normalized.equals("github.com");
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
