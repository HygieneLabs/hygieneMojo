package io.github.hygienelabs.hygiene.validator;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static io.github.hygienelabs.hygiene.validator.ClassConstants.u2;

/**
 * The classes in the jar of a library that its source jar doesn't have.
 *
 * @param classes how many classes the jar has
 * @param paths where the ones without source are in the jar
 */
record ClassesWithoutSource(int classes, SortedSet<String> paths) {

    private static final int MAGIC = 0xCAFEBABE;
    private static final int FIRST_VERSION = 45;
    private static final int MODULE = 0x8000;
    // no real class or source file is that large, but a small jar can unpack to gigabytes
    private static final int MAX_SIZE = 32 * 1024 * 1024;

    // the name is null when the class can't be read, and the source when it doesn't say its file
    private record Type(String path, String name, String source) {

        String packagePath() {
            return name.substring(0, name.lastIndexOf('/') + 1);
        }

        String simpleName() {
            return name.substring(name.lastIndexOf('/') + 1);
        }

        String outermost() {
            int nested = name.indexOf('$', name.lastIndexOf('/') + 2);
            return nested < 0 ? name : name.substring(0, nested);
        }
    }

    /** Sources is null for a library without a source jar. */
    static ClassesWithoutSource read(File jar, File sources) throws IOException {
        List<Type> types = types(jar);
        SortedSet<String> paths = new TreeSet<>();
        if (sources == null) {
            types.forEach(type -> paths.add(type.path()));
            return new ClassesWithoutSource(types.size(), paths);
        }
        try (ZipFile zip = new ZipFile(sources)) {
            Sources files = new Sources(zip, types);
            for (Type type : types) {
                if (!isWhereItBelongs(type) || !files.have(type)) paths.add(type.path());
            }
        }
        return new ClassesWithoutSource(types.size(), paths);
    }

    boolean isEverything() {
        return classes > 0 && paths.size() == classes;
    }

    // java only finds a class below its package, so one that is somewhere else or has another ending
    // gets loaded in a way that nobody expects
    private static boolean isWhereItBelongs(Type type) {
        return type.name() != null && ("/" + type.path()).endsWith("/" + type.name() + ".class");
    }

    private static List<Type> types(File jar) throws IOException {
        List<Type> types = new ArrayList<>();
        try (ZipFile zip = new ZipFile(jar)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] start = in.readNBytes(8);
                    if (!isClass(start)) continue;
                    byte[] rest = in.readNBytes(MAX_SIZE);
                    byte[] bytes = ByteBuffer.allocate(start.length + rest.length).put(start).put(rest).array();
                    Type type = type(entry.getName(), bytes);
                    if (type != null) types.add(type);
                }
            }
        }
        return types;
    }

    // the name of the file can be anything. programs for macOS start with the same four bytes
    private static boolean isClass(byte[] start) {
        if (start.length < 8) return false;
        ByteBuffer in = ByteBuffer.wrap(start);
        return in.getInt() == MAGIC && (in.getInt() & 0xffff) >= FIRST_VERSION;
    }

    // null for a module-info, which has no code
    private static Type type(String path, byte[] bytes) {
        try {
            ByteBuffer in = ByteBuffer.wrap(bytes).position(8);
            ClassConstants constants = new ClassConstants(in);
            if ((u2(in) & MODULE) != 0) return null;
            String name = constants.className(u2(in));
            skip(in, 2);
            skip(in, 2 * u2(in));
            // the fields, then the methods
            for (int kind = 0; kind < 2; kind++) {
                for (int count = u2(in); count > 0; count--) {
                    skip(in, 6);
                    sourceFile(in, constants);
                }
            }
            return new Type(path, name, sourceFile(in, constants));
        } catch (IllegalArgumentException | BufferUnderflowException | IndexOutOfBoundsException e) {
            return new Type(path, null, null);
        }
    }

    // reads over all attributes, and gives the one with the name of the file if it is among them
    private static String sourceFile(ByteBuffer in, ClassConstants constants) {
        String source = null;
        for (int count = u2(in); count > 0; count--) {
            String attribute = constants.utf8(u2(in));
            int length = in.getInt();
            if (attribute.equals("SourceFile")) source = constants.utf8(u2(in.duplicate()));
            skip(in, length);
        }
        return source;
    }

    private static void skip(ByteBuffer in, int length) {
        in.position(in.position() + length);
    }

    private static final class Sources {

        // lombok makes classes that the file doesn't declare, so its name counts as one
        private static final Pattern DECLARATION = Pattern.compile(
                "(?:\\b(?:class|interface|enum|record|import(?=\\s+lombok\\b))\\s+|@(?=lombok\\b))"
                        + "(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*)");
        private static final Pattern LOMBOK_CLASS = Pattern.compile("\\w+Builder(Impl)?|Fields");
        // in @JvmName("...") and in `...` a name can have other characters too
        private static final Pattern WORD = Pattern.compile("((?<=JvmName\\(\")[^\"]+|(?<=`)[^`\n]+"
                + "|\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*)");

        private final ZipFile zip;
        private final Map<String, List<ZipEntry>> files = new HashMap<>();
        private final Map<String, Set<String>> names = new HashMap<>();
        private final NavigableMap<String, Type> types = new TreeMap<>();

        Sources(ZipFile zip, List<Type> types) {
            this.zip = zip;
            for (ZipEntry entry : Collections.list(zip.entries())) {
                String file = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                files.computeIfAbsent(file, name -> new ArrayList<>()).add(entry);
            }
            types.stream().filter(type -> type.name() != null).forEach(type -> this.types.putIfAbsent(type.name(), type));
        }

        // a class can say any file, so the file has to name the class too
        boolean have(Type type) throws IOException {
            String source = type.source() != null ? type.source() : sourceOfOutermost(type);
            if (source == null) return isFacade(type) || haveAnyJava(type);
            if (source.endsWith(".java")) return haveJava(type, source);
            if (haveOther(type, source)) return true;
            // a copy of an inline function says the file that it comes from
            String outer = sourceOfOutermost(type);
            return outer != null && type.name().contains("$$inlined$") && haveOther(type, outer);
        }

        private String sourceOfOutermost(Type type) {
            Type outermost = types.get(type.outermost());
            return outermost == null ? null : outermost.source();
        }

        // kotlin can put several files into one class, which only calls the class of each file
        private boolean isFacade(Type type) {
            String part = types.higherKey(type.name() + "__");
            return part != null && part.startsWith(type.name() + "__");
        }

        // a library can be compiled without the names of the files
        private boolean haveAnyJava(Type type) throws IOException {
            if (haveJava(type, lastPart(type.outermost()) + ".java")) return true;
            for (String file : files.keySet()) {
                if (file.endsWith(".java") && haveJava(type, file)) return true;
            }
            return false;
        }

        private boolean haveJava(Type type, String source) throws IOException {
            String path = "/" + type.packagePath() + source;
            String file = source.substring(0, source.length() - ".java".length());
            String name = type.simpleName();
            if (name.startsWith(file + "$")) name = name.substring(file.length() + 1);
            for (ZipEntry entry : files.getOrDefault(source, List.of())) {
                if (("/" + entry.getName()).endsWith(path) && (name.equals(file) || declares(names(entry, DECLARATION), name))) {
                    return true;
                }
            }
            return false;
        }

        private static boolean declares(Set<String> declared, String name) {
            if (declared.contains(name)) return true;
            for (String part : name.split("\\$")) {
                // 1Local is a class inside of a method, and one without a name is only a number
                String type = part.replaceFirst("^\\d+", "");
                if (type.isEmpty() || declared.contains(type)) continue;
                if (!declared.contains("lombok") || !LOMBOK_CLASS.matcher(type).matches()) return false;
            }
            return true;
        }

        // kotlin, scala and groovy don't need a folder for each package
        private boolean haveOther(Type type, String source) throws IOException {
            String name = lastPart(type.outermost());
            String file = source.substring(0, Math.max(0, source.lastIndexOf('.')));
            // functions outside of a class are in a class with the name of the file
            String functions = (file.replaceAll("\\P{javaJavaIdentifierPart}", "_") + "Kt").toLowerCase(Locale.ROOT);
            String lowerCase = name.toLowerCase(Locale.ROOT);
            for (ZipEntry entry : files.getOrDefault(source, List.of())) {
                if (name.equals(file) || lowerCase.equals(functions) || lowerCase.endsWith("__" + functions)
                        || names(entry, WORD).contains(name)) return true;
            }
            return false;
        }

        private Set<String> names(ZipEntry entry, Pattern pattern) throws IOException {
            Set<String> found = names.get(entry.getName());
            if (found != null) return found;
            found = new HashSet<>();
            try (InputStream in = zip.getInputStream(entry)) {
                Matcher matcher = pattern.matcher(new String(in.readNBytes(MAX_SIZE), StandardCharsets.UTF_8));
                while (matcher.find()) {
                    found.add(matcher.group(1));
                }
            }
            names.put(entry.getName(), found);
            return found;
        }

        private static String lastPart(String name) {
            return name.substring(name.lastIndexOf('/') + 1);
        }
    }
}
