package leasegate.bwgate;

import java.io.ByteArrayOutputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/// The one-time code of an item's authenticator key (RFC 6238), as Bitwarden stores it: a bare
/// base32 secret, an `otpauth://totp/...?secret=...&digits=&period=&algorithm=` URI, or
/// `steam://<secret>` (five characters from Steam's alphabet).
record Totp(byte[] key, int digits, int period, String algorithm, boolean steam) {

    static final String STEAM = "23456789BCDFGHJKMNPQRTVWXY";

    static Totp parse(String s) {
        var t = s.trim();
        if (t.toLowerCase(Locale.ROOT).startsWith("steam://")) return new Totp(base32(t.substring(8)), 5, 30, "HmacSHA1", true);
        if (!t.toLowerCase(Locale.ROOT).startsWith("otpauth://")) return new Totp(base32(t), 6, 30, "HmacSHA1", false);
        var q = t.indexOf('?');
        String secret = null;
        int digits = 6, period = 30;
        var alg = "HmacSHA1";
        for (var p : (q < 0 ? "" : t.substring(q + 1)).split("&")) {
            var eq = p.indexOf('=');
            if (eq < 0) continue;
            var v = URLDecoder.decode(p.substring(eq + 1), StandardCharsets.UTF_8);
            switch (p.substring(0, eq).toLowerCase(Locale.ROOT)) {
                case "secret" -> secret = v;
                case "digits" -> digits = Integer.parseInt(v);
                case "period" -> period = Integer.parseInt(v);
                case "algorithm" -> alg = switch (v.toUpperCase(Locale.ROOT)) { case "SHA256" -> "HmacSHA256"; case "SHA512" -> "HmacSHA512"; default -> "HmacSHA1"; };
                default -> {}
            }
        }
        if (secret == null) throw new IllegalArgumentException("the authenticator key has no secret");
        return new Totp(base32(secret), digits, period, alg, false);
    }

    String code(long epochSeconds) {
        try {
            var mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(key, algorithm));
            var h = mac.doFinal(ByteBuffer.allocate(8).putLong(epochSeconds / period).array());
            var o = h[h.length - 1] & 0xf;
            var bin = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8) | (h[o + 3] & 0xff);
            if (steam) {
                var out = new StringBuilder();
                for (var i = 0; i < digits; i++) { out.append(STEAM.charAt(bin % STEAM.length())); bin /= STEAM.length(); }
                return out.toString();
            }
            return String.format("%0" + digits + "d", bin % (int) Math.pow(10, digits));
        } catch (Exception e) { throw new IllegalStateException("cannot make the code: " + e.getMessage(), e); }
    }

    int secondsLeft(long epochSeconds) { return (int) (period - epochSeconds % period); }

    static byte[] base32(String s) {
        var clean = s.replaceAll("[\\s=-]", "").toUpperCase(Locale.ROOT);
        var out = new ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (var ch : clean.toCharArray()) {
            var v = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(ch);
            if (v < 0) throw new IllegalArgumentException("the authenticator key is not base32");
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) { out.write((buffer >> (bits - 8)) & 0xff); bits -= 8; }
        }
        return out.toByteArray();
    }
}
