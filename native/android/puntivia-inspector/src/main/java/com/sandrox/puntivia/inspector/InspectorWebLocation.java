package com.sandrox.puntivia.inspector;

import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import com.sandrox.puntivia.location.LocationOperations;
import com.sandrox.puntivia.location.Subscription;
import java.io.ByteArrayInputStream;
import java.util.function.Consumer;

/** Exercises geolocation in a single bundled document. No external page can access the assistant. */
final class InspectorWebLocation {
    private static final String ORIGIN = "https://puntivia.invalid";
    private InspectorWebLocation() {}
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    static void show(PuntiviaInspectorActivity host, LocationOperations operations, Consumer<String> result) {
        WebView web = new WebView(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, heightSpec);
                setMeasuredDimension(getMeasuredWidth(), resolveSize(Math.max(host.ui.dp(48), getMeasuredHeight()), heightSpec));
            }
        };
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setGeolocationEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) { view.requestLayout(); }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String origin, android.webkit.GeolocationPermissions.Callback reply) {
                reply.invoke(origin, host.ready() && (ORIGIN.equals(origin) || (ORIGIN + "/").equals(origin)), false);
            }
        });
        Subscription binding;
        try { binding = operations.bindAssistant(web); }
        catch (RuntimeException error) { web.destroy(); throw error; }
        String button = android.text.TextUtils.htmlEncode(host.getString(R.string.pv_once));
        String accent = String.format(java.util.Locale.ROOT, "#%06X", host.ui.accent & 0xffffff);
        String ink = String.format(java.util.Locale.ROOT, "#%06X", host.ui.palette.onAccent & 0xffffff);
        String text = String.format(java.util.Locale.ROOT, "#%06X", host.ui.ink & 0xffffff);
        web.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        web.loadDataWithBaseURL(ORIGIN + "/", "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>body{font:16px system-ui;margin:0;color:" + text + "}button{background:" + accent + ";color:" + ink
                + ";border:0;border-radius:10px;min-height:48px;padding:12px 20px;font:600 16px system-ui}"
                + "button:active{transform:scale(.98)}output{display:block;margin-top:16px;overflow-wrap:anywhere}output:empty{display:none}</style><button id='request'>" +
                button + "</button><output id='result'></output><script>request.onclick=()=>navigator.geolocation.getCurrentPosition(" +
                "p=>result.textContent=p.coords.longitude+', '+p.coords.latitude+' ±'+p.coords.accuracy+' m'," +
                "e=>result.textContent=e.code+' '+e.message)</script>", "text/html", "UTF-8", null);
        InspectorDialog dialog = new InspectorDialog(host.ui);
        dialog.setTitle(R.string.pv_web_assistant);
        web.setTag("puntivia.webAssistantContent");
        dialog.setView(web);
        dialog.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, host.getString(R.string.pv_close), false, null);
        Subscription revoke = host.runtime.onConsentWithdrawn(dialog::dismiss);
        dialog.setOnDismissListener(ignored -> {
            binding.close(); revoke.close();
            web.stopLoading(); web.destroy();
            if (host.runtime.hasConsent()) result.accept(host.getString(R.string.pv_web_assistant) + " · " + host.getString(R.string.pv_stop));
        });
        dialog.show();
    }
}
