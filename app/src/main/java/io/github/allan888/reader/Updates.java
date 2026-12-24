package io.github.allan888.reader;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class Updates {
    private static final String BASE = "https://github.com/allan888/CrawlingReader/releases/";
    private final MainActivity activity;
    private final PackageInfo installed;
    private final AtomicBoolean busy = new AtomicBoolean();
    final String version;

    Updates(MainActivity a) {
        activity = a;
        try {
            installed = a.getPackageManager().getPackageInfo(a.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            version = installed.versionName;
        } catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
    }

    private HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "CrawlingReader/"+version);
        return c;
    }

    private void ui(Runnable action) {
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) action.run();
        });
    }

    void check(boolean manual) {
        SharedPreferences prefs = activity.getSharedPreferences("updates",0);
        long now = System.currentTimeMillis();
        if (!manual && now - prefs.getLong("last",0) < 86400000) return;
        if (!busy.compareAndSet(false,true)) return;
        prefs.edit().putLong("last",now).apply();
        if (manual) activity.toast("正在检查更新…");
        new Thread(() -> {
            try {
                HttpURLConnection c = connect(BASE+"latest");
                c.setInstanceFollowRedirects(false);
                String location;
                try {
                    c.getResponseCode();
                    location = c.getHeaderField("Location");
                } finally { c.disconnect(); }
                if (location == null || !location.startsWith(BASE+"tag/")) throw new IOException();
                String tag = location.substring((BASE+"tag/").length());
                if (!tag.matches("v1\\.0\\.[0-9]+")) throw new IOException();
                long code = Long.parseLong(tag.substring(5));
                if (code <= installed.getLongVersionCode()) {
                    if (manual) ui(() -> activity.toast("已是最新版本"));
                    return;
                }
                ui(() -> new AlertDialog.Builder(activity).setTitle("发现新版本 "+tag)
                    .setMessage("从 GitHub 下载并验证安装包？")
                    .setNegativeButton("稍后",null)
                    .setPositiveButton("下载更新",(d,w) -> download(tag,code)).show());
            } catch (Exception e) {
                if (manual) ui(() -> activity.toast("检查失败，请检查 GitHub 连接"));
            } finally { busy.set(false); }
        }).start();
    }

    private void download(String tag, long code) {
        if (!busy.compareAndSet(false,true)) return;
        activity.toast("正在下载安装包…");
        new Thread(() -> {
            File dir = new File(activity.getCacheDir(),"updates");
            dir.mkdirs();
            File apk = new File(dir,tag+".apk");
            try {
                HttpURLConnection c = connect(BASE+"download/"+tag+"/CrawlingReader.apk");
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                    byte[] buf = new byte[32768];
                    int size = 0;
                    for (int n; (n=in.read(buf)) != -1;) {
                        if ((size+=n) > 64*1024*1024) throw new IOException();
                        out.write(buf,0,n);
                    }
                } finally { c.disconnect(); }
                PackageInfo info = activity.getPackageManager().getPackageArchiveInfo(
                    apk.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
                if (info == null || !installed.packageName.equals(info.packageName)
                        || info.getLongVersionCode() != code || code <= installed.getLongVersionCode()
                        || info.signingInfo == null || !Arrays.equals(installed.signingInfo.getApkContentsSigners(),
                        info.signingInfo.getApkContentsSigners())) throw new SecurityException();
                ui(() -> install(apk));
            } catch (Exception e) {
                apk.delete();
                ui(() -> activity.toast("下载或签名校验失败，已取消更新"));
            } finally { busy.set(false); }
        }).start();
    }

    private void install(File apk) {
        try {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                new AlertDialog.Builder(activity).setTitle("需要安装权限")
                    .setMessage("请在系统设置中允许此来源，返回后点“继续安装”。")
                    .setPositiveButton("去设置",(d,w) -> {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:"+activity.getPackageName())));
                            new AlertDialog.Builder(activity).setPositiveButton("继续安装",(x,y) -> install(apk))
                                .setNegativeButton("取消",null).show();
                        } catch (ActivityNotFoundException e) { activity.toast("请手动打开安装权限"); }
                    }).setNegativeButton("取消",null).show();
                return;
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName()+".files",apk);
            activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,
                "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) { activity.toast("无法启动系统安装器"); }
    }
}
