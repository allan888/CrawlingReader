package io.github.allan888.reader;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.*;

public class DocumentTest {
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
