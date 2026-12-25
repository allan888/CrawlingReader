package io.github.allan888.reader;

import android.content.ContentResolver;
import android.net.Uri;
import android.util.Base64;
import android.webkit.WebView;
import org.json.JSONArray;
import java.io.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Native UI initiates each export. Documents have no JavaScript interface to Android. */
final class OfficeExport {
    private final WebView web;
    private final File file;
    private final Consumer<File> complete;
    private final Consumer<String> error;
    private final Executor worker;
    private boolean stopped;

    OfficeExport(WebView web, File file, Executor worker, Consumer<File> complete, Consumer<String> error) {
        this.web=web;
        this.file=file;
        this.worker=worker;
        this.complete=complete;
        this.error=error;
    }
    void start() {
        web.evaluateJavascript("window.crStart && window.crStart();window.crStatus",s -> poll(s,0));
    }
    void cancel() {
        stopped=true;
        file.delete();
    }
    private void fail(String reason) {
        if (stopped) return;
        cancel();
        web.evaluateJavascript("window.crResume && window.crResume()",null);
        error.accept(reason);
    }
    private void poll(String json, int tries) {
        if (stopped) return;
        try {
            String state=new JSONArray("["+json+"]").optString(0,"");
            if (state.equals("working") && tries<600) {
                web.postDelayed(()->{
                    if (!stopped) web.evaluateJavascript("window.crStatus",s->poll(s,tries+1));
                },120);
            } else if (state.startsWith("ok:")) {
                int size=Integer.parseInt(state.substring(3));
                if (size<=0 || size>48*1024*1024) throw new IOException();
                receive(0,size);
            } else if (state.startsWith("error:")) fail(state.substring(6));
            else fail(state.equals("working")?"导出超时，请稍后重试":"编辑器尚未就绪");
        } catch (Exception e) { fail("无法生成文档"); }
    }
    private void receive(int offset,int size) {
        if (stopped) return;
        web.evaluateJavascript("window.crChunk("+offset+")", raw->{
            if (stopped) return;
            worker.execute(()->{
                try (FileOutputStream out=new FileOutputStream(file,true)) {
                    byte[] b=Base64.decode(new JSONArray("["+raw+"]").getString(0),Base64.DEFAULT);
                    if (b.length!=Math.min(196608,size-offset)) throw new IOException();
                    out.write(b);
                } catch(Exception e) {
                    web.post(()->fail("生成文档失败，请检查剩余空间"));
                    return;
                }
                web.post(()->{
                    if (stopped) return;
                    if (size-offset<=196608) complete.accept(file);
                    else receive(offset+196608,size);
                });
            });
        });
    }

    private static boolean same(ContentResolver resolver, Uri uri, File file) throws IOException {
        try (InputStream in=resolver.openInputStream(uri); InputStream local=new FileInputStream(file)) {
            if (in==null) return false;
            byte[] a=new byte[65536],b=new byte[65536];
            DataInputStream original=new DataInputStream(local);
            for(int n;(n=in.read(a))!=-1;) {
                original.readFully(b,0,n);
                for(int i=0;i<n;i++) if(a[i]!=b[i]) return false;
            }
            return original.read()==-1;
        } catch(EOFException e) {return false;}
    }
    private static void write(ContentResolver resolver,Uri uri,File file) throws IOException {
        try (InputStream in=new FileInputStream(file); OutputStream out=resolver.openOutputStream(uri,"wt")) {
            if(out==null) throw new IOException();
            byte[] b=new byte[65536];
            for(int n;(n=in.read(b))!=-1;) out.write(b,0,n);
        }
        if (!same(resolver,uri,file)) throw new IOException();
    }
    static void commit(ContentResolver resolver,Uri uri,File original,File staged,String format,boolean overwrite) throws IOException {
        Office.validate(staged,format);
        if (overwrite && !same(resolver,uri,original))
            throw new Document.ReadError("原文件已变化或所选文件不一致，请另存为");
        try {
            write(resolver,uri,staged);
        } catch (IOException | RuntimeException failure) {
            if (overwrite) {
                try { write(resolver,uri,original); }
                catch (Exception ignored) {
                    throw new Document.ReadError("保存失败，无法确认原文件完整。请先将修改另存为副本。");
                }
                throw new Document.ReadError("保存失败，已恢复原文件。请另存为。");
            }
            throw new Document.ReadError("写入副本失败，请检查权限或剩余空间");
        }
    }
}
