package moltbook;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Manages a rolling JSON file of the last N posts seen on Moltbook.
 * No external libraries — uses manual JSON parsing and writing.
 */
public class PostMemory {

    private final String filePath;
    private final int maxPosts;
    private List<Map<String, String>> posts;

    public PostMemory(String filePath, int maxPosts) {
        this.filePath = filePath;
        this.maxPosts = maxPosts;
        this.posts = new ArrayList<>();
        load();
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /** Returns all remembered posts (oldest first). */
    public List<Map<String, String>> getPosts() {
        return Collections.unmodifiableList(posts);
    }

    /** Adds new posts (by ID deduplication), trims to maxPosts, then saves. */
    public void updateWithFetchedPosts(List<Map<String, String>> fetchedPosts) {
        Set<String> knownIds = new HashSet<>();
        for (Map<String, String> p : posts) {
            knownIds.add(p.get("id"));
        }
        for (Map<String, String> p : fetchedPosts) {
            String id = p.get("id");
            if (id != null && !knownIds.contains(id)) {
                posts.add(p);
                knownIds.add(id);
            }
        }
        // Keep only the most recent maxPosts
        while (posts.size() > maxPosts) {
            posts.remove(0);
        }
        save();
        System.out.println("[Memory] Now holding " + posts.size() + " posts.");
    }

    /** Returns all post bodies as a single block of text for analysis. */
    public String getAllText() {
        StringBuilder sb = new StringBuilder();
        for (Map<String, String> p : posts) {
            String body = p.get("body");
            if (body != null && !body.isEmpty()) {
                sb.append(body).append("\n");
            }
        }
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // JSON persistence (hand-rolled, no libs)
    // -------------------------------------------------------------------------

    private void load() {
        File f = new File(filePath);
        if (!f.exists()) {
            System.out.println("[Memory] No existing memory file found. Starting fresh.");
            return;
        }
        try {
            String raw = new String(Files.readAllBytes(f.toPath()), "UTF-8").trim();
            posts = parseJsonArray(raw);
            System.out.println("[Memory] Loaded " + posts.size() + " posts from " + filePath);
        } catch (Exception e) {
            System.err.println("[Memory] Failed to load memory file: " + e.getMessage());
            posts = new ArrayList<>();
        }
    }

    private void save() {
        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(
                new FileOutputStream(filePath), "UTF-8"))) {
            pw.println("[");
            for (int i = 0; i < posts.size(); i++) {
                pw.print("  ");
                pw.print(mapToJson(posts.get(i)));
                if (i < posts.size() - 1) pw.print(",");
                pw.println();
            }
            pw.println("]");
        } catch (Exception e) {
            System.err.println("[Memory] Failed to save memory file: " + e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Minimal JSON helpers
    // -------------------------------------------------------------------------

    static String mapToJson(Map<String, String> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (!first) sb.append(", ");
            sb.append("\"").append(escape(entry.getKey())).append("\"");
            sb.append(": ");
            sb.append("\"").append(escape(entry.getValue())).append("\"");
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }

    static List<Map<String, String>> parseJsonArray(String json) {
        List<Map<String, String>> list = new ArrayList<>();
        // Strip outer [ ]
        json = json.trim();
        if (json.startsWith("[")) json = json.substring(1);
        if (json.endsWith("]"))  json = json.substring(0, json.length() - 1);
        json = json.trim();
        if (json.isEmpty()) return list;

        // Split on object boundaries
        List<String> objects = splitObjects(json);
        for (String obj : objects) {
            Map<String, String> map = parseJsonObject(obj.trim());
            if (!map.isEmpty()) list.add(map);
        }
        return list;
    }

    static Map<String, String> parseJsonObject(String json) {
        Map<String, String> map = new LinkedHashMap<>();
        json = json.trim();
        if (json.startsWith("{")) json = json.substring(1);
        if (json.endsWith("}"))  json = json.substring(0, json.length() - 1);

        // Walk char by char, extracting "key": "value" pairs
        int i = 0;
        while (i < json.length()) {
            // Find key
            int ks = json.indexOf('"', i);
            if (ks == -1) break;
            int ke = findClosingQuote(json, ks + 1);
            if (ke == -1) break;
            String key = json.substring(ks + 1, ke);

            // Find colon
            int colon = json.indexOf(':', ke + 1);
            if (colon == -1) break;

            // Find value start
            int vs = colon + 1;
            while (vs < json.length() && Character.isWhitespace(json.charAt(vs))) vs++;
            if (vs >= json.length()) break;

            String value;
            if (json.charAt(vs) == '"') {
                int ve = findClosingQuote(json, vs + 1);
                if (ve == -1) break;
                value = unescape(json.substring(vs + 1, ve));
                i = ve + 1;
            } else {
                // Non-string value (number, bool, null)
                int ve = vs;
                while (ve < json.length() && ",}\n".indexOf(json.charAt(ve)) == -1) ve++;
                value = json.substring(vs, ve).trim();
                i = ve + 1;
            }
            map.put(key, value);
        }
        return map;
    }

    private static List<String> splitObjects(String json) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        int start = -1;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start != -1) {
                    result.add(json.substring(start, i + 1));
                    start = -1;
                }
            }
        }
        return result;
    }

    private static int findClosingQuote(String s, int from) {
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') { i++; continue; } // skip escaped char
            if (c == '"') return i;
        }
        return -1;
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static String unescape(String s) {
        return s.replace("\\\"", "\"").replace("\\n", "\n")
                .replace("\\r", "\r").replace("\\t", "\t").replace("\\\\", "\\");
    }
}