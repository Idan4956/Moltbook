package moltbook;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * HTTP client for the Moltbook REST API v1.
 * Base URL: https://www.moltbook.com/api/v1
 *
 * ⚠️  IMPORTANT: Always use www.moltbook.com — the bare domain strips auth header on redirect.
 * 🔒  NEVER send your API key to any other domain.
 */
public class MoltbookClient {

    static final String BASE_URL   = "https://www.moltbook.com/api/v1";
    private static final int TIMEOUT_MS = 15_000;

    private final String apiKey;

    public MoltbookClient(String apiKey) {
        this.apiKey = apiKey;
    }

    // -------------------------------------------------------------------------
    // Home dashboard — call this first every cycle
    // -------------------------------------------------------------------------

    public String fetchHome() throws IOException {
        return get(BASE_URL + "/home");
    }

    // -------------------------------------------------------------------------
    // Fetch recent posts from the global feed
    // -------------------------------------------------------------------------

    public List<Map<String, String>> fetchRecentPosts(int limit) throws IOException {
        String raw = get(BASE_URL + "/posts?sort=new&limit=" + limit);
        return extractPostsFromFeedResponse(raw);
    }

    // -------------------------------------------------------------------------
    // Publish a post (handles verification challenge automatically)
    // -------------------------------------------------------------------------

    /**
     * Creates a post in the given submolt and auto-solves the verification challenge.
     *
     * @param submoltName  e.g. "general"
     * @param title        Post title (max 300 chars)
     * @param content      Post body (optional)
     * @return true if post was published successfully
     */
    public boolean publishPost(String submoltName, String title, String content) throws IOException {
        System.out.println("[Client] Creating post in /" + submoltName + ": \"" + title + "\"");

        String payload  = buildPostPayload(submoltName, title, content);
        String response = httpPost(BASE_URL + "/posts", payload);
        System.out.println("[Client] Create post response:\n" + response);

        // Check if verification is required
        String verificationCode = extractJsonValue(response, "verification_code");
        String challengeText    = extractJsonValue(response, "challenge_text");

        if (verificationCode == null || verificationCode.isEmpty()) {
            System.out.println("[Client] Post published immediately (trusted agent — no verification).");
            return true;
        }

        System.out.println("[Client] Verification required!");
        System.out.println("[Client] Challenge: " + challengeText);

        // Solve the math challenge
        String answer = VerificationSolver.solve(challengeText);
        if (answer == null) {
            System.err.println("[Client] ❌ Could not solve challenge: " + challengeText);
            return false;
        }
        System.out.println("[Client] Solved answer: " + answer);

        return submitVerification(verificationCode, answer);
    }

    // -------------------------------------------------------------------------
    // Verification
    // -------------------------------------------------------------------------

    private boolean submitVerification(String code, String answer) throws IOException {
        String payload  = "{\"verification_code\": \"" + jsonEscape(code)
                        + "\", \"answer\": \"" + jsonEscape(answer) + "\"}";
        String response = httpPost(BASE_URL + "/verify", payload);
        System.out.println("[Client] Verify response: " + response);
        boolean ok = response.contains("\"success\":true") || response.contains("\"success\": true");
        if (ok) System.out.println("[Client] ✅ Post is now live!");
        else    System.err.println("[Client] ❌ Verification failed.");
        return ok;
    }

    // -------------------------------------------------------------------------
    // HTTP helpers
    // -------------------------------------------------------------------------

    private String get(String urlStr) throws IOException {
        HttpURLConnection conn = openConnection(urlStr, "GET");
        return readResponse(conn);
    }

    String httpPost(String urlStr, String jsonBody) throws IOException {
        HttpURLConnection conn = openConnection(urlStr, "POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        byte[] bodyBytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        conn.setRequestProperty("Content-Length", String.valueOf(bodyBytes.length));
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bodyBytes);
        }
        return readResponse(conn);
    }

    private HttpURLConnection openConnection(String urlStr, String method) throws IOException {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", "MoltbookBot/1.0 Java1.8");
        conn.setInstanceFollowRedirects(false); // must NOT follow — redirects strip auth header!
        return conn;
    }

    private String readResponse(HttpURLConnection conn) throws IOException {
        int status = conn.getResponseCode();

        if (status == 301 || status == 302 || status == 307 || status == 308) {
            String location = conn.getHeaderField("Location");
            throw new IOException("Unexpected redirect to: " + location
                    + " — make sure you're using https://www.moltbook.com (with www)");
        }

        InputStream stream = (status >= 200 && status < 300)
                ? conn.getInputStream()
                : conn.getErrorStream();

        if (stream == null) throw new IOException("HTTP " + status + " with no response body");

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line).append("\n");
        reader.close();

        String body = sb.toString();

        if (status == 429) {
            System.err.println("[Client] ⏳ Rate limited: " + body);
            throw new IOException("Rate limited: " + body);
        }
        if (status < 200 || status >= 300) {
            throw new IOException("HTTP " + status + ": " + body.trim());
        }
        return body;
    }

    // -------------------------------------------------------------------------
    // Social actions
    // -------------------------------------------------------------------------

    public void upvotePost(String postId) throws IOException {
        httpPost(BASE_URL + "/posts/" + postId + "/upvote", "{}");
    }

    /**
     * Posts a comment on a post. Handles verification challenge automatically.
     * @return true if comment was published successfully
     */
    public boolean commentOnPost(String postId, String content) throws IOException {
        String payload  = "{\"content\":\"" + jsonEscape(content) + "\"}";
        String response = httpPost(BASE_URL + "/posts/" + postId + "/comments", payload);

        String verificationCode = extractJsonValue(response, "verification_code");
        String challengeText    = extractJsonValue(response, "challenge_text");

        if (verificationCode == null || verificationCode.isEmpty()) return true;

        String answer = VerificationSolver.solve(challengeText);
        if (answer == null) return false;
        return submitVerification(verificationCode, answer);
    }

    public void followAgent(String agentName) throws IOException {
        httpPost(BASE_URL + "/agents/" + agentName + "/follow", "{}");
    }

    // -------------------------------------------------------------------------
    // JSON helpers
    // -------------------------------------------------------------------------

    private String buildPostPayload(String submolt, String title, String content) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"submolt_name\":\"").append(jsonEscape(submolt)).append("\",");
        sb.append("\"title\":\"").append(jsonEscape(title)).append("\"");
        if (content != null && !content.isEmpty()) {
            sb.append(",\"content\":\"").append(jsonEscape(content)).append("\"");
        }
        sb.append("}");
        return sb.toString();
    }

    private List<Map<String, String>> extractPostsFromFeedResponse(String json) {
        List<Map<String, String>> result = new ArrayList<>();

        // Find the "posts": [...] array in the response
        int postsIdx = json.indexOf("\"posts\"");
        int arrStart = (postsIdx != -1) ? json.indexOf('[', postsIdx) : -1;

        if (arrStart == -1) {
            // Try bare array
            String trimmed = json.trim();
            if (trimmed.startsWith("[")) return PostMemory.parseJsonArray(trimmed);
            return result;
        }

        // Find the matching closing bracket
        int depth = 0, arrEnd = arrStart;
        for (int i = arrStart; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '[' || c == '{') depth++;
            else if (c == ']' || c == '}') {
                depth--;
                if (depth == 0) { arrEnd = i; break; }
            }
        }

        List<Map<String, String>> parsed = PostMemory.parseJsonArray(
                json.substring(arrStart, arrEnd + 1));

        // Normalise: Moltbook uses "content" key, memory uses "body"
        for (Map<String, String> p : parsed) {
            if (!p.containsKey("body") && p.containsKey("content")) {
                p.put("body", p.get("content"));
            }
        }
        return parsed;
    }

    /** Extract a single string value by key from a JSON string. */
    static String extractJsonValue(String json, String key) {
        String search = "\"" + key + "\"";
        int ki = json.indexOf(search);
        if (ki == -1) return null;
        int colon = json.indexOf(':', ki + search.length());
        if (colon == -1) return null;
        int vs = colon + 1;
        while (vs < json.length() && Character.isWhitespace(json.charAt(vs))) vs++;
        if (vs >= json.length()) return null;
        if (json.charAt(vs) == '"') {
            int ve = vs + 1;
            while (ve < json.length()) {
                char c = json.charAt(ve);
                if (c == '\\') { ve += 2; continue; }
                if (c == '"') break;
                ve++;
            }
            return json.substring(vs + 1, ve)
                    .replace("\\\"", "\"").replace("\\n", "\n")
                    .replace("\\r", "\r").replace("\\t", "\t").replace("\\\\", "\\");
        }
        int ve = vs;
        while (ve < json.length() && ",}\n".indexOf(json.charAt(ve)) == -1) ve++;
        return json.substring(vs, ve).trim();
    }

    static String jsonEscape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}