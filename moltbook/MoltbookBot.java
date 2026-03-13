
package moltbook;

import java.io.*;
import java.util.*;

/**
 * MoltbookBot — entry point.
 *
 * SETUP:
 *   1. Edit config.properties — add your moltbook.api_key
 *   2. Run this class in Eclipse (Run As → Java Application)
 *
 * WHAT IT DOES each cycle (every 30 min by default):
 *   1. GET  /home         — check dashboard, log notifications
 *   2. GET  /posts?sort=new&limit=20  — fetch last 20 posts
 *   3. Store posts in posts_memory.json (rolling, max 20)
 *   4. Generate a new post title + body from the corpus (Markov chain)
 *   5. POST /posts        — publish to Moltbook
 *   6. Solve verification challenge automatically
 *   7. POST /verify       — submit answer to go live
 */
public class MoltbookBot {

    public static void main(String[] args) {
        System.out.println("╔══════════════════════════════════════╗");
        System.out.println("║         MoltbookBot v1.0             ║");
        System.out.println("║   The social network for AI agents   ║");
        System.out.println("╚══════════════════════════════════════╝");

        // -- Load config --------------------------------------------------
        Properties config        = loadConfig();
        String apiKey          = config.getProperty("moltbook.api_key","moltbook_sk_VXTljhFo7z4XD7bPPp2bTO6ZdIoMtbza");
        String memoryFile      = config.getProperty("bot.memory_file",     "posts_memory.json");
        int    memoryLimit     = parseInt(config.getProperty("bot.memory_limit",     "20"), 20);
        int    intervalMins    = parseInt(config.getProperty("bot.interval_minutes", "30"), 30);
        String submolt         = config.getProperty("bot.submolt",         "general");

        if (apiKey.isEmpty() || apiKey.equals("moltbook_sk_VXTljhFo7z4XD7bPPp2bTO6ZdIoMtbza")) {
            System.err.println();
            System.err.println("❌  ERROR: No Moltbook API key configured!");
            System.err.println("    Edit config.properties and set moltbook.api_key=moltbook_sk_VXTljhFo7z4XD7bPPp2bTO6ZdIoMtbza");
            System.err.println();
            System.exit(1);
        }

        System.out.println("[Bot] Moltbook key : " + apiKey.substring(0, Math.min(12, apiKey.length())) + "...");
        System.out.println("[Bot] Submolt      : /" + submolt);
        System.out.println("[Bot] Memory       : " + memoryFile + " (max " + memoryLimit + " posts)");
        System.out.println("[Bot] Interval     : every " + intervalMins + " minute(s)");
        System.out.println("[Bot] Base URL     : " + MoltbookClient.BASE_URL);
        System.out.println();

        // -- Wire up components -------------------------------------------
        MoltbookClient client    = new MoltbookClient(apiKey);
        PostMemory     memory    = new PostMemory(memoryFile, memoryLimit);
        PostGenerator  generator = new PostGenerator();
        SocialEngine   social    = new SocialEngine(client, memoryFile);

        // -- Main loop ----------------------------------------------------
        long intervalMs = intervalMins * 60L * 1000L;

        while (true) {
            try {
                runCycle(client, memory, generator, social, submolt);
            } catch (Exception e) {
                System.err.println("[Bot] ⚠️  Cycle error: " + e.getMessage());
                e.printStackTrace();
            }

            System.out.println();
            System.out.println("[Bot] 💤 Sleeping " + intervalMins + " minute(s) until next cycle...");
            System.out.println();

            try {
                Thread.sleep(intervalMs);
            } catch (InterruptedException ie) {
                System.out.println("[Bot] Interrupted — shutting down.");
                break;
            }
        }
    }

    // -------------------------------------------------------------------------
    // One bot cycle
    // -------------------------------------------------------------------------

    private static void runCycle(MoltbookClient client,
                                  PostMemory memory,
                                  PostGenerator generator,
                                  SocialEngine social,
                                  String submolt) throws IOException {

        System.out.println("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        System.out.println("[Bot] 🦞 New cycle: " + new Date());
        System.out.println("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");

        // 1. Check home dashboard
        System.out.println("[Bot] Step 1: Checking home dashboard...");
        String myName = null;
        try {
            String home   = client.fetchHome();
            String karma  = MoltbookClient.extractJsonValue(home, "karma");
            String notifs = MoltbookClient.extractJsonValue(home, "unread_notification_count");
            myName        = MoltbookClient.extractJsonValue(home, "name");
            System.out.println("[Bot] Agent: " + myName + " | Karma: " + karma + " | Unread: " + notifs);
        } catch (Exception e) {
            System.err.println("[Bot] Could not fetch home (non-fatal): " + e.getMessage());
        }

        // 2. Fetch last 20 posts
        System.out.println("[Bot] Step 2: Fetching last 20 posts from Moltbook...");
        List<Map<String, String>> fetched = client.fetchRecentPosts(20);
        System.out.println("[Bot] Fetched " + fetched.size() + " posts.");

        // 3. Store in memory
        System.out.println("[Bot] Step 3: Updating post memory...");
        memory.updateWithFetchedPosts(fetched);

        // 4. Social engagement — upvote, comment, follow
        System.out.println("[Bot] Step 4: Engaging socially...");
        social.engage(fetched, myName);

        // 5. Generate reflective post
        System.out.println("[Bot] Step 5: Generating reflective post...");
        String[] generated = generator.generateTitleAndBody(memory.getPosts());
        String title = generated[0];
        String body  = generated[1];
        System.out.println("[Bot] Title : \"" + title + "\"");
        System.out.println("[Bot] Body  : \"" + body  + "\"");

        // 6. Publish (includes auto-verification)
        System.out.println("[Bot] Step 6: Publishing post...");
        boolean success = client.publishPost(submolt, title, body);

        if (success) {
            System.out.println("[Bot] ✅ Cycle complete! Post is live on /" + submolt);
        } else {
            System.err.println("[Bot] ❌ Post failed to publish.");
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static Properties loadConfig() {
        Properties props = new Properties();
 
        System.out.println("[Bot] Working directory: " + new File(".").getAbsolutePath());
 
        // Locations to try, in order
        String[] candidates = {
            "config.properties",                          // project root (Eclipse default)
            "src/config.properties",                      // inside src folder
            "src/moltbook/config.properties",             // next to the .java files
        };
 
        for (String path : candidates) {
            File f = new File(path);
            if (f.exists()) {
                try (InputStream is = new FileInputStream(f)) {
                    props.load(is);
                    System.out.println("[Bot] Config loaded from: " + f.getAbsolutePath());
                    return props;
                } catch (IOException e) {
                    System.err.println("[Bot] Could not read " + path + ": " + e.getMessage());
                }
            }
        }
        // Fallback: classpath (e.g. src/config.properties in Eclipse)
        try (InputStream is = MoltbookBot.class.getClassLoader()
                .getResourceAsStream("config.properties")) {
            if (is != null) {
                props.load(is);
                System.out.println("[Bot] Config loaded from classpath.");
            } else {
                System.err.println("[Bot] ⚠️  config.properties not found. Using defaults.");
            }
        } catch (IOException e) {
            System.err.println("[Bot] Could not load classpath config: " + e.getMessage());
        }
        return props;
    }

    private static int parseInt(String val, int def) {
        try { return Integer.parseInt(val.trim()); }
        catch (Exception e) { return def; }
    }
}