package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Color;
import android.media.tv.TvContract;
import android.media.tv.TvView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Full-screen HDMI (passthrough) viewer. No overlay text so the signal from a mini-PC or other
 * source is clean. Retries the tune a few times for flaky HDMI handshakes. Back returns home.
 */
public class HdmiActivity extends Activity {
    static final String EXTRA_INPUT_ID = "input_id";

    private TvView tv;
    private String inputId;
    private boolean videoShown;
    private int retries;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable retryTune = new Runnable() {
        @Override
        public void run() {
            if (videoShown || isFinishing()) return;
            if (retries < 4) {
                retries++;
                tryTune();
            }
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        inputId = getIntent().getStringExtra(EXTRA_INPUT_ID);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        tv = new TvView(this);
        root.addView(tv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        tv.setCallback(new TvView.TvInputCallback() {
            @Override
            public void onConnectionFailed(String id) {
                handler.removeCallbacks(retryTune);
                handler.postDelayed(retryTune, 1200);
            }

            @Override
            public void onVideoAvailable(String id) {
                videoShown = true;
                handler.removeCallbacks(retryTune);
            }

            @Override
            public void onVideoUnavailable(String id, int reason) {
                videoShown = false;
                handler.removeCallbacks(retryTune);
                handler.postDelayed(retryTune, 2000);
            }
        });
    }

    private void tryTune() {
        if (inputId == null || isFinishing()) return;
        try {
            tv.reset();
            tv.tune(inputId, TvContract.buildChannelUriForPassthroughInput(inputId));
        } catch (RuntimeException ignored) {
            handler.postDelayed(retryTune, 1500);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        videoShown = false;
        retries = 0;
        if (inputId == null) {
            finish();
            return;
        }
        tryTune();
        handler.postDelayed(retryTune, 6000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(retryTune);
        try {
            tv.reset();
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_HOME) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
