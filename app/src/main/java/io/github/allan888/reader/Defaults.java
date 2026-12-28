package io.github.allan888.reader;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.*;

final class Defaults {
    static final int REQUEST = 51;
    private final MainActivity owner;
    private final String[] extensions = {"txt","md","pdf","conf","log","ini","json","xml","yaml","csv","js","html","css","sh","py","java","toml","properties","cfg","config","rc","prop","srt","markdown","jsonl","tsv","sql","c","cpp","kt","rs","go","lua","bat","h","gradle","env","ass","mdown","text","yml"};
    private final String[] types = {"text/plain","text/markdown","application/pdf","application/x-conf",
        "text/x-log","text/x-ini","application/json","application/xml","application/x-yaml","text/csv",
        "application/javascript","text/html","text/css","text/x-shellscript","text/x-python","text/x-java-source",
        "application/toml","text/x-properties"};
    private final Queue<Integer> pending = new ArrayDeque<>();

    Defaults(MainActivity activity) { owner = activity; }

    void choose() {
        String[] labels = new String[extensions.length+Office.EXT.length+1];
        labels[0] = "依次设置全部类型（系统逐项确认）";
        for (int i=0; i<extensions.length; i++) labels[i+1] = "."+extensions[i];
        for (int i=0; i<Office.EXT.length; i++) labels[extensions.length+i+1] = "."+Office.EXT[i];
        new AlertDialog.Builder(owner).setTitle("选择类型后，选本应用并点「始终」")
            .setItems(labels, (d, i) -> {
                pending.clear();
                if (i == 0) {
                    Set<String> seen = new HashSet<>();
                    for (int n=0; n<labels.length-1; n++)
                        if (seen.add(typeFor(n))) pending.add(n);
                }
                else pending.add(i-1);
                next();
            }).setNegativeButton("取消", null)
            .setNeutralButton("设置说明", (d,w) -> new AlertDialog.Builder(owner)
                .setTitle("默认打开方式")
                .setMessage("系统按文件类型记忆选择。若出现选择框，请选 CrawlingReader 并点「始终」。文件管理器若使用专属菜单、空类型或强制选择，仍需在其中手动选择。操作只使用空白示例，不分享你的文档。")
                .setPositiveButton("知道了",null).show()).show();
    }

    List<String> textExtensions() {
        List<String> result = new ArrayList<>(Arrays.asList(extensions));
        result.remove("pdf");
        return result;
    }

    private String typeFor(int index) {
        if (index >= extensions.length) return Office.MIME[index-extensions.length];
        return index < types.length ? types[index] : "text/plain";
    }

    void next() {
        boolean batch = pending.size() > 1;
        while (!pending.isEmpty()) {
            int index = pending.remove();
            String ext = index < extensions.length ? extensions[index] : Office.EXT[index-extensions.length];
            String type = typeFor(index);
            try {
                File dir = new File(owner.getCacheDir(), "defaults");
                dir.mkdirs();
                File sample = new File(dir, "example."+ext);
                sample.createNewFile();
                Uri uri = FileProvider.getUriForFile(owner, owner.getPackageName()+".files", sample);
                Intent action = new Intent(Intent.ACTION_VIEW).setDataAndType(uri,type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ResolveInfo best = owner.getPackageManager().resolveActivity(action, PackageManager.MATCH_DEFAULT_ONLY);
                if (best != null && owner.getPackageName().equals(best.activityInfo.packageName)) {
                    if (!batch && pending.isEmpty()) owner.toast("."+ext+" 示例默认由本应用处理");
                    continue;
                }
                if (best != null && !best.activityInfo.packageName.equals("android")
                        && !best.activityInfo.name.contains("ResolverActivity")) {
                    String pkg = best.activityInfo.packageName;
                    new AlertDialog.Builder(owner).setTitle("."+ext+" 已由其他应用打开")
                        .setMessage("请到该应用的「默认打开」中清除默认设置，然后重新选择。")
                        .setPositiveButton("查看应用设置", (d,w) -> {
                            pending.clear();
                            owner.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:"+pkg)));
                        }).setNegativeButton("跳过",(d,w) -> next()).show();
                    return;
                }
                owner.toast("."+ext+" · 请选择 CrawlingReader 并点「始终」");
                owner.startActivityForResult(action, REQUEST);
                return;
            } catch (IOException | RuntimeException e) {
                owner.toast("无法调起系统选择，请在文件管理器中设置");
                pending.clear();
                return;
            }
        }
        if (batch) owner.toast("这些示例类型已可由本应用直接打开");
    }
}
