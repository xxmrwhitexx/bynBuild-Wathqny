package com.local.auth;

import android.net.Uri;
import java.nio.ByteBuffer;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;

final class Otp {
    static byte[] base32(String s) {
        s = s.replaceAll("[\\s=-]", "").toUpperCase(Locale.ROOT);
        byte[] out = new byte[s.length() * 5 / 8];
        int buf = 0, bits = 0, n = 0;
        for (char c : s.toCharArray()) {
            int v = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);
            if (v < 0) throw new IllegalArgumentException("المفتاح ليس Base32 صالحًا");
            buf = (buf << 5) | v;
            bits += 5;
            if (bits >= 8) { bits -= 8; out[n++] = (byte) (buf >> bits); }
        }
        if (n == 0) throw new IllegalArgumentException("المفتاح قصير جدًا");
        return out;
    }

    static JSONObject account(String name, String user, String secret, int digits, int period, String algo) throws Exception {
        base32(secret);
        algo = algo.toUpperCase(Locale.ROOT);
        if (digits < 6 || digits > 8 || period < 1 || !algo.matches("SHA(1|256|512)"))
            throw new IllegalArgumentException("إعدادات الحساب غير مدعومة");
        return new JSONObject().put("name", name).put("user", user).put("secret", secret)
                .put("digits", digits).put("period", period).put("algo", algo);
    }

    static JSONObject parse(String text) throws Exception {
        Uri u = Uri.parse(text.trim());
        if (!"otpauth".equalsIgnoreCase(u.getScheme()) || !"totp".equalsIgnoreCase(u.getHost()))
            throw new IllegalArgumentException("ليس رابط otpauth://totp");
        String label = u.getPath() == null ? "" : u.getPath().replaceFirst("^/", "");
        int i = label.indexOf(':');
        String issuer = u.getQueryParameter("issuer");
        if (issuer == null) issuer = i < 0 ? label : label.substring(0, i);
        String secret = u.getQueryParameter("secret");
        if (secret == null) throw new IllegalArgumentException("الرابط بلا مفتاح سري");
        String d = u.getQueryParameter("digits"), p = u.getQueryParameter("period"), a = u.getQueryParameter("algorithm");
        return account(issuer, label.substring(i + 1).trim(), secret,
                d == null ? 6 : Integer.parseInt(d), p == null ? 30 : Integer.parseInt(p), a == null ? "SHA1" : a);
    }

    static String code(JSONObject a, long seconds) throws Exception {
        String alg = "Hmac" + a.getString("algo");
        Mac mac = Mac.getInstance(alg);
        mac.init(new SecretKeySpec(base32(a.getString("secret")), alg));
        byte[] h = mac.doFinal(ByteBuffer.allocate(8).putLong(seconds / a.getInt("period")).array());
        int o = h[h.length - 1] & 15, digits = a.getInt("digits");
        int v = ByteBuffer.wrap(h, o, 4).getInt() & 0x7fffffff;
        return String.format(Locale.US, "%0" + digits + "d", v % (int) Math.pow(10, digits));
    }
}
