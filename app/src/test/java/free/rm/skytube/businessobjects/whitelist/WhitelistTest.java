package free.rm.skytube.businessobjects.whitelist;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WhitelistTest {
    static class MemStorage implements WhitelistStorage {
        final Map<String, Set<String>> sets = new HashMap<>();
        final Map<String, String> strings = new HashMap<>();
        public Set<String> getSet(String k) { return new HashSet<>(sets.getOrDefault(k, new HashSet<>())); }
        public void putSet(String k, Set<String> v) { sets.put(k, new HashSet<>(v)); }
        public String getString(String k) { return strings.get(k); }
        public void putString(String k, String v) { if (v == null) strings.remove(k); else strings.put(k, v); }
    }

    static final String CH_A = "UCaaaaaaaaaaaaaaaaaaaaaa";
    static final String CH_B = "UCbbbbbbbbbbbbbbbbbbbbbb";
    static final String VID = "dQw4w9WgXcQ";
    static final String PL = "PLabcdefghijklmnop";

    MemStorage storage;
    long now;
    Whitelist w;

    @BeforeEach
    void setUp() {
        storage = new MemStorage();
        now = 1_000_000L;
        w = new Whitelist(storage, () -> now);
    }

    @Test
    void emptyWhitelistDeniesEverything() {
        assertFalse(w.isChannelApproved(CH_A));
        assertFalse(w.isVideoAllowed(CH_A, VID));
        assertFalse(w.isPlaylistAllowed(CH_A, PL));
    }

    @Test
    void unresolvableChannelFailsClosed() {
        w.addChannel(CH_A, "A");
        assertFalse(w.isChannelApproved(null));
        assertFalse(w.isChannelApproved(""));
        assertFalse(w.isChannelApproved("https://www.youtube.com/@somehandle"));
        assertFalse(w.isVideoAllowed(null, VID));
        assertFalse(w.isVideoAllowed(CH_A, null));
    }

    @Test
    void approvedChannelMatchesByIdOrUrlNotName() {
        assertTrue(w.addChannel("https://www.youtube.com/channel/" + CH_A, "Old Name"));
        assertTrue(w.isChannelApproved(CH_A));
        assertTrue(w.isChannelApproved("https://www.youtube.com/channel/" + CH_A));
        assertFalse(w.isChannelApproved(CH_B));
        // a different channel using the same display name is not approved
        assertFalse(w.isVideoAllowed(CH_B, VID));
    }

    @Test
    void blockedVideoAndPlaylistAreDeniedAndRestorable() {
        w.addChannel(CH_A, "A");
        assertTrue(w.isVideoAllowed(CH_A, VID));
        assertTrue(w.isPlaylistAllowed(CH_A, PL));
        w.blockVideo(VID);
        w.blockPlaylist(PL);
        assertFalse(w.isVideoAllowed(CH_A, VID));
        assertFalse(w.isPlaylistAllowed(CH_A, "https://www.youtube.com/playlist?list=" + PL));
        w.unblockVideo(VID);
        w.unblockPlaylist(PL);
        assertTrue(w.isVideoAllowed(CH_A, VID));
        assertTrue(w.isPlaylistAllowed(CH_A, PL));
    }

    @Test
    void removingChannelHidesItsContent() {
        w.addChannel(CH_A, "A");
        assertTrue(w.removeChannel(CH_A));
        assertFalse(w.isVideoAllowed(CH_A, VID));
    }

    @Test
    void dataPersistsAcrossInstances() {
        w.addChannel(CH_A, "A");
        w.blockVideo(VID);
        w.blockPlaylist(PL);
        w.setInitialPin("4821");
        Whitelist w2 = new Whitelist(storage, () -> now);
        assertTrue(w2.isChannelApproved(CH_A));
        assertFalse(w2.isVideoAllowed(CH_A, VID));
        assertFalse(w2.isPlaylistAllowed(CH_A, PL));
        assertEquals(Whitelist.PinResult.OK, w2.verifyPin("4821"));
    }

    @Test
    void noDefaultPin() {
        assertFalse(w.isPinSet());
        assertEquals(Whitelist.PinResult.NOT_SET, w.verifyPin("0000"));
        assertEquals(Whitelist.PinResult.NOT_SET, w.verifyPin("1234"));
        assertEquals(Whitelist.PinResult.NOT_SET, w.verifyPin(""));
    }

    @Test
    void pinIsHashedNotStoredInPlainText() {
        assertTrue(w.setInitialPin("987654"));
        for (String v : storage.strings.values()) {
            assertFalse(v.contains("987654"));
        }
        assertNotNull(storage.strings.get("pin_salt"));
    }

    @Test
    void shortPinRejectedAndInitialPinCannotBeOverwritten() {
        assertFalse(w.setInitialPin("12"));
        assertTrue(w.setInitialPin("4821"));
        assertFalse(w.setInitialPin("9999"));
        assertEquals(Whitelist.PinResult.OK, w.verifyPin("4821"));
        assertEquals(Whitelist.PinResult.WRONG, w.verifyPin("9999"));
    }

    @Test
    void changePinRequiresOldPin() {
        w.setInitialPin("4821");
        assertFalse(w.changePin("0000", "5555"));
        assertTrue(w.changePin("4821", "5555"));
        assertEquals(Whitelist.PinResult.OK, w.verifyPin("5555"));
        assertEquals(Whitelist.PinResult.WRONG, w.verifyPin("4821"));
    }

    @Test
    void lockoutAfterRepeatedWrongPins() {
        w.setInitialPin("4821");
        for (int i = 0; i < 5; i++) {
            assertEquals(Whitelist.PinResult.WRONG, w.verifyPin("0000"));
        }
        assertEquals(Whitelist.PinResult.LOCKED, w.verifyPin("4821"));
        assertTrue(w.lockedForSeconds() > 0);
        now += 31_000;
        assertEquals(Whitelist.PinResult.OK, w.verifyPin("4821"));
    }

    @Test
    void deepChannelHidesUnknownVideosUntilChecked() {
        w.addChannel(CH_A, "A");
        w.addChannel(CH_B, "B");
        w.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        java.util.List<String> asked = new java.util.ArrayList<>();
        w.setUnknownListener((c, v) -> asked.add(v));
        assertFalse(w.isVideoAllowed(CH_A, VID));      // unknown: hidden
        assertEquals(java.util.Arrays.asList(VID), asked); // and queued for checking
        assertTrue(w.isVideoAllowed(CH_B, VID));       // other channels are not deep
        w.recordVerdict(VID, Screening.Verdict.ALLOW);
        assertTrue(w.isVideoAllowed(CH_A, VID));
        w.recordVerdict(VID, Screening.Verdict.BLOCK);
        assertFalse(w.isVideoAllowed(CH_A, VID));
    }

    @Test
    void deepProgressCountsCheckedAndSurvivesRestart() {
        w.addChannel(CH_A, "A");
        w.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        w.noteDeepSeen("aaaaaaaaaaa");
        w.noteDeepSeen("bbbbbbbbbbb");
        w.noteDeepSeen("ccccccccccc");
        w.recordVerdict("aaaaaaaaaaa", Screening.Verdict.ALLOW);
        w.recordVerdict("bbbbbbbbbbb", Screening.Verdict.BLOCK);
        assertArrayEquals(new int[]{2, 3}, w.deepProgress());
        assertEquals(java.util.Arrays.asList("ccccccccccc"), w.deepUnchecked());
        w.flushVerdicts();
        w.flushDeepSeen();
        Whitelist again = new Whitelist(storage, () -> now);
        assertArrayEquals(new int[]{2, 3}, again.deepProgress());
        assertFalse(again.isDeepScanDone());
        again.setDeepScanDone(true);
        assertTrue(again.isDeepScanDone());
        assertTrue(again.isBackgroundCheckEnabled());
        again.setBackgroundCheckEnabled(false);
        assertFalse(again.isBackgroundCheckEnabled());
    }

    @Test
    void seededVerdictsBlockWinsAndApplyOnce() {
        w.addChannel(CH_A, "A");
        w.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        w.recordVerdict("aaaaaaaaaaa", Screening.Verdict.ALLOW);
        w.seedVerdictsOnce("t1", new HashSet<>(java.util.Arrays.asList("bbbbbbbbbbb", "aaaaaaaaaaa")),
                new HashSet<>(java.util.Arrays.asList("aaaaaaaaaaa")));
        assertEquals(Screening.Verdict.BLOCK, w.getVerdict("aaaaaaaaaaa"));
        assertFalse(w.isVideoAllowed(CH_A, "aaaaaaaaaaa"));
        assertTrue(w.isVideoAllowed(CH_A, "bbbbbbbbbbb"));
        // a second call with the same tag does nothing
        w.seedVerdictsOnce("t1", new HashSet<>(java.util.Arrays.asList("ccccccccccc")), new HashSet<>());
        assertFalse(w.isVideoAllowed(CH_A, "ccccccccccc"));
        // and it survives a restart
        w.flushVerdicts();
        Whitelist again = new Whitelist(storage, () -> now);
        assertFalse(again.isVideoAllowed(CH_A, "aaaaaaaaaaa"));
        assertTrue(again.isVideoAllowed(CH_A, "bbbbbbbbbbb"));
    }

    @Test
    void lockNewShowsOnlyReviewedVideosAndIsOffByDefault() {
        w.addChannel(CH_A, "A");
        w.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        w.seedVerdictsOnce("t", new HashSet<>(java.util.Arrays.asList("aaaaaaaaaaa", "bbbbbbbbbbb")),
                new HashSet<>(java.util.Arrays.asList("bbbbbbbbbbb")));
        assertFalse(w.isLockNew());
        w.setLockNew(true);
        w.recordVerdict("ccccccccccc", Screening.Verdict.ALLOW); // checked by the phone after the lock was turned on
        assertTrue(w.isVideoAllowed(CH_A, "aaaaaaaaaaa"));   // reviewed, clean
        assertFalse(w.isVideoAllowed(CH_A, "bbbbbbbbbbb"));  // reviewed, blocked
        assertFalse(w.isVideoAllowed(CH_A, "ccccccccccc"));  // new, even though the phone judged it clean
        assertFalse(w.isVideoAllowed(CH_A, "ddddddddddd"));  // new, unknown
        w.flushVerdicts();
        Whitelist again = new Whitelist(storage, () -> now);
        again.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        assertTrue(again.isLockNew());
        assertFalse(again.isVideoAllowed(CH_A, "ccccccccccc"));
        assertTrue(again.isVideoAllowed(CH_A, "aaaaaaaaaaa"));
        again.setLockNew(false);
        assertTrue(again.isVideoAllowed(CH_A, "ccccccccccc"));
        again.setLockNew(true); // cleared at this moment, so it stays
        assertTrue(again.isVideoAllowed(CH_A, "ccccccccccc"));
    }

    @Test
    void lockOnFreezesWhatIsClearedAtThatMomentAndOffOnAdmitsNewlyCheckedVideos() {
        w.addChannel(CH_A, "A");
        w.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        w.seedVerdictsOnce("t", new HashSet<>(java.util.Arrays.asList("aaaaaaaaaaa")), new HashSet<>());
        w.setLockNew(true);
        // released while locked: never shown, even when the phone judges it clean
        w.recordVerdict("nnnnnnnnnnn", Screening.Verdict.ALLOW);
        assertFalse(w.isVideoAllowed(CH_A, "nnnnnnnnnnn"));
        // turn OFF: newly checked videos appear; one is judged to have a woman
        w.setLockNew(false);
        w.recordVerdict("ggggggggggg", Screening.Verdict.ALLOW);
        w.recordVerdict("wwwwwwwwwww", Screening.Verdict.BLOCK);
        assertTrue(w.isVideoAllowed(CH_A, "nnnnnnnnnnn"));
        assertTrue(w.isVideoAllowed(CH_A, "ggggggggggg"));
        // ON again: everything cleared in the meantime stays, the blocked one stays hidden
        w.setLockNew(true);
        assertTrue(w.isVideoAllowed(CH_A, "nnnnnnnnnnn"));
        assertTrue(w.isVideoAllowed(CH_A, "ggggggggggg"));
        assertFalse(w.isVideoAllowed(CH_A, "wwwwwwwwwww"));
        // released after the lock came back, or never checked: hidden
        w.recordVerdict("lllllllllll", Screening.Verdict.ALLOW);
        assertFalse(w.isVideoAllowed(CH_A, "lllllllllll"));
        assertFalse(w.isVideoAllowed(CH_A, "uuuuuuuuuuu"));
        // survives a restart
        w.flushVerdicts();
        Whitelist again = new Whitelist(storage, () -> now);
        again.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        assertTrue(again.isVideoAllowed(CH_A, "ggggggggggg"));
        assertFalse(again.isVideoAllowed(CH_A, "lllllllllll"));
    }

    @Test
    void playlistCoversAreGuardedForTheDeepChannelOnly() {
        w.addChannel(CH_A, "A");
        w.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        String ok = "PLaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa1", bad = "PLaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa2",
                fresh = "PLaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa3", fresh2 = "PLaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa4";
        w.seedCoversOnce("c", new HashSet<>(java.util.Arrays.asList(ok)), new HashSet<>(java.util.Arrays.asList(bad)));
        assertTrue(w.isCoverGuardOn());                                   // default ON
        assertTrue(w.isPlaylistCoverShown(CH_A, ok, "Java", ""));         // reviewed, clear
        assertFalse(w.isPlaylistCoverShown(CH_A, bad, "Java", ""));       // reviewed, woman
        assertFalse(w.isPlaylistCoverShown(CH_A, fresh, "Java", ""));     // new: not loaded
        assertFalse(w.isPlaylistCoverShown(null, fresh, "Java", ""));     // owner unknown: guarded
        assertFalse(w.isPlaylistCoverShown(CH_A, ok, "Ask Preethi Kasireddy", "")); // names a blocked woman
        w.setCoverGuard(false);                                           // OFF: new covers load
        assertTrue(w.isPlaylistCoverShown(CH_A, fresh, "Java", ""));
        assertFalse(w.isPlaylistCoverShown(CH_A, bad, "Java", ""));       // still hidden
        w.setCoverGuard(true);                                            // ON again: what was seen stays
        assertTrue(w.isPlaylistCoverShown(CH_A, fresh, "Java", ""));
        assertFalse(w.isPlaylistCoverShown(CH_A, fresh2, "Java", ""));    // released afterwards: hidden
        w.blockCover(ok);                                                 // per-playlist block
        assertFalse(w.isPlaylistCoverShown(CH_A, ok, "Java", ""));
        w.flushVerdicts();
        Whitelist again = new Whitelist(storage, () -> now);
        again.setDeepChannels(new HashSet<>(java.util.Arrays.asList(CH_A)));
        assertTrue(again.isPlaylistCoverShown(CH_A, fresh, "Java", ""));
        assertFalse(again.isPlaylistCoverShown(CH_A, ok, "Java", ""));
        assertTrue(again.isPlaylistCoverShown("UCbbbbbbbbbbbbbbbbbbbbbb", fresh2, "Java", "")); // other channel: not guarded
    }
}
