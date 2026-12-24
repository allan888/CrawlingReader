package io.github.allan888.reader;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.*;

public class DocumentTest {
    @Test public void savePreservesEncodingAndLineBreaks() throws Exception {
        for (String cs : new String[]{"UTF-8","UTF-16","UTF-16LE","GB18030"}) {
            String prefix = "UTF-16LE".equals(cs) ? "\ufeff" : "";
            byte[] b = (prefix+"中文\r\n").getBytes(cs);
            Document.Source src = new Document.Source(b);
            src.checkOriginal(b);
            assertEquals("中文\n", src.text);
            assertArrayEquals((prefix+"中文\r\n修改").getBytes(cs), src.encode(src.text+"修改"));
        }
        Document.Source src = new Document.Source("\ufeffabc".getBytes(StandardCharsets.UTF_8));
        assertArrayEquals("\ufeffxyz".getBytes(StandardCharsets.UTF_8),src.encode("xyz"));
    }
    @Test(expected=Document.ReadError.class) public void externalChangesBlockOverwrite() throws Exception {
        new Document.Source(new byte[]{65}).checkOriginal(new byte[]{66});
    }
    @Test public void editEmptyAndMarkdown() throws Exception {
        Document.Source blank = new Document.Source(new byte[0]);
        assertEquals("# 标题",Document.decode(blank.encode("# 标题")));
    }
    @Test public void detectContentWithoutConsumingText() throws Exception {
        for (String sample : new String[]{"", "中文", "# Markdown", "%PD", "%PDF-1.7"}) {
            byte[] b = sample.getBytes(StandardCharsets.UTF_8);
            BufferedInputStream in = new BufferedInputStream(new ByteArrayInputStream(b), 2);
            assertEquals(sample.startsWith("%PDF-"), Document.hasPdfHeader(in));
            assertArrayEquals(b, Document.read(in, 64));
        }
    }
    @Test public void missingOrDeniedDocuments() {
        assertTrue(Document.errorMessage(new FileNotFoundException()).contains("找不到文件"));
        assertTrue(Document.errorMessage(new SecurityException()).contains("权限"));
        assertFalse(Document.errorMessage(new IOException()).contains("PDF"));
    }
    @Test public void encodings() throws Exception {
        for (String cs : new String[]{"UTF-8","UTF-16","GB18030"})
            assertEquals("中文文档",Document.decode("中文文档".getBytes(cs)));
        assertEquals("abc",Document.decode("\ufeffabc".getBytes(StandardCharsets.UTF_8)));
    }
    @Test public void preview() {
        String html = Document.markdown("# Title\n\n|a|b|\n|---|---|\n|1|2|\n\n<script>alert(1)</script>");
        assertTrue(html.contains("<h1>Title</h1>"));
        assertTrue(html.contains("<table>"));
        assertFalse(html.contains("<script>"));
    }
    @Test(expected=IOException.class) public void binary() throws Exception { Document.decode(new byte[]{1,0,3}); }
    @Test(expected=IOException.class) public void limit() throws Exception {
        Document.read(new ByteArrayInputStream(new byte[12]),10);
    }
}
