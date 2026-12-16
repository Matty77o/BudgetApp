package com.mattsev.budget;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;

/** One sound per kind of notification, so you can tell what it is without looking. */
final class Sounds {
    private Sounds() {}
    static final String CH_MONEY = "b35_money", CH_REMIND = "b35_remind", CH_SHOP = "b35_shop", CH_CHANGE = "b35_change", CH_BUG = "b35_bug";

    private static Uri uri(Context c, int res) { return Uri.parse("android.resource://" + c.getPackageName() + "/" + res); }

    /** makes the channels (sounds can only be set when a channel is first made, so these are new ids) */
    static void ensure(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        String[][] defs = {
            {CH_MONEY, "Money in (ka-ching)"}, {CH_REMIND, "Reminders (soft chime)"}, {CH_SHOP, "Left a shop (shop bell)"},
            {CH_CHANGE, "Changes from the other phone (pop)"}, {CH_BUG, "App error reports (two-tone)"}};
        int[] res = {R.raw.b_kaching, R.raw.b_chime, R.raw.b_shop, R.raw.b_pop, R.raw.b_bug};
        for (int i = 0; i < defs.length; i++) {
            NotificationChannel ch = new NotificationChannel(defs[i][0], defs[i][1], NotificationManager.IMPORTANCE_DEFAULT);
            ch.setSound(uri(c, res[i]), aa);
            nm.createNotificationChannel(ch);
        }
        // the old silent-default channels are replaced by the ones above
        for (String old : new String[]{"budget_changes", "paydays", "shops"}) { try { nm.deleteNotificationChannel(old); } catch (Exception ignored) {} }
    }

    /** the coin-into-a-piggy-bank sound, played with the spend pop-up — only when the phone isn't on silent or vibrate */
    static void coin(Context c) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null || am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            mp.setDataSource(c, uri(c, R.raw.b_coin));
            mp.setOnCompletionListener(MediaPlayer::release);
            mp.setOnErrorListener((p, w, e) -> { p.release(); return true; });
            mp.setOnPreparedListener(MediaPlayer::start);
            mp.prepareAsync();
        } catch (Exception ignored) {}
    }
}
