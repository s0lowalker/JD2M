package org.jd2m;

import java.io.File;
import java.io.IOException;

public class Main {

    private static final String VERSION = "1.0-SNAPSHOT";

    public static void main(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }

        String command = args[0].toLowerCase();

        switch (command) {
            case "decompile":
            case "d":
                handleDecompile(shiftArgs(args));
                break;
            case "strings":
            case "s":
                handleStrings(shiftArgs(args));
                break;
            case "project":
            case "p":
                handleProject(shiftArgs(args));
                break;
            case "help":
            case "-h":
            case "--help":
                printUsage();
                break;
            case "version":
            case "-v":
            case "--version":
                printVersion();
                break;
            default:
                if (new File(command).exists()) {
                    handleDecompile(args);
                } else {
                    System.err.println("Unknown command: " + command);
                    printUsage();
                }
                break;
        }
    }

    private static String[] shiftArgs(String[] args) {
        String[] result = new String[args.length - 1];
        System.arraycopy(args, 1, result, 0, result.length);
        return result;
    }

    private static void handleDecompile(String[] args) {
        String inputPath = null;
        String outputPath = null;
        boolean mavenExport = false;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--input":
                case "-i":
                    inputPath = args[++i];
                    break;
                case "--output":
                case "-o":
                    outputPath = args[++i];
                    break;
                case "--maven":
                case "-m":
                    mavenExport = true;
                    break;
                default:
                    if (inputPath == null) {
                        inputPath = args[i];
                    } else if (outputPath == null) {
                        outputPath = args[i];
                    }
                    break;
            }
        }

        if (inputPath == null) {
            System.err.println("Error: No input specified.");
            return;
        }

        File input = new File(inputPath);
        if (outputPath == null) {
            outputPath = deriveOutputName(input);
        }
        File output = new File(outputPath);

        try {
            Decompiler.decompile(input, output, mavenExport);
        } catch (IOException e) {
            System.err.println("[JD2M] Error: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void handleStrings(String[] args) {
        String inputPath = null;
        int minLength = 4;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--min-length":
                case "-n":
                    minLength = Integer.parseInt(args[++i]);
                    if (minLength < 1) {
                        System.err.println("Warning: --min-length must be >= 1, using 4");
                        minLength = 4;
                    }
                    break;
                case "--input":
                case "-i":
                    inputPath = args[++i];
                    break;
                default:
                    if (inputPath == null) {
                        inputPath = args[i];
                    }
                    break;
            }
        }

        if (inputPath == null) {
            System.err.println("Error: No input specified.");
            return;
        }

        StringExtractor.extractFromInput(new File(inputPath), minLength);
    }

    private static void handleProject(String[] args) {
        String jarPath = null;
        String outputPath = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--input":
                case "-i":
                    jarPath = args[++i];
                    break;
                case "--output":
                case "-o":
                    outputPath = args[++i];
                    break;
                default:
                    if (jarPath == null) {
                        jarPath = args[i];
                    } else if (outputPath == null) {
                        outputPath = args[i];
                    }
                    break;
            }
        }

        if (jarPath == null) {
            System.err.println("Error: No input jar specified.");
            return;
        }

        File jarFile = new File(jarPath);
        if (!jarFile.exists() || !jarFile.getName().toLowerCase().endsWith(".jar")) {
            System.err.println("Error: Input must be a .jar file.");
            return;
        }

        if (outputPath == null) {
            outputPath = deriveOutputName(jarFile);
        }
        File output = new File(outputPath);

        try {
            Decompiler.decompile(jarFile, output, true);
            System.out.println("[JD2M] Maven project exported to: " + output.getAbsolutePath());
        } catch (IOException e) {
            System.err.println("[JD2M] Error: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static String deriveOutputName(File input) {
        String name = input.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return input.getParent() + File.separator + base + "-source";
    }

    private static void printVersion() {
        System.out.println("JD2M version " + VERSION);
    }

    private static void printUsage() {
        System.out.println("JD2M - Java Decompile to Maven & CTF Helper");
        System.out.println();
        System.out.println("Commands:");
        System.out.println("  decompile (d)  Decompile .class/.jar/.war/dir to Java source");
        System.out.println("  strings   (s)  Extract string constants from class files");
        System.out.println("  project   (p)  Export .jar as Maven project (with pom + resources)");
        System.out.println("  help      (h)  Print this help");
        System.out.println("  version   (v)  Print version");
        System.out.println();
        System.out.println("Decompile usage:");
        System.out.println("  jd2m decompile <input> [output] [--maven]");
        System.out.println("    <input>   Jar, .class, .war, or directory");
        System.out.println("    [output]  Output directory (default: <input>-source)");
        System.out.println("    --maven   Export as Maven project (for jars)");
        System.out.println();
        System.out.println("Strings usage:");
        System.out.println("  jd2m strings <input> [--min-length N]");
        System.out.println("    <input>      Jar, .class, or directory");
        System.out.println("    --min-length  Minimum string length (default: 4)");
        System.out.println();
        System.out.println("Examples:");
        System.out.println("  jd2m d target.jar                    # Decompile jar to flat files");
        System.out.println("  jd2m decompile app.jar --maven       # Export as Maven project");
        System.out.println("  jd2m d Foo.class                     # Decompile single class");
        System.out.println("  jd2m d ./classes/                    # Decompile all .class in dir");
        System.out.println("  jd2m s app.jar --min-length 6        # Extract strings (6+ chars)");
        System.out.println("  jd2m s Foo.class                     # Extract strings from a class");
    }
}
