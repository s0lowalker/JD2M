package org.jd2m;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Unicode2CNTest {

    @Test
    void testAscii2Native_noUnicode() {
        String input = "Hello World";
        assertEquals("Hello World", Unicode2CN.ascii2Native(input));
    }

    @Test
    void testAscii2Native_singleUnicode() {
        String input = "Hello \\u4e16\\u754c";
        assertEquals("Hello 世界", Unicode2CN.ascii2Native(input));
    }

    @Test
    void testAscii2Native_multipleUnicode() {
        String input = "\\u4f60\\u597d\\uff0c\\u4e16\\u754c";
        assertEquals("你好，世界", Unicode2CN.ascii2Native(input));
    }

    @Test
    void testAscii2Native_mixedContent() {
        String input = "String name = \"\\u7528\\u6237\\u540d\";";
        assertEquals("String name = \"用户名\";", Unicode2CN.ascii2Native(input));
    }

    @Test
    void testAscii2Native_emptyString() {
        assertEquals("", Unicode2CN.ascii2Native(""));
    }

    @Test
    void testAscii2Native_nullLikeSequence() {
        String input = "No unicode here \\u just a backslash";
        assertEquals("No unicode here \\u just a backslash", Unicode2CN.ascii2Native(input));
    }

    @Test
    void testAscii2Char_valid() {
        char c = invokeAscii2Char("\\u4e16");
        assertEquals('世', c);
    }

    @Test
    void testAscii2Char_A() {
        char c = invokeAscii2Char("\\u0041");
        assertEquals('A', c);
    }

    @Test
    void testAscii2Char_digit() {
        char c = invokeAscii2Char("\\u0030");
        assertEquals('0', c);
    }

    @Test
    void testAscii2Char_wrongLength() {
        assertThrows(IllegalArgumentException.class, () -> invokeAscii2Char("\\u4e"));
    }

    @Test
    void testAscii2Char_noPrefix() {
        assertThrows(IllegalArgumentException.class, () -> invokeAscii2Char("4e16ab"));
    }

    private static char invokeAscii2Char(String str) {
        try {
            java.lang.reflect.Method method = Unicode2CN.class.getDeclaredMethod("ascii2Char", String.class);
            method.setAccessible(true);
            return (char) method.invoke(null, str);
        } catch (Exception e) {
            if (e.getCause() instanceof IllegalArgumentException) {
                throw (IllegalArgumentException) e.getCause();
            }
            throw new RuntimeException(e);
        }
    }
}
