package free.rm.skytube.businessobjects.whitelist;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

import org.junit.jupiter.api.Test;

/**
 * Fails the build when a new place that can show a picture appears in the code without being reviewed.
 * (The playlist covers were missed once; this is the net that catches the next one.)
 * To add a place on purpose: gate it with Whitelists/CardGate/ChannelAvatars, then add it to REVIEWED below.
 */
class LeakGuardTest {
    private static final Path SRC = Paths.get("src/main/java");

    /** file name -> why it may load a picture from the internet. */
    private static final Map<String, String> REVIEWED = new TreeMap<>();
    static {
        REVIEWED.put("GridViewHolder.java", "video thumbnails; every card passes CardGate/VideoPager whitelist + verdicts first");
        REVIEWED.put("PlaylistViewHolder.java", "playlist covers; Whitelists.playlistCoverShown (guard, reviewed list, per-playlist block)");
        REVIEWED.put("PlaylistVideosFragment.java", "playlist page header; same cover rule, banner never loaded");
        REVIEWED.put("ThumbnailViewerActivity.java", "full size video thumbnail; only for a whitelisted, unblocked video");
    }

    /** Things that must not appear anywhere in the app code. */
    private static final String[] FORBIDDEN = {"setLargeIcon", "METADATA_KEY_ART", "MediaMetadata", "WebView", "Picasso",
            "setImageURI", "loadUrl(", "setDataSource(", "MediaMetadataRetriever"};

    private static List<Path> javaFiles() throws IOException {
        try (Stream<Path> s = Files.walk(SRC)) { return s.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList()); }
    }

    @Test
    void onlyReviewedFilesLoadPicturesFromTheInternet() throws IOException {
        Set<String> found = new TreeSet<>();
        for (Path p : javaFiles()) {
            String t = new String(Files.readAllBytes(p), "UTF-8");
            if (t.contains("Glide.with(") && !t.contains("Glide.with(context).clear(") || t.contains("RequestBuilder") || t.contains("ImageRequest")) {
                found.add(p.getFileName().toString());
            }
        }
        for (String f : found) assertTrue(REVIEWED.containsKey(f), "new place that loads pictures, not reviewed: " + f);
        for (String f : REVIEWED.keySet()) assertTrue(found.contains(f), "reviewed file no longer loads pictures (update the list): " + f);
    }

    @Test
    void noForbiddenPictureOrWebSurfaces() throws IOException {
        for (Path p : javaFiles()) {
            String t = new String(Files.readAllBytes(p), "UTF-8");
            for (String bad : FORBIDDEN) {
                assertFalse(t.contains(bad), p.getFileName() + " uses " + bad + " (media artwork / web pages are not reviewed)");
            }
        }
    }

    @Test
    void channelAndCommentPicturesNeverComeFromTheInternet() throws IOException {
        for (String f : new String[]{"ChannelBrowserFragment.java", "SubsAdapter.java", "CommentsAdapter.java",
                "LegacyCommentsAdapter.java", "YouTubePlayerV1Fragment.java", "YouTubePlayerV2Fragment.java"}) {
            Path p = javaFiles().stream().filter(x -> x.getFileName().toString().equals(f)).findFirst().orElse(null);
            assertNotNull(p, f);
            assertFalse(new String(Files.readAllBytes(p), "UTF-8").contains("Glide.with("), f + " must not download pictures");
        }
    }

    @Test
    void reviewedListsAreBundledAndComplete() throws IOException {
        Path v = Paths.get("src/main/assets/fcc_verdicts.txt"), c = Paths.get("src/main/assets/fcc_playlist_covers.txt");
        List<String> vl = Files.readAllLines(v), cl = Files.readAllLines(c);
        assertTrue(vl.stream().filter(l -> l.startsWith("B ")).count() >= 250);
        assertTrue(vl.stream().filter(l -> l.startsWith("A ")).count() >= 1400);
        assertEquals(71, cl.stream().filter(l -> l.length() > 3).count());
        assertEquals(14, cl.stream().filter(l -> l.startsWith("B ")).count());
        for (String id : new String[]{"UCkefXKtInZ9PLsoGRtml2FQ", "UC8butISFwT-Wl7EV0hUK0BQ", "UC4SVo0Ue36XCfOyb5Lh1viQ", "UCCezIgC97PvUuR4_gbFUs5g"}) {
            assertTrue(Files.exists(Paths.get("src/main/assets/avatars/" + id + ".jpg")), "bundled picture missing: " + id);
        }
    }
}
