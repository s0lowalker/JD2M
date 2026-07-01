package org.jd2m;

import cn.hutool.core.io.FileUtil;
import org.benf.cfr.reader.api.CfrDriver;
import org.benf.cfr.reader.util.getopt.OptionsImpl;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public class Decompiler {

    private static final String[] JAR_EXTENSIONS = {".jar", ".war", ".ear"};
    private static final String[] SKIP_PREFIXES = {"META-INF", "WEB-INF"};
    private static final String BOOT_INF = "BOOT-INF/";
    private static final String BOOT_INF_CLASSES = "BOOT-INF/classes/";

    private static final ExecutorService executor = new ThreadPoolExecutor(
            8, 8, 60, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),
            new ThreadPoolExecutor.CallerRunsPolicy());

    public static Result decompile(File input, File output, boolean mavenExport) throws IOException {
        if (!input.exists()) {
            throw new IllegalArgumentException("Input not found: " + input.getAbsolutePath());
        }

        long start = System.currentTimeMillis();
        System.out.println("[JD2M] Input : " + input.getAbsolutePath());
        System.out.println("[JD2M] Output: " + output.getAbsolutePath());

        Result result;
        if (input.isFile()) {
            result = decompileFile(input, output, mavenExport);
        } else {
            result = decompileDirectory(input, output, mavenExport);
        }

        convertUnicode(output);
        executor.shutdown();

        long elapsed = System.currentTimeMillis() - start;
        System.out.println("[JD2M] Done in " + (elapsed / 1000) + "s — " +
                result.success + " OK, " + result.failed + " failed");

        if (!result.failedClasses.isEmpty()) {
            System.out.println("[JD2M] Failed classes (" + result.failedClasses.size() + "):");
            for (String cls : result.failedClasses) {
                System.out.println("  FAIL: " + cls);
            }
        }
        return result;
    }

    private static Result decompileFile(File file, File output, boolean mavenExport) throws IOException {
        String name = file.getName().toLowerCase();

        if (name.endsWith(".class")) {
            String javaOutput = output.getAbsolutePath();
            if (mavenExport) {
                javaOutput = output.getAbsolutePath() + File.separator + "src" +
                        File.separator + "main" + File.separator + "java";
                generatePomForClassFile(file, output);
            }
            return decompileSingleClass(file.getAbsolutePath(), javaOutput);
        }

        for (String ext : JAR_EXTENSIONS) {
            if (name.endsWith(ext)) {
                String javaOutput = output.getAbsolutePath();
                if (mavenExport) {
                    javaOutput = output.getAbsolutePath() + File.separator + "src" +
                            File.separator + "main" + File.separator + "java";
                }

                Result result = decompileJarClassByClass(file, new File(javaOutput));

                if (mavenExport) {
                    extractMavenResources(file, output);
                }
                return result;
            }
        }

        throw new IllegalArgumentException("Unsupported file type: " + file.getName());
    }

    private static Result decompileDirectory(File dir, File output, boolean mavenExport) {
        List<String> classFiles = new ArrayList<>();
        collectClassFiles(dir, classFiles);

        if (classFiles.isEmpty()) {
            System.out.println("[JD2M] No .class files found.");
            return new Result(0, 0, Collections.emptyList());
        }

        System.out.println("[JD2M] Found " + classFiles.size() + " .class file(s), decompiling one by one...");
        String javaOutput = output.getAbsolutePath();
        if (mavenExport) {
            javaOutput = output.getAbsolutePath() + File.separator + "src" +
                    File.separator + "main" + File.separator + "java";
            generatePomForDir(dir, output);
        }
        return decompileClassList(classFiles, javaOutput);
    }

    private static void collectClassFiles(File dir, List<String> result) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                collectClassFiles(f, result);
            } else if (f.getName().endsWith(".class")) {
                result.add(f.getAbsolutePath());
            }
        }
    }

    private static Result decompileJarClassByClass(File jarFile, File outputDir) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("jd2m-");
            List<String> classPaths = new ArrayList<>();

            JarFile jar = new JarFile(jarFile);
            try {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;

                    File destFile = new File(tempDir.toFile(), entry.getName());
                    destFile.getParentFile().mkdirs();
                    try (InputStream is = jar.getInputStream(entry)) {
                        FileUtil.writeFromStream(is, destFile);
                    }
                    classPaths.add(destFile.getAbsolutePath());
                }
            } finally {
                jar.close();
            }

            System.out.println("[JD2M] Extracted " + classPaths.size() + " class(es), decompiling...");

            Result result = decompileClassList(classPaths, outputDir.getAbsolutePath());
            return result;

        } catch (IOException e) {
            return new Result(0, 0, Collections.singletonList("jar-extract: " + e.getMessage()));
        } finally {
            if (tempDir != null) {
                FileUtil.del(tempDir.toFile());
            }
        }
    }

    private static Result decompileClassList(List<String> classPaths, String outputPath) {
        int success = 0;
        int failed = 0;
        List<String> failedClasses = new ArrayList<>();
        AtomicInteger progress = new AtomicInteger(0);
        int total = classPaths.size();

        for (String classPath : classPaths) {
            try {
                doCfrDecompile(Collections.singletonList(classPath), outputPath);
                success++;
            } catch (Exception e) {
                failed++;
                String shortName = shortenPath(classPath);
                failedClasses.add(shortName);
                System.err.println("[JD2M] Decompile failed: " + shortName + " — " + e.getMessage());
            }

            int done = progress.incrementAndGet();
            if (total > 20 && done % (total / 10) == 0) {
                System.out.println("[JD2M] Progress: " + done + "/" + total);
            }
        }
        return new Result(success, failed, failedClasses);
    }

    private static Result decompileSingleClass(String classPath, String outputPath) {
        try {
            doCfrDecompile(Collections.singletonList(classPath), outputPath);
            return new Result(1, 0, Collections.emptyList());
        } catch (Exception e) {
            System.err.println("[JD2M] Decompile failed: " + shortenPath(classPath) + " — " + e.getMessage());
            return new Result(0, 1, Collections.singletonList(shortenPath(classPath)));
        }
    }

    private static void doCfrDecompile(List<String> sourcePaths, String outputPath) {
        Map<String, String> opts = new HashMap<>();
        opts.put("caseinsensitivefs", "true");
        opts.put("outputdir", outputPath);
        OptionsImpl options = new OptionsImpl(opts);
        CfrDriver driver = new CfrDriver.Builder().withBuiltOptions(options).build();
        driver.analyse(sourcePaths);
    }

    private static boolean isSpringBootJar(JarFile jar) {
        return jar.getEntry(BOOT_INF) != null;
    }

    private static void extractMavenResources(File jarFile, File outputDir) throws IOException {
        String base = outputDir.getAbsolutePath();
        String resourceDir = base + File.separator + "src" + File.separator + "main" + File.separator + "resources";
        boolean pomExtracted = false;

        JarFile jar = new JarFile(jarFile);
        try {
            boolean isBoot = isSpringBootJar(jar);
            if (isBoot) {
                System.out.println("[JD2M] Detected Spring Boot jar");
                String startClass = readManifestMainClass(jar, "Start-Class");
                if (startClass != null) {
                    System.out.println("[JD2M] Start-Class: " + startClass);
                }
            }

            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) continue;

                if (!pomExtracted && name.endsWith("pom.xml")) {
                    if (name.matches("META-INF/maven/.*/pom.xml") ||
                            (isBoot && name.matches(BOOT_INF_CLASSES + "META-INF/maven/.*/pom.xml"))) {
                        FileUtil.writeFromStream(jar.getInputStream(entry), base + File.separator + "pom.xml");
                        pomExtracted = true;
                        continue;
                    }
                }

                if (name.endsWith(".class")) continue;

                String resourceName = name;
                if (isBoot) {
                    if (name.startsWith(BOOT_INF_CLASSES)) {
                        resourceName = name.substring(BOOT_INF_CLASSES.length());
                    } else if (name.startsWith(BOOT_INF)) {
                        continue;
                    }
                }
                if (resourceName.isEmpty()) continue;

                boolean skip = false;
                for (String prefix : SKIP_PREFIXES) {
                    if (resourceName.startsWith(prefix)) { skip = true; break; }
                }
                if (skip) continue;

                File dest = new File(resourceDir + File.separator + resourceName);
                FileUtil.writeFromStream(jar.getInputStream(entry), dest);
            }
        } finally {
            jar.close();
        }

        if (!pomExtracted) {
            System.out.println("[JD2M] No pom.xml found, auto-generating...");
            generatePom(jarFile, outputDir);
        }
    }

    private static String readManifestMainClass(JarFile jar, String attrName) {
        try {
            java.util.jar.Manifest mf = jar.getManifest();
            if (mf != null) {
                return mf.getMainAttributes().getValue(attrName);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void generatePom(File jarFile, File outputDir) throws IOException {
        String groupId = "com.example";
        String artifactId = jarFile.getName();
        int dot = artifactId.lastIndexOf('.');
        if (dot > 0) artifactId = artifactId.substring(0, dot);

        JarFile jar = new JarFile(jarFile);
        try {
            boolean isBoot = isSpringBootJar(jar);
            Map<String, Integer> packageCount = new LinkedHashMap<>();
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".class")) continue;
                if (isBoot && !name.startsWith(BOOT_INF_CLASSES)) continue;
                int lastSlash = name.lastIndexOf('/');
                if (lastSlash <= 0) continue;
                String pkg = name.substring(0, lastSlash);
                if (isBoot && pkg.startsWith(BOOT_INF_CLASSES)) {
                    pkg = pkg.substring(BOOT_INF_CLASSES.length());
                }
                pkg = pkg.replace('/', '.');
                if (pkg.isEmpty()) continue;
                packageCount.put(pkg, packageCount.getOrDefault(pkg, 0) + 1);
            }
            if (!packageCount.isEmpty()) {
                String bestPkg = packageCount.entrySet().stream()
                        .max(Map.Entry.comparingByValue()).get().getKey();
                int firstDot = bestPkg.indexOf('.');
                groupId = firstDot > 0 ? bestPkg.substring(0, firstDot) : bestPkg;
            }
        } finally {
            jar.close();
        }

        writePomXml(outputDir, groupId, artifactId, "1.0-SNAPSHOT");
    }

    private static void generatePomForClassFile(File classFile, File outputDir) {
        String groupId = "com.example";
        String pkg = getClassPackage(classFile);
        if (!pkg.isEmpty()) {
            int firstDot = pkg.indexOf('.');
            groupId = firstDot > 0 ? pkg.substring(0, firstDot) : pkg;
        }
        String artifactId = classFile.getName().replace(".class", "");
        writePomXml(outputDir, groupId, artifactId, "1.0-SNAPSHOT");
    }

    private static void generatePomForDir(File dir, File outputDir) {
        String groupId = "com.example";
        String artifactId = dir.getName();

        List<String> classFiles = new ArrayList<>();
        collectClassFiles(dir, classFiles);
        if (!classFiles.isEmpty()) {
            String firstClass = classFiles.get(0);
            String pkg = getClassPackage(new File(firstClass));
            if (!pkg.isEmpty()) {
                int firstDot = pkg.indexOf('.');
                groupId = firstDot > 0 ? pkg.substring(0, firstDot) : pkg;
            }
        }
        writePomXml(outputDir, groupId, artifactId, "1.0-SNAPSHOT");
    }

    private static String getClassPackage(File classFile) {
        try {
            byte[] bytes = FileUtil.readBytes(classFile);
            ClassReader cr = new ClassReader(bytes);
            final String[] pkg = {""};
            cr.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name,
                                  String signature, String superName, String[] interfaces) {
                    int lastSlash = name.lastIndexOf('/');
                    if (lastSlash > 0) {
                        pkg[0] = name.substring(0, lastSlash).replace('/', '.');
                    }
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return pkg[0];
        } catch (Exception e) {
            return "";
        }
    }

    private static void writePomXml(File outputDir, String groupId, String artifactId, String version) {
        String pom = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"\n" +
                "         xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n" +
                "         xsi:schemaLocation=\"http://maven.apache.org/POM/4.0.0 " +
                "http://maven.apache.org/xsd/maven-4.0.0.xsd\">\n" +
                "    <modelVersion>4.0.0</modelVersion>\n" +
                "\n" +
                "    <groupId>" + groupId + "</groupId>\n" +
                "    <artifactId>" + artifactId + "</artifactId>\n" +
                "    <version>" + version + "</version>\n" +
                "\n" +
                "    <properties>\n" +
                "        <maven.compiler.source>8</maven.compiler.source>\n" +
                "        <maven.compiler.target>8</maven.compiler.target>\n" +
                "        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>\n" +
                "    </properties>\n" +
                "</project>\n";
        FileUtil.writeString(pom, new File(outputDir, "pom.xml"), "UTF-8");
        System.out.println("[JD2M] Generated pom.xml (groupId=" + groupId +
                ", artifactId=" + artifactId + ")");
    }

    private static void convertUnicode(File dir) {
        List<Future<?>> futures = new ArrayList<>();
        collectUnicodeTasks(dir, futures);
        for (Future<?> f : futures) {
            try {
                f.get();
            } catch (Exception ignored) {
            }
        }
        if (!futures.isEmpty()) {
            System.out.println("[JD2M] Unicode -> CN: " + futures.size() + " file(s)");
        }
    }

    private static void collectUnicodeTasks(File dir, List<Future<?>> futures) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                collectUnicodeTasks(f, futures);
            } else if (f.getName().endsWith(".java")) {
                futures.add(executor.submit(() -> {
                    try {
                        Unicode2CN.toCN(f);
                    } catch (Exception ignored) {
                    }
                }));
            }
        }
    }

    private static String shortenPath(String path) {
        int idx = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        if (idx >= 0 && idx < path.length() - 1) {
            path = path.substring(idx + 1);
        }
        if (path.length() > 80) {
            path = "..." + path.substring(path.length() - 77);
        }
        return path;
    }

    public static class Result {
        public final int success;
        public final int failed;
        public final List<String> failedClasses;

        Result(int success, int failed, List<String> failedClasses) {
            this.success = success;
            this.failed = failed;
            this.failedClasses = failedClasses;
        }
    }
}
