package vn.nhaccon.multitv.phone;

import java.util.*;

/** Pure local classification and budget decisions. Never infer identity from an app's display name. */
public final class Policy {
    public enum Group {
        GAME("Trò chơi", 60), SOCIAL("Mạng xã hội", 45), VIDEO("Video giải trí", 60);
        public final String label;
        public final int defaultMinutes;
        Group(String label, int minutes) { this.label = label; this.defaultMinutes = minutes; }
    }

    public static final class Rule {
        public final Group group;
        /** -1 means use only the group's limit. 0 means explicitly blocked. */
        public final int appMinutes;
        public Rule(Group group, int appMinutes) {
            this.group = Objects.requireNonNull(group);
            if (appMinutes < -1 || appMinutes > 1440) throw new IllegalArgumentException("minutes");
            this.appMinutes = appMinutes;
        }
    }

    private static final Map<String, Group> KNOWN;
    static {
        Map<String, Group> m = new HashMap<>();
        put(m, Group.GAME, "com.garena.game.kgvn", "com.dts.freefireth", "com.dts.freefiremax",
                "com.tencent.ig", "com.vng.pubgmobile", "com.roblox.client", "com.mojang.minecraftpe",
                "com.riotgames.league.wildrift", "com.riotgames.league.wildrifttw",
                "com.vng.mlbbvn", "com.mobile.legends", "com.supercell.clashofclans",
                "com.supercell.clashroyale", "com.miHoYo.GenshinImpact", "com.HoYoverse.hkrpgoversea",
                "com.king.candycrushsaga", "com.ea.gp.fifamobile");
        put(m, Group.SOCIAL, "com.facebook.katana", "com.facebook.lite", "com.facebook.orca",
                "com.facebook.mlite", "com.zing.zalo", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
                "com.zhiliaoapp.musically.go", "com.instagram.android", "com.instagram.lite",
                "com.instagram.barcelona", "com.twitter.android", "org.telegram.messenger",
                "org.telegram.messenger.web", "com.snapchat.android", "com.reddit.frontpage",
                "com.discord", "com.pinterest", "com.tencent.mm", "com.beetalk");
        put(m, Group.VIDEO, "com.google.android.youtube", "com.google.android.apps.youtube.kids",
                "com.google.android.youtube.tv", "com.netflix.mediaclient", "com.fptplay.activity",
                "com.viki.android", "com.ss.android.ugc.aweme");
        KNOWN = Collections.unmodifiableMap(m);
    }
    private static void put(Map<String, Group> m, Group group, String... packages) {
        for (String pkg : packages) m.put(pkg, group);
    }

    public static boolean known(String pkg) { return KNOWN.containsKey(pkg); }

    /** Android's documented category values: game 0, video 2, social 4. Unknown stays unclassified. */
    public static Group suggest(String pkg, int androidCategory, boolean eligible) {
        if (!eligible || pkg == null) return null;
        Group known = KNOWN.get(pkg);
        if (known != null) return known;
        switch (androidCategory) {
            case 0: return Group.GAME;
            case 2: return Group.VIDEO;
            case 4: return Group.SOCIAL;
            default: return null;
        }
    }

    public static long budgetMillis(int minutes) {
        if (minutes < 0 || minutes > 1440) throw new IllegalArgumentException("minutes");
        return minutes * 60_000L;
    }

    public static long remaining(Rule rule, int groupLimit, long groupUsed, long appUsed) {
        if (rule == null) return Long.MAX_VALUE;
        long groupRemaining = Math.max(0, budgetMillis(groupLimit) - Math.max(0, groupUsed));
        if (rule.appMinutes == -1) return groupRemaining;
        long appRemaining = Math.max(0, budgetMillis(rule.appMinutes) - Math.max(0, appUsed));
        return Math.min(groupRemaining, appRemaining);
    }
    private Policy() {}
}
