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

    static final int LIMIT = 8 * 1024 * 1024;

    static final class Source {
        final byte[] original;
        final String text;
        final Charset charset;
        final int bom;
        final boolean crlf;

        Source(byte[] bytes) throws IOException {
            original = bytes;
            Charset cs = StandardCharsets.UTF_8;
            int prefix = 0;
            if (bytes.length >= 2 && bytes[0] == -1 && bytes[1] == -2) {
                cs = StandardCharsets.UTF_16LE;
                prefix = 2;
            } else if (bytes.length >= 2 && bytes[0] == -2 && bytes[1] == -1) {
                cs = StandardCharsets.UTF_16BE;
                prefix = 2;
            } else {
                for (byte b : bytes) if (b == 0) throw new ReadError("文件包含二进制数据或使用了不支持的文本编码");
                if (bytes.length >= 3 && bytes[0] == -17 && bytes[1] == -69 && bytes[2] == -65) prefix = 3;
            }
            String raw;
            try {
                raw = cs.newDecoder().decode(ByteBuffer.wrap(bytes, prefix, bytes.length-prefix)).toString();
            } catch (CharacterCodingException e) {
                if (prefix != 0) throw new ReadError("文本编码不完整，请检查文件");
                cs = Charset.forName("GB18030");
                raw = new String(bytes, cs);
            }
            charset = cs;
            bom = prefix;
            crlf = raw.contains("\r\n") && !raw.replace("\r\n", "").contains("\n");
            text = crlf ? raw.replace("\r\n", "\n") : raw;
        }

        byte[] encode(String value) throws IOException {
            String raw = crlf ? value.replace("\r\n", "\n").replace("\n", "\r\n") : value;
            ByteBuffer body = charset.newEncoder().encode(CharBuffer.wrap(raw));
            if (body.remaining() + bom > LIMIT) throw new ReadError("保存后的文本超过 8 MiB");
            byte[] result = new byte[body.remaining()+bom];
            System.arraycopy(original, 0, result, 0, bom);
            body.get(result, bom, body.remaining());
            return result;
        }

        void checkOriginal(byte[] existing) throws IOException {
            if (!Arrays.equals(original, existing))
                throw new ReadError("所选文件内容不同或已被修改，请另存为");
            if (!Arrays.equals(original, encode(text)))
                throw new ReadError("原始编码无法完整还原，请另存为");
        }
    }

    static String decode(byte[] bytes) throws IOException { return new Source(bytes).text; }

    static String markdown(String text) {
        var extensions = Collections.singletonList(TablesExtension.create());
        return HtmlRenderer.builder().extensions(extensions).escapeHtml(true).sanitizeUrls(true)
            .build().render(Parser.builder().extensions(extensions).build().parse(text));
    }
}
