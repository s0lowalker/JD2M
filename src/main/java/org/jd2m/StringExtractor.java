package org.jd2m;

import cn.hutool.core.io.FileUtil;
import org.objectweb.asm.*;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public class StringExtractor {

    private static final int MIN_LENGTH = 4;

    public static List<String> extractFromClass(File classFile, int minLength) throws IOException {
        byte[] bytes = FileUtil.readBytes(classFile);
        ClassReader cr = new ClassReader(bytes);
        StringCollector collector = new StringCollector(minLength);
        cr.accept(collector, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new ArrayList<>(collector.strings);
    }

    public static Map<String, List<String>> extractFromJar(File jarFile, int minLength) throws IOException {
        Map<String, List<String>> result = new LinkedHashMap<>();
        JarFile jar = new JarFile(jarFile);
        try {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;
                try (InputStream is = jar.getInputStream(entry)) {
                    ClassReader cr = new ClassReader(is);
                    StringCollector collector = new StringCollector(minLength);
                    cr.accept(collector, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    if (!collector.strings.isEmpty()) {
                        String className = entry.getName()
                                .replace('/', '.')
                                .replace(".class", "");
                        result.put(className, new ArrayList<>(collector.strings));
                    }
                } catch (Exception ignored) {
                }
            }
        } finally {
            jar.close();
        }
        return result;
    }

    public static Map<String, List<String>> extractFromDir(File dir, int minLength) throws IOException {
        Map<String, List<String>> result = new LinkedHashMap<>();
        collectAndExtract(dir, dir, result, minLength);
        return result;
    }

    private static void collectAndExtract(File root, File current,
                                           Map<String, List<String>> result, int minLength) {
        File[] files = current.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                collectAndExtract(root, f, result, minLength);
            } else if (f.getName().endsWith(".class")) {
                try {
                    List<String> strings = extractFromClass(f, minLength);
                    if (!strings.isEmpty()) {
                        String relPath = f.getAbsolutePath()
                                .substring(root.getAbsolutePath().length() + 1)
                                .replace(File.separator, ".")
                                .replace(".class", "");
                        result.put(relPath, strings);
                    }
                } catch (IOException ignored) {
                }
            }
        }
    }

    public static void extractFromInput(File input, int minLength) {
        try {
            long start = System.currentTimeMillis();
            System.out.println("[JD2M] Extracting strings from: " + input.getAbsolutePath());
            System.out.println("[JD2M] Minimum length: " + minLength);
            System.out.println();

            if (input.isFile() && input.getName().toLowerCase().endsWith(".class")) {
                List<String> strings = extractFromClass(input, minLength);
                System.out.println("--- " + input.getName() + " ---");
                for (String s : strings) {
                    System.out.println("  " + s);
                }
                System.out.println();
                System.out.println("Total: " + strings.size() + " string(s)");

            } else if (input.isFile() &&
                    (input.getName().toLowerCase().endsWith(".jar") ||
                     input.getName().toLowerCase().endsWith(".war"))) {
                Map<String, List<String>> result = extractFromJar(input, minLength);
                int total = printResults(result);
                System.out.println("Total: " + total + " string(s) in " + result.size() + " class(es)");

            } else if (input.isDirectory()) {
                Map<String, List<String>> result = extractFromDir(input, minLength);
                int total = printResults(result);
                System.out.println("Total: " + total + " string(s) in " + result.size() + " class(es)");

            } else {
                System.err.println("[JD2M] Unsupported input: " + input.getName());
                return;
            }

            long elapsed = System.currentTimeMillis() - start;
            System.out.println("[JD2M] Done in " + (elapsed / 1000) + "s");

        } catch (IOException e) {
            System.err.println("[JD2M] Error: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static int printResults(Map<String, List<String>> result) {
        int total = 0;
        for (Map.Entry<String, List<String>> entry : result.entrySet()) {
            System.out.println("--- " + entry.getKey() + " ---");
            for (String s : entry.getValue()) {
                System.out.println("  " + s);
            }
            total += entry.getValue().size();
        }
        System.out.println();
        return total;
    }

    private static class StringCollector extends ClassVisitor {
        final Set<String> strings = new LinkedHashSet<>();
        final int minLength;

        StringCollector(int minLength) {
            super(Opcodes.ASM9);
            this.minLength = minLength;
        }

        private void add(String s) {
            if (s != null && s.length() >= minLength) {
                strings.add(s);
            }
        }

        @Override
        public void visit(int version, int access, String name, String signature,
                          String superName, String[] interfaces) {
            add(name);
            add(superName);
            if (interfaces != null) {
                for (String iface : interfaces) add(iface);
            }
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor,
                                        String signature, Object value) {
            add(name);
            add(descriptor);
            if (value instanceof String) add((String) value);
            return super.visitField(access, name, descriptor, signature, value);
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor,
                                          String signature, String[] exceptions) {
            add(name);
            add(descriptor);
            if (exceptions != null) {
                for (String ex : exceptions) add(ex);
            }
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitLdcInsn(Object cst) {
                    if (cst instanceof String) add((String) cst);
                    super.visitLdcInsn(cst);
                }

                @Override
                public void visitInvokeDynamicInsn(String name, String descriptor,
                                                    Handle bootstrapMethodHandle,
                                                    Object... bootstrapMethodArguments) {
                    add(name);
                    for (Object arg : bootstrapMethodArguments) {
                        if (arg instanceof String) add((String) arg);
                        if (arg instanceof Handle) {
                            Handle h = (Handle) arg;
                            add(h.getName());
                            add(h.getDesc());
                            add(h.getOwner());
                        }
                    }
                    super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
                }
            };
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
            add(descriptor);
            return new AnnotationCollector();
        }

        @Override
        public AnnotationVisitor visitTypeAnnotation(int typeRef, TypePath typePath,
                                                      String descriptor, boolean visible) {
            add(descriptor);
            return new AnnotationCollector();
        }

        private class AnnotationCollector extends AnnotationVisitor {
            AnnotationCollector() {
                super(Opcodes.ASM9);
            }

            @Override
            public void visit(String name, Object value) {
                add(name);
                if (value instanceof String) add((String) value);
                super.visit(name, value);
            }

            @Override
            public void visitEnum(String name, String descriptor, String value) {
                add(name);
                add(descriptor);
                add(value);
                super.visitEnum(name, descriptor, value);
            }

            @Override
            public AnnotationVisitor visitAnnotation(String name, String descriptor) {
                add(name);
                add(descriptor);
                return new AnnotationCollector();
            }

            @Override
            public AnnotationVisitor visitArray(String name) {
                add(name);
                return new AnnotationCollector();
            }
        }
    }
}
