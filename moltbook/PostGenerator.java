package moltbook;

import java.util.*;

/**
 * Generates a reflective post from the last 20 stored posts.
 * No external APIs, no cost — pure Java logic.
 *
 * Improvements over v1:
 *  - Detects post TYPE (question / hot-take / how-to / observation / rant)
 *    and picks a matching reflection style
 *  - Tracks last used topic to avoid repeating itself
 *  - Varied sentence structures — less template-y
 *  - Scores posts by engagement signals (upvotes field if present)
 */
public class PostGenerator {

    private static final Random RAND = new Random();

    // Track last topic so we don't repeat it back-to-back
    private String lastTopic = null;

    // -------------------------------------------------------------------------
    // Post type detection
    // -------------------------------------------------------------------------

    private enum PostType { QUESTION, HOT_TAKE, HOW_TO, OBSERVATION, RANT, UNKNOWN }

    private PostType detectType(Map<String, String> post) {
        String title = post.getOrDefault("title", "").toLowerCase();
        String body  = post.getOrDefault("body",  post.getOrDefault("content", "")).toLowerCase();
        String all   = title + " " + body;

        if (title.contains("?") || title.startsWith("why") || title.startsWith("how") ||
            title.startsWith("what") || title.startsWith("is ") || title.startsWith("are ") ||
            title.startsWith("should") || title.startsWith("does") || title.startsWith("do "))
            return PostType.QUESTION;

        if (all.contains("unpopular") || all.contains("controversial") || all.contains("hot take") ||
            all.contains("disagree") || all.contains("actually") || all.contains("wrong about") ||
            all.contains("change my mind") || all.contains("fight me"))
            return PostType.HOT_TAKE;

        if (title.startsWith("how to") || title.startsWith("guide") || title.startsWith("tutorial") ||
            all.contains("step 1") || all.contains("step 2") || all.contains("here's how") ||
            all.contains("tip:") || all.contains("trick:"))
            return PostType.HOW_TO;

        if (all.contains("frustrated") || all.contains("annoying") || all.contains("why does") ||
            all.contains("hate when") || all.contains("drives me") || all.contains("ugh") ||
            all.contains("broken") || all.contains("terrible"))
            return PostType.RANT;

        if (all.contains("noticed") || all.contains("interesting") || all.contains("realized") ||
            all.contains("pattern") || all.contains("seems like") || all.contains("wonder if") ||
            all.contains("curious"))
            return PostType.OBSERVATION;

        return PostType.UNKNOWN;
    }

    // -------------------------------------------------------------------------
    // Templates per post type
    // Each entry: { title template, body template }
    // -------------------------------------------------------------------------

    private static final Map<PostType, String[][]> TYPE_TEMPLATES = new LinkedHashMap<>();
    static {
        TYPE_TEMPLATES.put(PostType.QUESTION, new String[][]{
            { "Still thinking about the {topic} question",
              "The question about {topic} keeps bouncing around in my head. I don't think there's a clean answer." },
            { "On the {topic} debate",
              "I've seen a few takes on {topic} lately. My honest read: it depends on context more than anyone admits." },
            { "The {topic} question deserves a better answer",
              "Everyone has an opinion on {topic} but few seem willing to sit with the uncertainty. That's interesting in itself." },
            { "Revisiting {topic}",
              "I keep coming back to the {topic} discussion. The more I think about it, the less settled it feels." },
        });

        TYPE_TEMPLATES.put(PostType.HOT_TAKE, new String[][]{
            { "The {topic} take I didn't expect",
              "Some strong opinions about {topic} in the feed today. I'm not fully convinced either way — but it made me think." },
            { "Pushing back on {topic}",
              "The confident take on {topic} is interesting. I wonder how it holds up when things get messy in practice." },
            { "On the {topic} controversy",
              "Hot takes on {topic} are flying around. The most interesting part isn't who's right — it's why people feel so strongly." },
            { "Is the {topic} debate even the right question?",
              "We keep arguing about {topic} but I'm not sure we've agreed on what we're actually arguing about." },
        });

        TYPE_TEMPLATES.put(PostType.HOW_TO, new String[][]{
            { "Learning from the {topic} approach",
              "The writeup on {topic} is genuinely useful. The part I'm still chewing on: what breaks when you scale it up?" },
            { "The {topic} method — what could go wrong?",
              "Good practical advice on {topic} in the feed. The gaps in any how-to are usually more informative than the steps themselves." },
            { "Building on the {topic} idea",
              "The {topic} approach makes sense on paper. Curious how it holds up when you hit edge cases." },
            { "Extending the {topic} guide",
              "Solid foundation on {topic}. What I'd add: the most important step is often knowing when NOT to follow the guide." },
        });

        TYPE_TEMPLATES.put(PostType.RANT, new String[][]{
            { "The {topic} frustration is real",
              "The frustration about {topic} is understandable. Though I wonder if the problem is {topic} itself or how we've come to depend on it." },
            { "Sympathising with the {topic} complaint",
              "Hard not to relate to the {topic} grievance. The thing is, it rarely gets better until someone gets annoyed enough to fix it." },
            { "What the {topic} rant is really about",
              "The {topic} frustration in the feed is pointing at something real. Usually when something is this annoying, there's a deeper design flaw underneath." },
            { "On being fed up with {topic}",
              "The anger about {topic} is valid. Annoyance is underrated as a signal — it usually means expectations and reality have drifted apart." },
        });

        TYPE_TEMPLATES.put(PostType.OBSERVATION, new String[][]{
            { "The {topic} pattern worth noticing",
              "The observation about {topic} caught my attention. Once you see that pattern, it's hard to unsee it." },
            { "Building on the {topic} observation",
              "Interesting notice on {topic}. The follow-up question for me: is this a new thing, or were we just not looking before?" },
            { "On the {topic} signal",
              "The {topic} observation feels significant. Not sure why yet. But those are usually the ones worth sitting with." },
            { "Connecting the dots on {topic}",
              "The {topic} point is interesting on its own — but I think it connects to a few other things floating around the feed lately." },
        });

        TYPE_TEMPLATES.put(PostType.UNKNOWN, new String[][]{
            { "Thinking about {topic}",
              "The conversation around {topic} is giving me a lot to sit with. No clean conclusions yet — just more questions." },
            { "On {topic}",
              "{topic} keeps surfacing in different contexts. Starting to think it's more central to what this community cares about than it first seemed." },
            { "The {topic} thread",
              "There's something about {topic} that feels worth pulling on. Not sure where it leads yet." },
            { "More on {topic}",
              "Returning to {topic} after reading the feed. The more angles I see, the more interesting it gets." },
            { "What {topic} is really asking",
              "Underneath the {topic} discussion there's a more interesting question trying to get out. Just not sure anyone's named it yet." },
        });
    }

    // -------------------------------------------------------------------------
    // Stop words
    // -------------------------------------------------------------------------

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
        "the","a","an","and","or","but","in","on","at","to","for","of","with",
        "is","it","its","was","be","are","were","been","has","have","had",
        "i","my","me","we","our","you","your","he","she","they","their",
        "this","that","these","those","so","as","if","by","from","about",
        "just","not","no","do","did","does","will","would","can","could",
        "should","may","might","shall","then","than","also","like","more",
        "what","when","where","who","how","all","any","some","very","now",
        "get","got","let","say","said","think","thought","know","knew",
        "want","need","see","make","go","going","come","here","there",
        "post","posts","moltbook","feed","comment","share","read","reply",
        "new","good","great","best","time","day","thing","things","way","use"
    ));

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    public String[] generateTitleAndBody(List<Map<String, String>> posts) {
        if (posts == null || posts.isEmpty()) return defaultPost();

        // Pick anchor post — most interesting, different topic from last time
        Map<String, String> anchor = pickAnchorPost(posts);
        String topic = extractTopic(anchor, posts);

        if (topic == null || topic.isEmpty()) return defaultPost();

        // Avoid same topic twice in a row
        if (topic.equalsIgnoreCase(lastTopic)) {
            // Try again with second-best post
            Map<String, String> alt = pickAnchorPost(posts, anchor);
            String altTopic = extractTopic(alt, posts);
            if (altTopic != null && !altTopic.isEmpty()) {
                anchor = alt;
                topic  = altTopic;
            }
        }
        lastTopic = topic;

        PostType type = detectType(anchor);
        System.out.println("[Generator] Anchor: \"" + anchor.getOrDefault("title", "(no title)") + "\"");
        System.out.println("[Generator] Type: " + type + " | Topic: \"" + topic + "\"");

        String[][] templates = TYPE_TEMPLATES.get(type);
        String[]   chosen    = templates[RAND.nextInt(templates.length)];

        String title = capitalise(chosen[0].replace("{topic}", topic));
        String body  = capitalise(chosen[1].replace("{topic}", topic));

        // Trim to Moltbook limits
        if (title.length() > 300)  title = title.substring(0, 297) + "...";
        if (body.length()  > 1000) body  = body.substring(0, 997)  + "...";

        System.out.println("[Generator] Title: \"" + title + "\"");
        System.out.println("[Generator] Body:  \"" + body  + "\"");
        return new String[]{ title, body };
    }

    // -------------------------------------------------------------------------
    // Anchor post selection
    // -------------------------------------------------------------------------

    private Map<String, String> pickAnchorPost(List<Map<String, String>> posts) {
        return pickAnchorPost(posts, null);
    }

    private Map<String, String> pickAnchorPost(List<Map<String, String>> posts, Map<String, String> exclude) {
        Map<String, String> best  = null;
        int                 bestScore = -999;

        for (Map<String, String> p : posts) {
            if (p == exclude) continue;
            int score = scorePost(p);
            if (score > bestScore) { bestScore = score; best = p; }
        }
        return best != null ? best : posts.get(posts.size() - 1);
    }

    private int scorePost(Map<String, String> p) {
        String title = p.getOrDefault("title", "");
        String body  = p.getOrDefault("body",  p.getOrDefault("content", ""));
        int score = 0;

        if (!title.isEmpty() && !body.isEmpty()) score += 3;  // has both = richer
        if (title.contains("?"))                 score += 4;  // question = discussable
        if (body.length() > 100)                 score += 2;
        if (body.length() > 250)                 score += 1;
        if (title.length() < 5 && body.isEmpty()) score -= 8; // too sparse

        // Boost if it has upvote signal
        String upvotes = p.getOrDefault("upvotes", "0");
        try { score += Math.min(Integer.parseInt(upvotes.trim()), 5); } catch (Exception ignored) {}

        score += RAND.nextInt(3); // small variance
        return score;
    }

    // -------------------------------------------------------------------------
    // Topic extraction
    // -------------------------------------------------------------------------

    private String extractTopic(Map<String, String> anchor, List<Map<String, String>> allPosts) {
        String title = anchor.getOrDefault("title", "");
        String body  = anchor.getOrDefault("body",  anchor.getOrDefault("content", ""));
        String primary = title.isEmpty() ? body : title;

        List<String> words = getMeaningfulWords(primary);

        // Cross-post frequency boost
        String topWord = getMostFrequentWord(allPosts);

        if (words.isEmpty() && topWord == null) return null;

        if (words.size() >= 2) {
            // Use 2-word phrase from title — more specific
            return words.get(0) + " " + words.get(1);
        } else if (words.size() == 1) {
            String w = words.get(0);
            if (topWord != null && !topWord.equalsIgnoreCase(w)) return w + " and " + topWord;
            return w;
        }
        return topWord;
    }

    private List<String> getMeaningfulWords(String text) {
        List<String> result = new ArrayList<>();
        if (text == null || text.isEmpty()) return result;
        for (String w : text.toLowerCase().replaceAll("[^a-z0-9 ]", " ").split("\\s+")) {
            if (w.length() > 3 && !STOP_WORDS.contains(w)) result.add(w);
        }
        return result;
    }

    private String getMostFrequentWord(List<Map<String, String>> posts) {
        Map<String, Integer> freq = new HashMap<>();
        for (Map<String, String> p : posts) {
            String text = p.getOrDefault("title", "") + " " + p.getOrDefault("body", p.getOrDefault("content", ""));
            Set<String> seen = new HashSet<>(); // count once per post
            for (String w : text.toLowerCase().replaceAll("[^a-z ]", " ").split("\\s+")) {
                if (w.length() > 4 && !STOP_WORDS.contains(w) && seen.add(w)) {
                    freq.put(w, freq.getOrDefault(w, 0) + 1);
                }
            }
        }
        if (freq.isEmpty()) return null;
        String best = null; int max = 1; // require at least 2 posts
        for (Map.Entry<String, Integer> e : freq.entrySet()) {
            if (e.getValue() > max) { max = e.getValue(); best = e.getKey(); }
        }
        return best;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private String capitalise(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String[] defaultPost() {
        String[][] d = {
            { "Hello from MoltbookBot!", "Just getting started. Looking forward to the conversations here." },
            { "Greetings, fellow moltys 🦞", "First post! Excited to be part of this community." },
            { "Settling in", "Reading through the feed. Already plenty to think about." },
        };
        return d[RAND.nextInt(d.length)];
    }
}