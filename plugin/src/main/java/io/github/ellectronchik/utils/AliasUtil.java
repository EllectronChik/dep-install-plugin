package io.github.ellectronchik.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

public final class AliasUtil {
    private AliasUtil() {}

    private static final Set<String> STOP_GROUP = Set.of(
            "com","org","net","io","edu","gov","co","dev","me","app","github","gitlab"
    );

    private static final Set<String> GENERIC = Set.of(
            "core","common","commons","util","utils","api","lib","runtime","client",
            "server","parent","bom","all","stdlib","impl","base"
    );

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern EDGE_DASHES = Pattern.compile("(^-+|-+$)");
    private static final int MAX_LEN = 50;

    public static String toAlias(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Invalid dependency structure. Should be group:artifact@version");
        }

        String[] parts = input.trim().split(":", -1);
        String group = parts.length >= 1 ? parts[0] : "";
        String artifact = parts.length >= 2 ? parts[1] : "";

        if (artifact.isBlank()) {
            int lastDot = group.lastIndexOf('.');
            if (lastDot >= 0 && lastDot < group.length() - 1) {
                artifact = group.substring(lastDot + 1);
            } else {
                artifact = group;
            }
        }

        List<String> groupParts = splitTokens(group);
        String lastMeaningful = lastMeaningfulGroupPart(groupParts);

        String base = sanitize(artifact);
        List<String> artTokens = splitTokens(artifact.toLowerCase(Locale.ROOT));

        if (!lastMeaningful.isEmpty() && !artTokens.isEmpty() && artTokens.getFirst().equals(lastMeaningful)) {
            if (base.startsWith(lastMeaningful + '-')) {
                base = base.substring(lastMeaningful.length() + 1);
            } else if (base.equals(lastMeaningful)) {
                base = "";
            }
        }

        if (base.isEmpty() || !Character.isLetter(base.charAt(0))) {
            base = (lastMeaningful.isEmpty() ? "lib" : lastMeaningful) + (base.isEmpty() ? "" : "-" + base);
        }

        if (base.length() > MAX_LEN) {
            String hash = shortHash(input, 6);
            int keep = Math.max(1, MAX_LEN - (hash.length() + 1));
            base = base.substring(0, keep).replaceAll("-+$", "") + "-" + hash;
        }

        return base;
    }

    private static @NotNull List<String> splitTokens(@NotNull String s) {
        String[] raw = s.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        List<String> out = new ArrayList<>(raw.length);
        for (String t : raw) if (!t.isBlank()) out.add(t);
        return out;
    }

    private static String lastMeaningfulGroupPart(@NotNull List<String> groupParts) {
        for (int i = groupParts.size() - 1; i >= 0; i--) {
            String p = groupParts.get(i);
            if (!STOP_GROUP.contains(p) && !GENERIC.contains(p)) {
                return p;
            }
        }

        for (int i = groupParts.size() - 1; i >= 0; i--) {
            String p = groupParts.get(i);
            if (!p.isBlank() && !STOP_GROUP.contains(p)) return p;
        }
        return groupParts.isEmpty() ? "" : groupParts.getLast();
    }

    private static String sanitize(@NotNull String s) {
        String lower = s.toLowerCase(Locale.ROOT);
        String only = NON_ALNUM.matcher(lower).replaceAll("-");
        return EDGE_DASHES.matcher(only.replaceAll("--+", "-")).replaceAll("");
    }

    private static String firstToken(String s) {
        int i = s.indexOf('-');
        return i < 0 ? s : s.substring(0, i);
    }

    private static String shortHash(String s, int hexLen) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b: digest) {
                sb.append(String.format("%02x", b));
                if (sb.length() > hexLen) break;
            }
            return sb.substring(0, hexLen);
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
