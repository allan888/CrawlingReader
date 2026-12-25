package io.github.allan888.reader;

import java.io.*;
import java.util.*;
import java.util.zip.*;

final class Office {
    static final String[] EXT = {"doc","docx","ppt","pptx","xls","xlsx"};
    static final String[] MIME = {
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    };

    static String format(String name, String mime) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String ext : EXT) if (lower.endsWith("."+ext)) return ext;
        if (lower.matches(".*\\.(txt|conf|md|markdown|log|pdf)$")) return null;
        for (int i=0; i<MIME.length; i++) if (MIME[i].equalsIgnoreCase(mime)) return EXT[i];
        return null;
    }

    static void prepare(InputStream in, File file, String ext) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            byte[] buf = new byte[65536];
            int total = 0;
            for (int n; (n = in.read(buf)) != -1;) {
                if ((total += n) > 48*1024*1024) throw new Document.ReadError("Office 文件超过 48 MiB");
                out.write(buf,0,n);
            }
        }
        validate(file,ext);
    }

    static void validate(File file,String ext) throws IOException {
        try (DataInputStream header = new DataInputStream(new FileInputStream(file))) {
            if (file.length() < 8) throw new Document.ReadError("Office 文件为空或不完整");
            long signature = header.readLong();
            if (!ext.endsWith("x")) {
                if (signature != 0xd0cf11e0a1b11ae1L)
                    throw new Document.ReadError("不是受支持的 Office 二进制文档");
                return;
            }
            if (signature == 0xd0cf11e0a1b11ae1L)
                throw new Document.ReadError("文件可能已加密，暂不支持预览");
        }
        try (ZipFile zip = new ZipFile(file)) {
            String part = ext.equals("docx") ? "word/document.xml"
                : ext.equals("xlsx") ? "xl/workbook.xml" : "ppt/presentation.xml";
            if (zip.getEntry(part) == null) throw new Document.ReadError("Office 文档缺少必要内容");
            long total = 0;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            if (zip.size() > 10000) throw new Document.ReadError("Office 文档包含过多文件");
            while (entries.hasMoreElements()) {
                long size = entries.nextElement().getSize();
                if (size < 0 || size > 128L*1024*1024-total)
                    throw new Document.ReadError("Office 文档解压后超过 128 MiB");
                total += size;
            }
        } catch (ZipException e) { throw new Document.ReadError("Office 文档已损坏或格式不符"); }
    }
}
