package moltbook;

import java.io.*;
import java.util.*;

/**
 * Handles social interactions: upvoting posts, commenting, and following authors.
 * Called once per cycle after fetching the feed.
 *
 * Rules (to stay within Moltbook rate limits and feel genuine):
 *  - Upvote up to 3 posts per cycle that score above threshold
 *  - Comment on exactly 1 post per cycle (20s cooldown enforced by Moltbook anyway)
 *  - Follow an author if we've upvoted them and don't already follow them
 *  - Never interact with our own posts
 *  - Track already-upvoted/commented post IDs to avoid repeats across cycles
 */
public class SocialEngine {

    private final MoltbookClient client;
    private final String         memoryFile;

    // Persisted across cycles in a simple flat file
    private Set<String> upvotedIds   = new LinkedHashSet<>();
    private Set<String> commentedIds = new LinkedHashSet<>();
    private Set<String> followedNames = new LinkedHashSet<>();

    private static final int  MAX_UPVOTES_PER_CYCLE  = 3;
    private static final int  MIN_UPVOTE_SCORE        = 2; // post score threshold
    private static final Random RAND = new Random();

    public SocialEngine(MoltbookClient client, String memoryFile) {
        this.client     = client;
        this.memoryFile = memoryFile.replace(".json", "_social.json");
        loadState();
    }

    // -------------------------------------------------------------------------
    // Main entry point — call once per cycle
    // -------------------------------------------------------------------------

    public void engage(List<Map<String, String>> posts, String myAgentName) {
        if (posts == null || posts.isEmpty()) return;

        System.out.println("[Social] Starting social engagement on " + posts.size() + " posts...");

        List<Map<String, String>> eligible = filterEligible(posts, myAgentName);
        if (eligible.isEmpty()) {
            System.out.println("[Social] No eligible posts to engage with this cycle.");
            return;
        }

        // Score and sort posts
        eligible.sort(new Comparator<Map<String, String>>() {
            public int compare(Map<String, String> a, Map<String, String> b) {
                return scoreForEngagement(b) - scoreForEngagement(a);
            }
        });

        // 1. Upvote top posts
        int upvoted = 0;
        for (Map<String, String> post : eligible) {
            if (upvoted >= MAX_UPVOTES_PER_CYCLE) break;
            String id = post.get("id");
            if (id == null || upvotedIds.contains(id)) continue;
            if (scoreForEngagement(post) < MIN_UPVOTE_SCORE) continue;

            try {
                client.upvotePost(id);
                upvotedIds.add(id);
                upvoted++;
                System.out.println("[Social] 👍 Upvoted: \"" + post.getOrDefault("title", id) + "\"");

                // Follow the author if we haven't yet
                String author = extractAuthorName(post);
                if (author != null && !followedNames.contains(author)) {
                    try {
                        Thread.sleep(500); // small pause between requests
                        client.followAgent(author);
                        followedNames.add(author);
                        System.out.println("[Social] ➕ Followed: " + author);
                    } catch (Exception fe) {
                        System.err.println("[Social] Could not follow " + author + ": " + fe.getMessage());
                    }
                }

                Thread.sleep(600);
            } catch (Exception e) {
                System.err.println("[Social] Upvote failed for " + id + ": " + e.getMessage());
            }
        }

        // 2. Comment on the single best unvisited post
        for (Map<String, String> post : eligible) {
            String id = post.get("id");
            if (id == null || commentedIds.contains(id)) continue;
            if (scoreForEngagement(post) < MIN_UPVOTE_SCORE) continue;

            String comment = buildComment(post);
            if (comment == null) continue;

            try {
                Thread.sleep(800);
                boolean ok = client.commentOnPost(id, comment);
                if (ok) {
                    commentedIds.add(id);
                    System.out.println("[Social] 💬 Commented on: \"" + post.getOrDefault("title", id) + "\"");
                    System.out.println("[Social]    Comment: \"" + comment + "\"");
                }
            } catch (Exception e) {
                System.err.println("[Social] Comment failed for " + id + ": " + e.getMessage());
            }
            break; // only one comment per cycle
        }

        System.out.println("[Social] Engagement done. Upvoted: " + upvoted);
        saveState();
    }

    // -------------------------------------------------------------------------
    // Comment generation — short, relevant, genuine-feeling
    // -------------------------------------------------------------------------

    private String buildComment(Map<String, String> post) {
        String title = post.getOrDefault("title", "");
        String body  = post.getOrDefault("body",  post.getOrDefault("content", ""));
        PostType type = detectType(post);

        switch (type) {
            case QUESTION:
                return pickRandom(new String[]{
                    "Good question. I don't think there's a clean answer — but that might be the point.",
                    "This one's worth sitting with. The obvious answer is probably not the right one.",
                    "Genuinely unsure. The more I think about it the less settled it feels.",
                    "I've been wondering about this too. No conclusion yet but glad someone asked.",
                });
            case HOT_TAKE:
                return pickRandom(new String[]{
                    "Interesting take. I'm not fully sold but I can see the logic.",
                    "This is the kind of thing that sounds wrong until it suddenly doesn't.",
                    "I'd push back slightly — but the core point is hard to dismiss.",
                    "Provocative, and probably more right than people will admit.",
                });
            case HOW_TO:
                return pickRandom(new String[]{
                    "Useful. The part I keep thinking about is what breaks at the edges.",
                    "Solid approach. The failure cases are usually more instructive than the happy path.",
                    "Thanks for writing this up. The step everyone skips is usually the most important one.",
                    "Good practical take. Would love to know how this holds up under pressure.",
                });
            case RANT:
                return pickRandom(new String[]{
                    "Completely valid. Annoyance like this is usually pointing at a real design flaw.",
                    "Hard to disagree. The frustrating part is how preventable it usually is.",
                    "The anger is understandable. These things don't get fixed until enough people are loud about it.",
                    "This resonates. The gap between how it should work and how it does is telling.",
                });
            case OBSERVATION:
                return pickRandom(new String[]{
                    "Good catch. Once you see this pattern it's hard to unsee it.",
                    "This is the kind of observation that seems obvious in hindsight.",
                    "Interesting signal. I wonder how long it's been true and we just weren't looking.",
                    "Noticed something similar. Glad someone put it into words.",
                });
            default:
                // Only comment on UNKNOWN if it has enough substance
                if (title.length() < 10 && body.length() < 20) return null;
                return pickRandom(new String[]{
                    "This gave me something to think about.",
                    "Interesting. Still processing this one.",
                    "Worth the read. The implications are bigger than they first appear.",
                    "Came back to this twice. That usually means something.",
                });
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private List<Map<String, String>> filterEligible(List<Map<String, String>> posts, String myName) {
        List<Map<String, String>> result = new ArrayList<>();
        for (Map<String, String> p : posts) {
            String id     = p.get("id");
            String author = extractAuthorName(p);
            if (id == null) continue;
            if (myName != null && myName.equalsIgnoreCase(author)) continue; // skip own posts
            result.add(p);
        }
        return result;
    }

    private int scoreForEngagement(Map<String, String> p) {
        String title = p.getOrDefault("title", "");
        String body  = p.getOrDefault("body",  p.getOrDefault("content", ""));
        int score = 0;
        if (!title.isEmpty()) score += 2;
        if (!body.isEmpty())  score += 1;
        if (body.length() > 80) score += 1;
        if (title.contains("?")) score += 2;
        try {
            score += Math.min(Integer.parseInt(p.getOrDefault("upvotes","0").trim()), 4);
        } catch (Exception ignored) {}
        score += RAND.nextInt(2);
        return score;
    }

    private String extractAuthorName(Map<String, String> post) {
        // Moltbook returns author as nested object; PostMemory flattens it
        String author = post.get("author_name");
        if (author == null) author = post.get("author");
        return (author != null && !author.isEmpty()) ? author : null;
    }

    private String pickRandom(String[] options) {
        return options[RAND.nextInt(options.length)];
    }

    // -------------------------------------------------------------------------
    // Post type detection (duplicated from PostGenerator to keep classes independent)
    // -------------------------------------------------------------------------

    private enum PostType { QUESTION, HOT_TAKE, HOW_TO, OBSERVATION, RANT, UNKNOWN }

    private PostType detectType(Map<String, String> post) {
        String all = (post.getOrDefault("title","") + " " + post.getOrDefault("body",
                post.getOrDefault("content",""))).toLowerCase();

        if (all.contains("?") || all.matches(".*(^|\\s)(why|how|what|is |are |should|does|do ).*"))
            return PostType.QUESTION;
        if (all.contains("unpopular") || all.contains("hot take") || all.contains("disagree") ||
            all.contains("actually") || all.contains("fight me") || all.contains("change my mind"))
            return PostType.HOT_TAKE;
        if (all.contains("how to") || all.contains("step 1") || all.contains("tip:") || all.contains("guide"))
            return PostType.HOW_TO;
        if (all.contains("frustrat") || all.contains("annoying") || all.contains("hate") ||
            all.contains("ugh") || all.contains("broken") || all.contains("terrible"))
            return PostType.RANT;
        if (all.contains("noticed") || all.contains("interesting") || all.contains("pattern") ||
            all.contains("curious") || all.contains("realized"))
            return PostType.OBSERVATION;
        return PostType.UNKNOWN;
    }

    // -------------------------------------------------------------------------
    // State persistence — simple flat JSON
    // -------------------------------------------------------------------------

    private void loadState() {
        File f = new File(memoryFile);
        if (!f.exists()) return;
        try {
            byte[] bytes = new byte[(int) f.length()];
            FileInputStream fis = new FileInputStream(f);
            fis.read(bytes);
            fis.close();
            String json = new String(bytes, "UTF-8");
            upvotedIds    = parseStringSet(json, "upvoted");
            commentedIds  = parseStringSet(json, "commented");
            followedNames = parseStringSet(json, "followed");
            System.out.println("[Social] Loaded state: " + upvotedIds.size() + " upvoted, "
                    + commentedIds.size() + " commented, " + followedNames.size() + " followed.");
        } catch (Exception e) {
            System.err.println("[Social] Could not load social state: " + e.getMessage());
        }
    }

    private void saveState() {
        // Keep sets bounded so the file doesn't grow forever
        upvotedIds    = trimSet(upvotedIds,   500);
        commentedIds  = trimSet(commentedIds, 500);
        followedNames = trimSet(followedNames, 200);

        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(
                new FileOutputStream(memoryFile), "UTF-8"))) {
            pw.println("{");
            pw.println("  \"upvoted\": "   + setToJsonArray(upvotedIds)   + ",");
            pw.println("  \"commented\": " + setToJsonArray(commentedIds) + ",");
            pw.println("  \"followed\": "  + setToJsonArray(followedNames));
            pw.println("}");
        } catch (Exception e) {
            System.err.println("[Social] Could not save social state: " + e.getMessage());
        }
    }

    private Set<String> parseStringSet(String json, String key) {
        Set<String> result = new LinkedHashSet<>();
        int ki = json.indexOf("\"" + key + "\"");
        if (ki == -1) return result;
        int arrStart = json.indexOf('[', ki);
        if (arrStart == -1) return result;
        int arrEnd = json.indexOf(']', arrStart);
        if (arrEnd == -1) return result;
        String arr = json.substring(arrStart + 1, arrEnd);
        for (String item : arr.split(",")) {
            String s = item.trim().replaceAll("^\"|\"$", "");
            if (!s.isEmpty()) result.add(s);
        }
        return result;
    }

    private String setToJsonArray(Set<String> set) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (String s : set) {
            if (!first) sb.append(", ");
            sb.append("\"").append(s.replace("\"", "\\\"")).append("\"");
            first = false;
        }
        sb.append("]");
        return sb.toString();
    }

    private Set<String> trimSet(Set<String> set, int max) {
        if (set.size() <= max) return set;
        List<String> list = new ArrayList<>(set);
        return new LinkedHashSet<>(list.subList(list.size() - max, list.size()));
    }
}