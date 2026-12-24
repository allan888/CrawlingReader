package io.github.allan888.reader;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.ext.gfm.tables.TablesExtension;

final class Document {
    static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) != -1;) {
            if (out.size() + n > limit) throw new IOException("文件超过大小限制");
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }

    static String decode(byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes);
        if (bytes.length >= 2 && (data.getShort(0) == -2 || data.getShort(0) == -257))
            return new String(bytes, StandardCharsets.UTF_16);
        for (byte b : bytes) if (b == 0) throw new IOException("不支持此二进制文件");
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
