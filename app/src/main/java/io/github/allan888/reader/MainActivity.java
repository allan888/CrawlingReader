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
    private String officeFormat;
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
        Uri incoming = getIntent().getData();
        if (incoming != null && (getPackageName()+".files").equals(incoming.getAuthority())
                && incoming.getPath() != null && incoming.getPath().startsWith("/defaults/")) {
            setResult(RESULT_OK);
            finish();
            return;
        }
        defaults = new Defaults(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        prefs = getSharedPreferences("reader", MODE_PRIVATE);
        dark = prefs.getBoolean("dark", false);
        zoom = prefs.getInt("zoom", 110);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        if (Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars()
                | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
            v.setPadding(edges.left, edges.top, edges.right, edges.bottom);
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
        if (current != null) button(bar, "‹ 返回", () -> leave(true));
        title = label(current == null ? "CrawlingReader" : name, 18);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (editor == null && !officeEditing) button(bar, dark ? "日间" : "夜间", () -> {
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
        officeFormat = null;
        text = null;
        pages = 0;
        header();
        LinearLayout center = new LinearLayout(this);
        center.setGravity(Gravity.CENTER);
        center.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(center);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.book);
        center.addView(logo, dp(76), dp(76));
        center.addView(label("本地文档", 25));
        center.addView(label("TXT  ·  Markdown  ·  PDF  ·  CONF", 15));
        center.addView(label("Word  ·  PowerPoint  ·  Excel", 15));
        Button pick = new Button(this);
        pick.setText("选择文件");
        pick.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff14695e));
        pick.setTextColor(Color.WHITE);
        pick.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION), 10));
        center.addView(pick, dp(210), dp(60));
        button(center, "新建文件", this::chooseNewFile);
        button(center, "设置默认打开", defaults::choose);
        LinearLayout footer = row();
        footer.addView(label("v" + updates.version, 14));
        button(footer, "检查更新", () -> updates.check(true));
    }
    private static final int CREATE = 100;
    private List<String> newFormats() {
        List<String> formats = defaults.textExtensions();
        formats.addAll(3, Arrays.asList("docx","xlsx","pptx"));
        return formats;
    }
    private void chooseNewFile() {
        List<String> formats = newFormats();
        String[] labels = new String[formats.size()];
        String[] names = {"纯文本","Markdown","配置文件","Word 文档","Excel 工作簿","PowerPoint 演示文稿"};
        for (int i=0; i<labels.length; i++)
            labels[i] = (i<names.length ? names[i]+"   " : "")+"."+formats.get(i);
        new AlertDialog.Builder(this).setTitle("新建文件").setItems(labels, (d,i)->{
            String ext = formats.get(i);
            String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            int office = Arrays.asList(Office.EXT).indexOf(ext);
            if (office>=0) mime = Office.MIME[office];
            // Unknown extensions must not be renamed to .txt by DocumentsUI.
            if (mime==null) mime = "application/x-"+ext;
            try {
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
                    .putExtra(Intent.EXTRA_TITLE,"未命名."+ext), CREATE+i);
            } catch (ActivityNotFoundException e) { toast("无法打开系统文件选择器"); }
        }).setNegativeButton("取消",null).show();
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == Defaults.REQUEST) {
            if (result == RESULT_OK) defaults.next();
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request>=CREATE && request-CREATE<newFormats().size()) {
            open(data.getData(),newFormats().get(request-CREATE));
            return;
        }
        if (request == 10) open(data.getData());
        if (request == OFFICE_COPY || request == OFFICE_AUTHORIZE) exportOffice(data.getData(),request==OFFICE_COPY);
        if (request == SAVE_AS || request == AUTHORIZE) writeDocument(data.getData(), request == SAVE_AS);
    }
    private void open(Uri uri) {
        open(uri,null);
    }
    private void open(Uri uri,String createExt) {
        if (!"content".equals(uri.getScheme())) { toast("请选择本地文档"); return; }
        current = uri;
        name = createExt==null ? "正在打开…" : "正在新建…";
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
                String mime = null;
                try { mime = resolver.getType(uri); }
                catch (RuntimeException ignored) { /* Metadata is optional. */ }
                final boolean previewMarkdown = markdown || "text/markdown".equals(mime);
                final String format = Office.format(filename, mime);
                if (createExt!=null) {
                    if (!lower.endsWith("."+createExt))
                        throw new Document.ReadError("请保留文件后缀 ."+createExt+"，未写入内容");
                    if (format!=null) {
                        try (InputStream check=resolver.openInputStream(uri)) {
                            if (check==null || check.read()!=-1)
                                throw new Document.ReadError("无法确认文件为空，请新建其他文件");
                        }
                        try (InputStream template=getAssets().open("templates/blank."+createExt);
                             OutputStream out=resolver.openOutputStream(uri,"wt")) {
                            if (out==null) throw new IOException();
                            byte[] bytes=new byte[8192];
                            for (int n;(n=template.read(bytes))!=-1;) out.write(bytes,0,n);
                        }
                    }
                }
                Document.Source content = null;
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
                    } else if (format != null) {
                        temp = File.createTempFile("office", "."+format, getCacheDir());
                        Office.prepare(in, temp, format);
                    } else content = new Document.Source(Document.read(in, Document.LIMIT));
                }
                final Document.Source value = content;
                final int length = count;
                post(id, () -> {
                    name = filename;
                    page = 0;
                    pages = length;
                    officeFormat = length == 0 ? format : null;
                    source = value;
                    text = value == null ? null : value.text;
                    preview = previewMarkdown;
                    if (createExt!=null) {
                        if (text!=null) { edit(); return; }
                        officeEditing=officeFormat!=null;
                    }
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
        if (text == null && pages == 0 && officeFormat == null) { header(); return; }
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
        if (officeFormat != null) {
            officeTools();
            return;
        }
        LinearLayout tools = row();
        if (pages > 0) {
            button(tools, "上一页", () -> { if (page > 0) { page--; show(); } });
            button(tools, (page+1)+" / "+pages, this::jump);
            button(tools, "下一页", () -> { if (page+1 < pages) { page++; show(); } });
            renderPdf(++generation, page);
            return;
        }
        button(tools, "编辑", this::edit);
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
    private boolean officeEditing;
    private OfficeExport export;
    private static final int OFFICE_COPY=31, OFFICE_AUTHORIZE=32;

    private String outputFormat() {
        return officeFormat.endsWith("x") ? officeFormat : officeFormat+"x";
    }
    private void officeTools() {
        OfficeView.load(web,temp,officeFormat,dark,officeEditing);
        LinearLayout tools=row();
        boolean legacy=!officeFormat.endsWith("x");
        if (!officeEditing) {
            Runnable start=()->{officeEditing=true;show();};
            button(tools,legacy?"转换并编辑":"编辑",()->{
                if (!legacy) {start.run();return;}
                new AlertDialog.Builder(this).setTitle("转换为 "+outputFormat().toUpperCase(Locale.ROOT)+" 副本")
                    .setMessage("旧格式仅提取正文、幻灯片文字或工作表数据。图片、复杂布局、批注和部分公式可能丢失。原文件不会被覆盖。")
                    .setPositiveButton("继续",(d,w)->start.run()).setNegativeButton("取消",null).show();
            });
        } else {
            button(tools,"阅读",()->leave(false));
            button(tools,"另存为",()->officeSave(true,false));
            if (!legacy) button(tools,"保存",()->officeSave(false,false));
        }
    }
    private void officeSave(boolean copy,boolean exit) {
        if (saving) return;
        exitAfterSave=exit;
        if (copy || !officeFormat.endsWith("x")) {
            String ext=outputFormat();
            int i=Arrays.asList(Office.EXT).indexOf(ext);
            String file=new File(name).getName().replaceFirst("(?i)\\.(docx?|pptx?|xlsx?)$","");
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType(Office.MIME[i]).addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_TITLE,file+"-副本."+ext),OFFICE_COPY);
        } else if (checkUriPermission(current,android.os.Process.myPid(),android.os.Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this).setTitle("需要写入权限")
                .setMessage("请重新选择原文件「"+name+"」授权保存，或另存为副本。")
                .setPositiveButton("选择原文件",(d,w)->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION),OFFICE_AUTHORIZE))
                .setNeutralButton("另存为",(d,w)->officeSave(true,exit)).setNegativeButton("取消",null).show();
        } else exportOffice(current,false);
    }

    private void exportOffice(Uri target,boolean copy) {
        if (saving || !officeEditing || !"content".equals(target.getScheme())) return;
        if (copy && target.equals(current)) { toast("请选择新的副本文件"); return; }
        File staged;
        String format=outputFormat();
        try { staged=File.createTempFile("save-","."+format,getCacheDir()); }
        catch (IOException e) {toast("临时空间不足");return;}
        saving=true;
        title.setText("正在保存…");
        int id=generation;
        export=new OfficeExport(web,staged,worker,file->worker.execute(()->{
            try {
                String selected=null;
                try (Cursor c=getContentResolver().query(target,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
                    if(c!=null && c.moveToFirst()) selected=c.getString(0);
                } catch (RuntimeException ignored) {}
                if(!copy && !target.equals(current) && !name.equals(selected))
                    throw new Document.ReadError("文件名不一致，请重新选择原文件");
                if(copy && selected!=null && !selected.toLowerCase(Locale.ROOT).endsWith("."+format))
                    throw new Document.ReadError("请使用 ."+format+" 后缀保存副本");
                OfficeExport.commit(getContentResolver(),target,temp,file,format,!copy);
                String savedName=selected==null?(copy?"副本."+format:name):selected;
                post(id,()->{
                    export=null;
                    temp.delete();
                    temp=file;
                    current=target;
                    name=savedName;
                    officeFormat=format;
                    saving=false;
                    toast("已保存 "+name);
                    endEdit(exitAfterSave);
                });
            } catch (Exception e) {
                file.delete();
                post(id,()->{
                    web.evaluateJavascript("window.crResume && window.crResume()",null);
                    officeError(e instanceof Document.ReadError?e.getMessage():"无法保存。请检查文件权限或另存为。");
                });
            }
        }),this::officeError);
        export.start();
    }
    private void officeError(String reason) {
        saving=false;
        export=null;
        title.setText(name);
        new AlertDialog.Builder(this).setTitle("未保存").setMessage(reason)
            .setPositiveButton("继续编辑",null).setNeutralButton("另存为",(d,w)->officeSave(true,exitAfterSave)).show();
    }

    private Document.Source source;
    private EditText editor;
    private Defaults defaults;
    private boolean saving, exitAfterSave;
    private static final int SAVE_AS = 11, AUTHORIZE = 12;

    private void edit() {
        generation++;
        editor = new EditText(this);
        header();
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setTextSize(15 * zoom / 100f);
        editor.setTextColor(ink());
        editor.setBackgroundColor(paper());
        editor.setPadding(dp(16), dp(10), dp(16), dp(10));
        editor.setText(text);
        editor.setSelection(0);
        root.addView(editor, new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout tools = row();
        button(tools, "阅读", () -> leave(false));
        button(tools, "另存为", () -> { if (!saving) { exitAfterSave = false; saveAs(); } });
        button(tools, "保存", () -> save(false));
        editor.requestFocus();
    }

    private void leave(boolean exit) {
        if (saving) { toast("正在保存，请稍候"); return; }
        if (officeEditing) {
            web.evaluateJavascript("!!window.crDirty",dirty->{
                if (!officeEditing || saving || isDestroyed()) return;
                if (!"true".equals(dirty)) { endEdit(exit); return; }
                boolean copy=!officeFormat.endsWith("x");
                new AlertDialog.Builder(this).setTitle("保存修改？").setMessage(name)
                    .setPositiveButton(copy?"另存为":"保存",(d,w)->officeSave(copy,exit))
                    .setNegativeButton("放弃修改",(d,w)->endEdit(exit))
                    .setNeutralButton("继续编辑",null).show();
            });
            return;
        }
        if (editor != null && !text.contentEquals(editor.getText())) {
            new AlertDialog.Builder(this).setTitle("保存修改？")
                .setMessage(name)
                .setPositiveButton("保存", (d,w) -> save(exit))
                .setNegativeButton("放弃修改", (d,w) -> endEdit(exit))
                .setNeutralButton("继续编辑",null).show();
        } else endEdit(exit);
    }

    private void endEdit(boolean exit) {
        officeEditing=false;
        if (editor != null) {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(editor.getWindowToken(),0);
            editor = null;
        }
        if (exit) finish(); else show();
    }

    private void saveAs() {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE, new File(name).getName());
        startActivityForResult(create, SAVE_AS);
    }

    private void save(boolean exit) {
        if (saving) return;
        exitAfterSave = exit;
        if (text.contentEquals(editor.getText())) { endEdit(exit); return; }
        if (checkUriPermission(current, android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this).setTitle("文件管理器仅提供了读取权限")
                .setMessage("请在系统文件选择器中重新选择原文件「"+name+"」以授权保存，或将修改另存为副本。")
                .setPositiveButton("选择原文件", (d,w) -> startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*").addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
                            Intent.FLAG_GRANT_READ_URI_PERMISSION), AUTHORIZE))
                .setNeutralButton("另存为", (d,w) -> saveAs()).setNegativeButton("取消",null).show();
            return;
        }
        writeDocument(current, false);
    }

    private byte[] readBack(Uri target) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(target)) {
            if (in == null) throw new IOException();
            return Document.read(in, Document.LIMIT);
        }
    }

    private void writeDocument(Uri target, boolean copy) {
        if (saving || editor == null || !"content".equals(target.getScheme())) return;
        saving = true;
        editor.setEnabled(false);
        String draft = editor.getText().toString();
        int id = generation;
        String oldName = name;
        worker.execute(() -> {
            try {
                byte[] data = source.encode(draft);
                String selected = null;
                try (Cursor c = getContentResolver().query(target,
                        new String[]{OpenableColumns.DISPLAY_NAME}, null,null,null)) {
                    if (c != null && c.moveToFirst()) selected = c.getString(0);
                } catch (RuntimeException ignored) {}
                if (!copy || target.equals(current)) {
                    if (!target.equals(current) && !oldName.equals(selected))
                        throw new Document.ReadError("文件名不同，请重新选择原文件或另存为");
                    source.checkOriginal(readBack(target));
                }
                try (OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                    if (out == null) throw new IOException();
                    out.write(data);
                }
                if (!Arrays.equals(data, readBack(target)))
                    throw new Document.ReadError("无法确认写入结果，请保留修改并另存为");
                Document.Source updated = new Document.Source(data);
                String newName = selected == null ? oldName : selected;
                post(id, () -> {
                    current = target;
                    name = newName;
                    source = updated;
                    text = updated.text;
                    saving = false;
                    toast("已保存 "+name);
                    endEdit(exitAfterSave);
                });
            } catch (Exception e) {
                String reason = e instanceof Document.ReadError ? e.getMessage()
                    : "写入失败，请检查权限和存储空间。修改仍在编辑器中。";
                post(id, () -> {
                    saving = false;
                    editor.setEnabled(true);
                    new AlertDialog.Builder(this).setTitle("未能确认保存").setMessage(reason)
                        .setPositiveButton("另存为", (d,w) -> saveAs())
                        .setNegativeButton("继续编辑", null).show();
                });
            }
        });
    }
    @Override public void onBackPressed() { leave(true); }
    @Override protected void onDestroy() {
        generation++;
        if (export!=null) export.cancel();
        worker.execute(this::closePdf);
        worker.shutdown();
        if (web != null) { root.removeView(web); web.destroy(); }
        super.onDestroy();
    }
}

