package leasegate.bwgate.nativeimage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;

import org.graalvm.nativeimage.hosted.Feature;
import org.graalvm.nativeimage.hosted.RuntimeReflection;

/// Registers every class of our own packages for reflection. A traced run only records what its trial
/// data used: a settings key it never set had no setter in the image, and the app died reading it.
public final class ReflectOwn implements Feature {

    static final String[] PACKAGES = {"leasegate/", "cdpai/"};

    @Override public void beforeAnalysis(BeforeAnalysisAccess access) {
        var count = 0;
        for (var path : access.getApplicationClassPath()) {
            try {
                if (Files.isDirectory(path)) {
                    try (var files = Files.walk(path)) {
                        for (var f : files.toList()) count += register(access, path.relativize(f).toString().replace('\\', '/'));
                    }
                } else if (path.toString().endsWith(".jar")) {
                    try (var jar = new JarFile(path.toFile())) {
                        for (var e : jar.stream().toList()) count += register(access, e.getName());
                    }
                }
            } catch (IOException e) { throw new IllegalStateException("cannot read " + path, e); }
        }
        if (count == 0) throw new IllegalStateException("no class of our own found on the class path");
        System.out.println("ReflectOwn: " + count + " classes registered for reflection");
    }

    static int register(BeforeAnalysisAccess access, String entry) {
        // the entry points jr calls cannot be looked up reflectively
        if (!entry.endsWith(".class") || entry.contains("/nativeimage/") || java.util.Arrays.stream(PACKAGES).noneMatch(entry::startsWith)) return 0;
        var type = access.findClassByName(entry.substring(0, entry.length() - ".class".length()).replace('/', '.'));
        if (type == null) return 0;
        try {
            RuntimeReflection.register(type);
            RuntimeReflection.register(type.getDeclaredConstructors());
            RuntimeReflection.register(type.getDeclaredMethods());
            RuntimeReflection.register(type.getDeclaredFields());
        } catch (LinkageError e) { return 0; }   // refers to a class that is not part of this app
        return 1;
    }
}
