package com.example.nes

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build

class AudioOutputEngine(private val lowLatency: Boolean) {
  private var audioTrack: AudioTrack? = null
  private var isPlaying = false

  fun start() {
    if (audioTrack != null) return
    val minBufferBytes =
      AudioTrack.getMinBufferSize(
        Apu2A03.SAMPLE_RATE,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    val targetBytes =
      if (lowLatency) {
        maxOf(minBufferBytes, 735 * 2 * 3)
      } else {
        maxOf(minBufferBytes * 2, 735 * 2 * 6)
      }

    val attributes =
      AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    val format =
      AudioFormat.Builder()
        .setSampleRate(Apu2A03.SAMPLE_RATE)
        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .build()

    val builder =
      AudioTrack.Builder()
        .setAudioAttributes(attributes)
        .setAudioFormat(format)
        .setBufferSizeInBytes(targetBytes)
        .setTransferMode(AudioTrack.MODE_STREAM)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && lowLatency) {
      builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
    }

    runCatching {
      val track = builder.build()
      track.play()
      audioTrack = track
      isPlaying = true
    }
  }

  fun writeSamples(samples: ShortArray, count: Int) {
    val track = audioTrack ?: return
    if (!isPlaying || count <= 0) return
    track.write(samples, 0, count, AudioTrack.WRITE_NON_BLOCKING)
  }

  fun pause() {
    isPlaying = false
    runCatching { audioTrack?.pause() }
  }

  fun resume() {
    val track = audioTrack
    if (track == null) {
      start()
    } else {
      runCatching {
        track.play()
        isPlaying = true
      }
    }
  }

  fun release() {
    isPlaying = false
    runCatching {
      audioTrack?.stop()
      audioTrack?.release()
    }
    audioTrack = null
  }
}
