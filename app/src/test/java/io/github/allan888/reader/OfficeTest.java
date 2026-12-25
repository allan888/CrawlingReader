package io.github.allan888.reader;

import java.io.*;
import java.util.zip.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class OfficeTest {
    @Test public void recognizesOfficeBySuffixOrMime() {
        for (int i=0;i<Office.EXT.length;i++) {
            assertEquals(Office.EXT[i],Office.format("测试.1."+Office.EXT[i].toUpperCase(),null));
            assertEquals(Office.EXT[i],Office.format("123",Office.MIME[i]));
        }
        assertNull(Office.format("note.md",Office.MIME[0]));
        assertNull(Office.format("test.pptx.txt",null));
    }
    @Test public void verifiesContainer() throws Exception {
        File tmp = File.createTempFile("office-test",".bin");
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                zip.putNextEntry(new ZipEntry("word/document.xml"));
                zip.write("<document/>".getBytes());
            }
            Office.prepare(new ByteArrayInputStream(bytes.toByteArray()),tmp,"docx");
            for (String bad : new String[]{"pptx","xlsx","doc","xls","ppt"}) {
                assertThrows(Document.ReadError.class, () ->
                    Office.prepare(new ByteArrayInputStream(bytes.toByteArray()),tmp,bad));
            }
        } finally { tmp.delete(); }
    }
}
