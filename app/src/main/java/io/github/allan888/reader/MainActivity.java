package io.github.allan888.reader;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private LinearLayout root;
    private WebView web;
    private TextView title;
    private String name, text;
    private boolean dark, preview;
    private int page, pages, generation, zoom;
    private PdfRenderer pdf;
    private File temp;
    private Updates updates;

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private int ink() { return dark ? 0xffe5eee9 : 0xff163c37; }
    private int paper() { return dark ? 0xff142321 : 0xfffaf9f4; }
    private TextView label(String s, int size) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(ink());
        v.setPadding(dp(14), dp(8), dp(14), dp(8));
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private void button(LinearLayout bar, String s, Runnable action) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(s);
        b.setAllCaps(false);
        b.setMinWidth(dp(48));
        b.setMinimumWidth(dp(48));
        b.setTextColor(dark ? 0xff95e2ce : 0xff11665a);
        b.setOnClickListener(v -> action.run());
        bar.addView(b);
    }
    private LinearLayout row() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER);
        root.addView(bar, -1, -2);
        return bar;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("reader", MODE_PRIVATE);
        dark = prefs.getBoolean("dark", false);
        zoom = prefs.getInt("zoom", 110);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        if (Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);
        updates = new Updates(this);
        home();
        Uri uri = state == null ? getIntent().getData() : state.getParcelable("document");
        if (uri != null) open(uri);
        updates.check(false);
    }
    private Uri current;
    @Override public void onSaveInstanceState(Bundle state) {
        state.putParcelable("document", current);
        super.onSaveInstanceState(state);
    }
    private void header() {
        root.removeAllViews();
        if (web != null) { web.destroy(); web = null; }
        root.setBackgroundColor(paper());
        root.setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout bar = row();
        if (current != null) button(bar, "‹ 返回", this::home);
        title = label(current == null ? "CrawlingReader" : name, 18);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        button(bar, dark ? "日间" : "夜间", () -> {
            dark = !dark;
            prefs.edit().putBoolean("dark", dark).apply();
            if (current == null) home(); else show();
        });
    }
    private void closePdf() {
        if (pdf != null) { pdf.close(); pdf = null; }
        if (temp != null) { temp.delete(); temp = null; }
    }
    private void home() {
        generation++;
        worker.execute(this::closePdf);
        current = null;
        text = null;
        pages = 0;
        header();
        LinearLayout center = new LinearLayout(this);
        center.setGravity(Gravity.CENTER);
        center.setOrientation(LinearLayout.VERTICAL);
        root.addView(center, new LinearLayout.LayoutParams(-1, 0, 1));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.book);
        center.addView(logo, dp(76), dp(76));
        center.addView(label("打开本地文档", 25));
        center.addView(label("TXT  ·  Markdown  ·  PDF  ·  CONF", 15));
        Button pick = new Button(this);
        pick.setText("选择文件");
        pick.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff14695e));
        pick.setTextColor(Color.WHITE);
        pick.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 10));
        center.addView(pick, dp(210), dp(60));
        LinearLayout footer = row();
        footer.addView(label("v" + updates.version, 14));
        button(footer, "检查更新", () -> updates.check(true));
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 10 && result == RESULT_OK && data != null && data.getData() != null) open(data.getData());
    }
    private void open(Uri uri) {
        if (!"content".equals(uri.getScheme())) { toast("请选择本地文档"); return; }
        current = uri;
        name = "正在打开…";
        int id = ++generation;
        header();
        worker.execute(() -> {
            try {
                closePdf();
                ContentResolver resolver = getContentResolver();
                String found = uri.getLastPathSegment();
                try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null,null,null)) {
                    if (c != null && c.moveToFirst() && c.getColumnCount() > 0 && !c.isNull(0))
                        found = c.getString(0);
                } catch (RuntimeException ignored) { /* Metadata is optional. */ }
                String filename = found == null ? "文档" : found;
                String lower = filename.toLowerCase(Locale.ROOT);
                boolean markdown = lower.matches(".*\\.(md|mdown|markdown)");
                if (!markdown) {
                    try { markdown = "text/markdown".equals(resolver.getType(uri)); }
                    catch (RuntimeException ignored) { /* Read the stream even without a type. */ }
                }
                final boolean previewMarkdown = markdown;
                String content = null;
                int count = 0;
                InputStream stream = resolver.openInputStream(uri);
                if (stream == null) throw new Document.ReadError("文件提供程序无响应，请重新选择文件");
                try (BufferedInputStream in = new BufferedInputStream(stream)) {
                    if (Document.hasPdfHeader(in) || lower.endsWith(".pdf")) {
                        temp = File.createTempFile("reader", ".pdf", getCacheDir());
                        try (FileOutputStream out = new FileOutputStream(temp)) {
                            byte[] buf = new byte[65536];
                            int total = 0, n;
                            while ((n = in.read(buf)) != -1) {
                                if ((total += n) > 256*1024*1024) throw new Document.ReadError("PDF 超过 256 MiB，无法打开");
                                out.write(buf, 0, n);
                            }
                        }
                        ParcelFileDescriptor fd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY);
                        try {
                            pdf = new PdfRenderer(fd);
                        } catch (SecurityException e) {
                            throw new Document.ReadError("PDF 已加密或受保护，暂不支持打开");
                        } catch (IOException | IllegalArgumentException e) {
                            throw new Document.ReadError("PDF 格式无效或文件已损坏");
                        } finally {
                            if (pdf == null) fd.close();
                        }
                        count = pdf.getPageCount();
                        if (count == 0) throw new IOException();
                    } else content = Document.decode(Document.read(in, 8*1024*1024));
                }
                final String value = content;
                final int length = count;
                post(id, () -> {
                    name = filename;
                    page = 0;
                    pages = length;
                    text = value;
                    preview = previewMarkdown;
                    show();
                });
            } catch (Exception e) {
                String message = Document.errorMessage(e);
                post(id, () -> { home(); toast(message); });
            }
        });
    }
    private void post(int id, Runnable r) {
        runOnUiThread(() -> { if (!isDestroyed() && generation == id) r.run(); });
    }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void show() {
        if (text == null && pages == 0) { header(); return; }
        header();
        web = new WebView(this);
        web.setBackgroundColor(paper());
        WebSettings settings = web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(zoom);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) { return true; }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout tools = row();
        if (pages > 0) {
            button(tools, "上一页", () -> { if (page > 0) { page--; show(); } });
            button(tools, (page+1)+" / "+pages, this::jump);
            button(tools, "下一页", () -> { if (page+1 < pages) { page++; show(); } });
            renderPdf(++generation, page);
            return;
        }
        button(tools, "A−", () -> resize(-10));
        button(tools, "A+", () -> resize(10));
        button(tools, preview ? "源码" : "预览", () -> { preview = !preview; show(); });
        button(tools, "查找", this::search);
        final int id = ++generation;
        final boolean md = preview;
        String source = text;
        String color = dark ? "#e5eee9" : "#163c37";
        worker.execute(() -> {
            String body = md ? Document.markdown(source) : "<pre>"+android.text.TextUtils.htmlEncode(source)+"</pre>";
            String html = "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                +"<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'\">"
                +"<style>body{margin:16px;color:"+color+";font:17px/1.75 sans-serif;overflow-wrap:anywhere}"
                +"pre{white-space:pre-wrap;font:15px/1.65 monospace}code,blockquote{background:#80999022}"
                +"blockquote{margin:0;padding:8px 12px;border-left:3px solid #499b88}a{color:inherit}"
                +"table{border-collapse:collapse}td,th{border:1px solid #829890;padding:5px}</style>"+body;
            post(id, () -> web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null));
        });
    }
    private void resize(int delta) {
        zoom = Math.max(60, Math.min(250, zoom+delta));
        web.getSettings().setTextZoom(zoom);
        prefs.edit().putInt("zoom", zoom).apply();
    }
    private void search() {
        EditText input = new EditText(this);
        new AlertDialog.Builder(this).setTitle("查找文本").setView(input)
            .setPositiveButton("查找", (d,w) -> {
                web.findAllAsync(input.getText().toString());
                LinearLayout bar = row();
                button(bar, "上一个", () -> web.findNext(false));
                button(bar, "下一个", () -> web.findNext(true));
                button(bar, "完成", () -> { web.clearMatches(); root.removeView(bar); });
            }).show();
    }
    private void jump() {
        EditText input = new EditText(this);
        input.setInputType(2);
        new AlertDialog.Builder(this).setTitle("跳转到页码").setView(input)
            .setPositiveButton("跳转", (d,w) -> {
                try {
                    int target = Integer.parseInt(input.getText().toString());
                    if (target < 1 || target > pages) throw new NumberFormatException();
                    page = target-1;
                    show();
                } catch (NumberFormatException e) { toast("页码无效"); }
            }).show();
    }
    private void renderPdf(int id, int index) {
        worker.execute(() -> {
            try (PdfRenderer.Page p = pdf.openPage(index)) {
                float scale = 2200f/Math.max(p.getWidth(), p.getHeight());
                Bitmap bm = Bitmap.createBitmap(Math.max(1,(int)(scale*p.getWidth())),
                    Math.max(1,(int)(scale*p.getHeight())), Bitmap.Config.ARGB_8888);
                bm.eraseColor(Color.WHITE);
                p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.JPEG, 90, bytes);
                bm.recycle();
                String data = android.util.Base64.encodeToString(bytes.toByteArray(), android.util.Base64.NO_WRAP);
                post(id, () -> web.loadDataWithBaseURL(null,
                    "<meta name='viewport' content='width=device-width'><body style='margin:0'><img width='100%' src='data:image/jpeg;base64,"
                    +data+"'>", "text/html","utf-8",null));
            } catch (Exception e) { post(id, () -> toast("页面渲染失败")); }
        });
    }
    @Override public void onBackPressed() { if (current != null) home(); else super.onBackPressed(); }
    @Override protected void onDestroy() {
        generation++;
        worker.execute(this::closePdf);
        worker.shutdown();
        if (web != null) { root.removeView(web); web.destroy(); }
        super.onDestroy();
    }
}

