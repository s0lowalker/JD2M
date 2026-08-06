package org.jd2m.core;

import org.benf.cfr.reader.api.CfrDriver;
import org.benf.cfr.reader.util.getopt.OptionsImpl;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * JD2M 引擎 API：供外部项目（如 SoCscan）以库方式调用反编译能力。
 *
 * 与 CLI 层（Main/Decompiler）不同，本类：
 *  - 不输出日志（System.out 污染）
 *  - 不依赖静态线程池（可重复调用）
 *  - 返回内存字符串而非写入工程目录
 */
public class DecompileEngine {

    /**
     * 反编译单个 class 字节为 Java 源码文本。
     *
     * @param classBytes .class 文件内容
     * @return 反编译源码；失败时返回以 "[JD2M] 反编译失败:" 开头的说明
     */
    public static String decompileToSource(byte[] classBytes) {
        Path tmpDir = null;
        try {
            tmpDir = Files.createTempDirectory("jd2m-engine-");
            File classFile = tmpDir.resolve("Tmp.class").toFile();
            Files.write(classFile.toPath(), classBytes);

            Map<String, String> opts = new HashMap<>();
            opts.put("caseinsensitivefs", "true");
            opts.put("outputdir", tmpDir.toString());
            OptionsImpl options = new OptionsImpl(opts);
            new CfrDriver.Builder().withBuiltOptions(options).build()
                    .analyse(List.of(classFile.getAbsolutePath()));

            // CFR 按类内部名输出到子目录，递归查找生成的 .java
            List<File> javaFiles = new ArrayList<>();
            collectJavaFiles(tmpDir.toFile(), javaFiles);
            if (javaFiles.isEmpty()) {
                return "[JD2M] 反编译失败: 未生成源码（可能是不支持的字节码版本）";
            }
            return Files.readString(javaFiles.get(0).toPath());
        } catch (Exception e) {
            return "[JD2M] 反编译失败: " + e.getMessage();
        } finally {
            if (tmpDir != null) {
                deleteRecursively(tmpDir.toFile());
            }
        }
    }

    private static void collectJavaFiles(File dir, List<File> result) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                collectJavaFiles(f, result);
            } else if (f.getName().endsWith(".java")) {
                result.add(f);
            }
        }
    }

    private static void deleteRecursively(File file) {
        File[] files = file.listFiles();
        if (files != null) {
            for (File f : files) {
                deleteRecursively(f);
            }
        }
        file.delete();
    }

    private DecompileEngine() {
        // 纯静态工具类
    }

    @SuppressWarnings("unused")
    private static void checkIo(IOException e) throws IOException {
        throw e;
    }
}
