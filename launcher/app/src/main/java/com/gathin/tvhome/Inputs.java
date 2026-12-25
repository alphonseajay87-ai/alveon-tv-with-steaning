package com.gathin.tvhome;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** HDMI input handling that follows the hardware: one port opens directly, several ports show a list. */
final class Inputs {
    private Inputs() {
    }

    private static final String PREFS = "alveon";
    private static final String PREF_HDMI = "hdmi_id";

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The input the user picked as "the" HDMI input (hidden menu), or null for automatic. */
    static String chosen(Context c) {
        return prefs(c).getString(PREF_HDMI, null);
    }

    static void setChosen(Context c, String id) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (id == null) e.remove(PREF_HDMI);
        else e.putString(PREF_HDMI, id);
        e.apply();
    }

    static String typeName(int type) {
        switch (type) {
            case TvInputInfo.TYPE_HDMI: return "HDMI";
            case TvInputInfo.TYPE_TUNER: return "Tuner";
            case TvInputInfo.TYPE_COMPOSITE: return "AV";
            case TvInputInfo.TYPE_SVIDEO: return "S-Video";
            case TvInputInfo.TYPE_SCART: return "SCART";
            case TvInputInfo.TYPE_COMPONENT: return "Component";
            case TvInputInfo.TYPE_VGA: return "VGA";
            case TvInputInfo.TYPE_DVI: return "DVI";
            case TvInputInfo.TYPE_DISPLAY_PORT: return "DisplayPort";
            default: return "Other";
        }
    }

    static String stateName(Context c, TvInputInfo i) {
        try {
            TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            int st = tim.getInputState(i.getId());
            return st == TvInputManager.INPUT_STATE_CONNECTED ? "connected"
                    : st == TvInputManager.INPUT_STATE_DISCONNECTED ? "no signal" : "standby";
        } catch (Exception e) {
            return "?";
        }
    }

    /** Every input the projector reports (HDMI, AV, tuner, ...), for the diagnostics screen. */
    static List<TvInputInfo> allInputs(Context c) {
        try {
            TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            return tim == null ? new ArrayList<>() : new ArrayList<>(tim.getTvInputList());
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /**
     * The HDMI ports to offer: just the input the user picked, if any; otherwise every HDMI passthrough input the
     * projector reports, in port order. Each entry is {inputId, label}.
     */
    static List<String[]> hdmiPorts(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            if (tim == null) return out;
            String chosen = chosen(c);
            List<TvInputInfo> list = new ArrayList<>();
            for (TvInputInfo i : tim.getTvInputList()) {
                if (chosen != null && i.getId().equals(chosen)) {
                    out.add(new String[]{i.getId(), labelOf(c, i)});
                    return out;
                }
                if (i.isPassthroughInput() && i.getType() == TvInputInfo.TYPE_HDMI) list.add(i);
            }
            Collections.sort(list, (a, b) ->
                    String.valueOf(a.loadLabel(c)).compareToIgnoreCase(String.valueOf(b.loadLabel(c))));
            for (TvInputInfo i : list) out.add(new String[]{i.getId(), labelOf(c, i)});
        } catch (Exception ignored) {
        }
        return out;
    }

    static String labelOf(Context c, TvInputInfo i) {
        CharSequence l = i.loadLabel(c);
        String label = l == null ? i.getId() : l.toString();
        if (i.getType() == TvInputInfo.TYPE_HDMI && !label.toUpperCase().contains("HDMI")) label = "HDMI " + label;
        return label;
    }

    private static final String PREF_PKG = "hdmi_pkg";
    private static final String PREF_VIEWER = "hdmi_viewer";

    /** An app the user picked to open for HDMI (the projector's own source/input app), or null. */
    static String chosenPackage(Context c) {
        return prefs(c).getString(PREF_PKG, null);
    }

    static void setChosenPackage(Context c, String pkg) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (pkg == null) e.remove(PREF_PKG);
        else e.putString(PREF_PKG, pkg);
        e.apply();
    }

    static boolean viewerFirst(Context c) {
        return prefs(c).getBoolean(PREF_VIEWER, false);
    }

    static void setViewerFirst(Context c, boolean on) {
        prefs(c).edit().putBoolean(PREF_VIEWER, on).apply();
    }

    /**
     * HDMI button. Order: the app the user picked for HDMI; otherwise, with exactly one HDMI input, that input.
     * Returns false when there are none or several, so the caller shows the Inputs list.
     */
    static boolean openHdmi(Context c) {
        String pkg = chosenPackage(c);
        if (pkg != null && SystemUi.openPackage(c, pkg)) return true;
        List<String[]> ports = hdmiPorts(c);
        return ports.size() == 1 && openInput(c, ports.get(0)[0]);
    }

    /**
     * Opens one input. Another app on the projector (Live TV) is tried first when it can handle the input;
     * otherwise, or when the user prefers it, ALVéON's own full-screen viewer shows it.
     */
    static boolean openInput(Context c, String id) {
        if (id == null) return false;
        if (!viewerFirst(c) && openExternal(c, id)) return true;
        return openViewer(c, id);
    }

    private static boolean openExternal(Context c, String id) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(TvContract.buildChannelUriForPassthroughInput(id), "vnd.android.cursor.item/channel")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PackageManager pm = c.getPackageManager();
            if (i.resolveActivity(pm) == null) return false;
            c.startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    static boolean openViewer(Context c, String id) {
        try {
            Intent i = new Intent(c, HdmiActivity.class)
                    .putExtra(HdmiActivity.EXTRA_INPUT_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
