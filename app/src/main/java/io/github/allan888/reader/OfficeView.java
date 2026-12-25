package io.github.allan888.reader;

import android.content.res.AssetManager;
import android.net.Uri;
import android.webkit.*;
import java.io.*;
import java.util.*;

final class OfficeView extends WebViewClient {
    private static final String HOST = "office.invalid";
    private final AssetManager assets;
    private final File file;
    private OfficeView(WebView web, File file) {
        this.assets = web.getContext().getAssets();
        this.file = file;
    }

    static void load(WebView web, File file, String ext, boolean dark, boolean edit) {
        web.setWebViewClient(new OfficeView(web,file));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setBuiltInZoomControls(false);
        web.loadUrl("https://"+HOST+"/index.html?format="+ext+"&theme="+(dark?"dark":"light")+(edit?"&edit=1":""));
    }

    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) { return true; }

    @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest request) {
        Uri uri = request.getUrl();
        String path = uri.getPath();
        if ("https".equals(uri.getScheme()) && HOST.equals(uri.getAuthority()) &&
            "GET".equals(request.getMethod()) && path != null && !path.contains("..")) {
            try {
                if (path.equals("/document"))
                    return new WebResourceResponse("application/octet-stream",null,200,"OK",
                        Collections.singletonMap("Cache-Control","no-store"),new FileInputStream(file));
                String type = path.endsWith(".html") ? "text/html" : path.endsWith(".js") || path.endsWith(".mjs")
                    ? "application/javascript" : path.endsWith(".css") ? "text/css"
                    : path.endsWith(".json") ? "application/json" : "application/octet-stream";
                return new WebResourceResponse(type, "UTF-8", assets.open("office"+path));
            } catch (IOException ignored) {}
        }
        return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",null,new ByteArrayInputStream(new byte[0]));
    }
}
