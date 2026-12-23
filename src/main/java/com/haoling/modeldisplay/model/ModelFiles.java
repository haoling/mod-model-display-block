package com.haoling.modeldisplay.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Finds and loads a model by name from the models folder. {@code name.3mf} wins over {@code name.obj}. */
public final class ModelFiles {
    private ModelFiles() { }

    /** Returns the model file for the name, or null if there is none. */
    public static Path find(Path dir, String name) {
        Path p3 = dir.resolve(name + ".3mf");
        if (Files.isRegularFile(p3)) return p3;
        Path obj = dir.resolve(name + ".obj");
        return Files.isRegularFile(obj) ? obj : null;
    }

    public static ObjModel load(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        ObjModel m = file.getFileName().toString().toLowerCase().endsWith(".3mf") ? ThreeMfModel.load(file) : ObjModel.load(file);
        m.sha256 = sha256(bytes);
        return m;
    }

    private static String sha256(byte[] data) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
