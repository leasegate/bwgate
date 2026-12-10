import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.TreeSet;
import java.util.regex.Pattern;

/// Tells native-image every native call the sources declare. A traced run only records the calls its
/// trial reached, so a screen no trial opened would fail in the native library.
///
///     java ci/ForeignScan.java <out.json> <source root>...
public class ForeignScan {

    static final Pattern START = Pattern.compile("FunctionDescriptor\\.(of|ofVoid)\\(");

    public static void main(String[] args) throws Exception {
        var down = new TreeSet<String>();
        var up = new TreeSet<String>();
        var skipped = new ArrayList<String>();
        for (int a = 1; a < args.length; a++) {
            try (var walk = Files.walk(Path.of(args[a]))) {
                for (var file : walk.filter(p -> p.toString().endsWith(".java") && !p.toString().replace('\\', '/').contains("/test/")).toList()) {
                    var text = Files.readString(file).replaceAll("(?m)//.*$", "");
                    var callbacks = text.contains("upcallStub");
                    var m = START.matcher(text);
                    while (m.find()) {
                        var types = types(text, m.end());
                        if (types == null) { skipped.add(file.getFileName() + ": " + text.substring(m.start(), Math.min(text.length(), m.start() + 80)).replace('\n', ' ')); continue; }
                        var isVoid = m.group(1).equals("ofVoid");
                        var ret = isVoid ? "void" : types.getFirst();
                        var params = isVoid ? types : types.subList(1, types.size());
                        var list = params.isEmpty() ? "" : "\"" + String.join("\",\"", params) + "\"";
                        var sig = "\"returnType\":\"" + ret + "\",\"parameterTypes\":[" + list + "]";
                        down.add("{" + sig + "}");
                        down.add("{" + sig + ",\"options\":{\"captureCallState\":true}}");
                        if (params.size() >= 3) down.add("{" + sig + ",\"options\":{\"firstVariadicArg\":2}}");
                        if (callbacks) up.add("{" + sig + "}");
                    }
                }
            }
        }
        // curl_easy_setopt, whose last layout is a variable in the source: a number or a pointer
        for (var last : new String[]{"jlong", "void*"}) down.add("{\"returnType\":\"jint\",\"parameterTypes\":[\"void*\",\"jint\",\"" + last + "\"],\"options\":{\"firstVariadicArg\":2}}");
        Files.createDirectories(Path.of(args[0]).toAbsolutePath().getParent());
        Files.writeString(Path.of(args[0]), "{\"foreign\":{\"downcalls\":[\n" + String.join(",\n", down) + "\n],\"upcalls\":[\n" + String.join(",\n", up) + "\n]}}\n");
        System.out.println("ForeignScan: " + down.size() + " downcall and " + up.size() + " upcall forms; " + skipped.size() + " not understood");
        skipped.forEach(s -> System.out.println("ForeignScan skipped " + s));
        if (down.isEmpty()) System.exit(1);
    }

    /// The layouts from `from` to the closing bracket, as metadata type names; null when one is not a plain layout.
    static ArrayList<String> types(String text, int from) {
        var out = new ArrayList<String>();
        var depth = 0;
        var word = new StringBuilder();
        for (int i = from; i < text.length(); i++) {
            var c = text.charAt(i);
            if (c == '(') depth++;
            if (c == ')' && depth-- == 0 || c == ',' && depth == 0) {
                var w = word.toString().strip();
                word.setLength(0);
                if (!w.isEmpty()) {
                    var t = type(w);
                    if (t == null) return null;
                    out.add(t);
                }
                if (c == ')') return out;
                continue;
            }
            word.append(c);
        }
        return null;
    }

    static String type(String layout) {
        var name = layout.replaceFirst("\\.with\\w+\\(.*$", "").replaceFirst("^(java\\.lang\\.foreign\\.)?ValueLayout\\.", "").strip();
        return switch (name) {
            case "ADDRESS" -> "void*";
            case "JAVA_INT" -> "jint";
            case "JAVA_LONG" -> "jlong";
            case "JAVA_SHORT" -> "jshort";
            case "JAVA_BYTE" -> "jbyte";
            case "JAVA_CHAR" -> "jchar";
            case "JAVA_BOOLEAN" -> "jboolean";
            case "JAVA_FLOAT" -> "jfloat";
            case "JAVA_DOUBLE" -> "jdouble";
            default -> null;
        };
    }
}
