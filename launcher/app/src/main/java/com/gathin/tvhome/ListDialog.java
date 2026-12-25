package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * A small dark glass menu (or app picker), fully usable with a TV remote: every row is a plain focusable view
 * that reacts to OK / Enter, so it does not depend on list-view selection rules.
 */
final class ListDialog {

    static final class Row {
        final String title;
        final String sub;
        final Drawable icon;
        final Runnable action;

        Row(String title, String sub, Drawable icon, Runnable action) {
            this.title = title;
            this.sub = sub;
            this.icon = icon;
            this.action = action;
        }
    }

    private ListDialog() {
    }

    static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    static Dialog show(Activity a, String title, List<Row> rows) {
        final List<Row> data = new ArrayList<>(rows);
        final float density = a.getResources().getDisplayMetrics().density;
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_list, null, false);
        ((TextView) v.findViewById(R.id.title)).setText(title);
        LinearLayout list = v.findViewById(R.id.rows);
        ScrollView scroll = v.findViewById(R.id.scroll);

        for (final Row r : data) {
            View row = LayoutInflater.from(a).inflate(R.layout.item_pick, list, false);
            ((TextView) row.findViewById(R.id.title)).setText(r.title);
            TextView sub = row.findViewById(R.id.sub);
            sub.setText(r.sub == null ? "" : r.sub);
            sub.setVisibility(r.sub == null ? View.GONE : View.VISIBLE);
            ImageView icon = row.findViewById(R.id.icon);
            if (r.icon != null) {
                icon.setImageDrawable(r.icon);
                icon.setVisibility(View.VISIBLE);
            } else {
                icon.setVisibility(View.GONE);
            }
            final Runnable fire = () -> {
                if (r.action == null) return;      // information-only row
                d.dismiss();
                try {
                    r.action.run();
                } catch (RuntimeException e) {
                    android.widget.Toast.makeText(a, R.string.not_available, android.widget.Toast.LENGTH_SHORT).show();
                }
            };
            row.setOnClickListener(x -> fire.run());
            // Remote OK / Enter: act on key down so it works with every remote and with the phone remote.
            row.setOnKeyListener((x, keyCode, event) -> {
                if (!isConfirm(keyCode)) return false;
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) fire.run();
                return true;
            });
            list.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (50 * density)));
            View gap = new View(a);
            list.addView(gap, new LinearLayout.LayoutParams(1, (int) (2 * density)));
        }

        d.setContentView(v);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.55f);
            w.setLayout((int) (520 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        // Cap the list height so a long list scrolls instead of running off the screen.
        int max = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.6f);
        int natural = (int) (52 * density) * data.size();
        ViewGroup.LayoutParams lp = scroll.getLayoutParams();
        lp.height = Math.min(max, Math.max((int) (52 * density), natural));
        scroll.setLayoutParams(lp);
        d.show();
        if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
        return d;
    }
}
