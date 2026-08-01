package org.jd2m;

import cn.hutool.core.io.FileUtil;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

//把java源码中的unicode转义序列还原为可读的中文
public class Unicode2CN {

    //入口方法
    public static void toCN(File sourceFile) throws IOException {
        File aimFile = new File(sourceFile.getPath() + ".tmp");
        toCN(sourceFile, aimFile);
        FileUtil.move(aimFile, sourceFile, true);
    }

    private static void toCN(File file, File aim) throws IOException {
        List<String> allLines = new ArrayList<>(1024);
        FileUtil.readLines(file, StandardCharsets.UTF_8, allLines);
        for (int i = 0; i < allLines.size(); i++) {
            allLines.set(i, ascii2Native(allLines.get(i)));
        }
        FileUtil.writeLines(allLines, aim, StandardCharsets.UTF_8);
    }

    public static String ascii2Native(String str) {
        StringBuilder sb = new StringBuilder();
        int begin = 0;
        int index = str.indexOf("\\u");
        while (index != -1) {
            sb.append(str, begin, index);
            if (index + 6 <= str.length() && isHex(str, index + 2, index + 6)) {
                sb.append(ascii2Char(str.substring(index, index + 6)));
                begin = index + 6;
            } else {
                sb.append("\\u");
                begin = index + 2;
            }
            index = str.indexOf("\\u", begin);
        }
        sb.append(str.substring(begin));
        return sb.toString();
    }


    private static boolean isHex(String str, int start, int end) {
        for (int i = start; i < end; i++) {
            char c = str.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }

    private static char ascii2Char(String str) {
        if (str.length() != 6) {
            throw new IllegalArgumentException("Length must be 6, got: " + str.length());
        }
        if (!"\\u".equals(str.substring(0, 2))) {
            throw new IllegalArgumentException("Must start with \\u");
        }
        String tmp = str.substring(2, 4);
        int code = Integer.parseInt(tmp, 16) << 8;
        tmp = str.substring(4, 6);
        code += Integer.parseInt(tmp, 16);
        return (char) code;
    }
}
