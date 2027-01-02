package io.github.hygienelabs.hygiene.validator;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class TestJars {

    private TestJars() {}

    // names with / like in a class file. without a source, the class doesn't say where it comes from
    static byte[] classFile(String name, String source) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0xCAFEBABE);
        out.writeInt(61);
        out.writeShort(7);
        text(out, name);
        type(out, 1);
        text(out, "java/lang/Object");
        type(out, 3);
        text(out, "SourceFile");
        text(out, source == null ? "" : source);
        // flags, name, parent, and no interfaces, fields and methods
        for (int value : new int[]{0x20, 2, 4, 0, 0, 0}) {
            out.writeShort(value);
        }
        out.writeShort(source == null ? 0 : 1);
        if (source != null) {
            out.writeShort(5);
            out.writeInt(2);
            out.writeShort(6);
        }
        return bytes.toByteArray();
    }

    private static void text(DataOutputStream out, String text) throws IOException {
        out.writeByte(1);
        out.writeUTF(text);
    }

    private static void type(DataOutputStream out, int name) throws IOException {
        out.writeByte(7);
        out.writeShort(name);
    }

    // pairs of a class, as package/Name, and the file it says it comes from
    static File classes(Path jar, String... classes) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (int i = 0; i < classes.length; i += 2) {
            entries.put(classes[i] + ".class", classFile(classes[i], classes[i + 1]));
        }
        return zip(jar, entries);
    }

    // pairs of a path and a text
    static File texts(Path jar, String... files) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (int i = 0; i < files.length; i += 2) {
            entries.put(files[i], files[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return zip(jar, entries);
    }

    static File zip(Path jar, Map<String, byte[]> entries) throws IOException {
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
            }
        }
        return jar.toFile();
    }
}
