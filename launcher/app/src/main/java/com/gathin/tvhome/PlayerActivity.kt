package com.gathin.tvhome

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Plays a file from YOUR Jellyfin server. First tries the original file, then a converted (HLS) stream. */
class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private var triedHls = false
    private var direct = ""
    private var hls = ""
    private var resumeMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val server = intent.getStringExtra("server") ?: ""
        val token = intent.getStringExtra("token") ?: ""
        val id = intent.getStringExtra("id") ?: ""
        resumeMs = intent.getLongExtra("resume", 0L)

        direct = server + "/Videos/" + id + "/stream?static=true&MediaSourceId=" + id + "&api_key=" + token
        hls = server + "/Videos/" + id + "/master.m3u8?MediaSourceId=" + id +
            "&VideoCodec=h264&AudioCodec=aac,mp3&TranscodingMaxAudioChannels=2&VideoBitrate=8000000" +
            "&DeviceId=alveon-tv-app&api_key=" + token

        view = PlayerView(this)
        view.setBackgroundColor(Color.BLACK)
        view.isFocusable = true
        view.controllerShowTimeoutMs = 4000
        setContentView(view)
        view.requestFocus()

        start(direct, false)
    }

    private fun start(url: String, isHls: Boolean) {
        player?.release()
        val p = ExoPlayer.Builder(this).build()
        player = p
        view.player = p

        val builder = MediaItem.Builder().setUri(url)
        if (isHls) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        p.setMediaItem(builder.build())
        if (resumeMs > 0L && !isHls) p.seekTo(resumeMs)

        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (!triedHls) {
                    triedHls = true
                    Toast.makeText(this@PlayerActivity, "Converting the video for this TV...", Toast.LENGTH_SHORT).show()
                    start(hls, true)
                } else {
                    Toast.makeText(this@PlayerActivity, "This video cannot be played.", Toast.LENGTH_LONG).show()
                }
            }
        })
        p.prepare()
        p.playWhenReady = true
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
