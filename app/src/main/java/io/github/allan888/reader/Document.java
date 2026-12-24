package io.github.allan888.reader;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.ext.gfm.tables.TablesExtension;

final class Document {
    static final class ReadError extends IOException {
        ReadError(String message) { super(message); }
    }

    static String errorMessage(Exception e) {
        if (e instanceof ReadError) return e.getMessage();
        if (e instanceof FileNotFoundException) return "找不到文件或文件已移动，请刷新文件列表后重新选择";
        if (e instanceof SecurityException) return "没有读取权限，请在应用内重新选择文件";
        return "读取失败，请确认文件仍可访问后重试";
    }

    // A provider can return short reads or mislabel a text document as a PDF.
    static boolean hasPdfHeader(BufferedInputStream input) throws IOException {
        input.mark(8);
        try {
            for (byte b : "%PDF-".getBytes(StandardCharsets.US_ASCII)) {
                if (input.read() != b) return false;
            }
            return true;
        } finally {
            input.reset();
        }
    }

    static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) != -1;) {
            if (out.size() + n > limit) throw new ReadError("文本文件超过 " + limit / 1048576 + " MiB，无法打开");
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }

    static String decode(byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes);
        if (bytes.length >= 2 && (data.getShort(0) == -2 || data.getShort(0) == -257))
            return new String(bytes, StandardCharsets.UTF_16);
        for (byte b : bytes) if (b == 0) throw new ReadError("文件包含二进制数据或使用了不支持的文本编码");
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(data).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("GB18030"));
        }
    }

    static String markdown(String text) {
        var extensions = Collections.singletonList(TablesExtension.create());
        return HtmlRenderer.builder().extensions(extensions).escapeHtml(true).sanitizeUrls(true)
            .build().render(Parser.builder().extensions(extensions).build().parse(text));
    }
}
