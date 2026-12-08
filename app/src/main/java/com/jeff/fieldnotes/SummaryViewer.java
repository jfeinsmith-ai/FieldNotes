package com.jeff.fieldnotes;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A locked-down web view that shows one rendered summary. It loads only the app's own viewer assets: no network,
 * no files, no content providers, no JavaScript bridge, no pop-ups. The page reports its height through its title,
 * and taps on its fieldnotes: links come back as {@link SummaryHtml.Action}s.
 */
final class SummaryViewer {
    static final String BASE = "file:///android_asset/viewer/";
    private static final Pattern HEIGHT = Pattern.compile("\\A(height|ready):(\\d{1,7})\\z");

    interface Listener {
        void action(SummaryHtml.Action action);

        /** The page's height in CSS pixels; {@code ready} once every diagram is drawn. */
        default void height(int cssPixels, boolean ready) {}

        /** The page's renderer stopped. The view is already detached and destroyed. */
        void crashed();
    }

    private SummaryViewer() {}

    /** Whether a request may load: only the viewer's own assets, the page itself and in-page data. */
    static boolean allowed(String url) {
        if (url == null) return false;
        if (url.startsWith("data:") || url.equals("about:blank")) return true;
        return url.startsWith(BASE) && !url.contains("..") && !url.contains("%2e") && !url.contains("%2E");
    }

    /** Whether a tapped link may open outside the app. */
    static boolean external(Uri url) {
        String scheme = url.getScheme();
        return "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme) || "mailto".equalsIgnoreCase(scheme);
    }

    // JavaScript runs only the app's own viewer scripts: the Markdown's raw HTML is escaped and the page's
    // Content-Security-Policy allows no inline script. Nothing from Java is exposed to it.
    @SuppressLint("SetJavaScriptEnabled")
    static WebView create(Activity activity, Listener listener) {
        WebView web = new WebView(activity);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setBlockNetworkImage(true);
        settings.setDomStorageEnabled(false);
        settings.setGeolocationEnabled(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        // Diagrams zoom inside the page (summary.js), so the web view's own zoom stays off.
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onReceivedTitle(WebView view, String title) {
                Matcher height = HEIGHT.matcher(title == null ? "" : title);
                if (height.matches()) listener.height(Integer.parseInt(height.group(2)), height.group(1).equals("ready"));
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                SummaryHtml.Action action = SummaryHtml.Action.parse(url.toString());
                if (action != null) {
                    listener.action(action);
                } else if (external(url) && request.hasGesture()) {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE));
                    } catch (ActivityNotFoundException ignored) {
                        // No app opens this kind of link; the tap does nothing.
                    }
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (allowed(request.getUrl().toString())) return null;
                return new WebResourceResponse("text/plain", "utf-8", 403, "Blocked", null,
                    new ByteArrayInputStream(new byte[0]));
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (view.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) view.getParent()).removeView(view);
                view.destroy();
                listener.crashed();
                return true;
            }
        });
        return web;
    }

    static void load(WebView web, SummaryHtml.Page body, boolean fullScreen) {
        web.loadDataWithBaseURL(BASE, SummaryHtml.page(body, fullScreen), "text/html", "utf-8", null);
    }
}
