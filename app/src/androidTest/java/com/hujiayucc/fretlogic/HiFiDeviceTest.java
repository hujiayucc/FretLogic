package com.hujiayucc.fretlogic;

import android.content.Context;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine;
import com.hujiayucc.fretlogic.core.audio.engine.AudioOutput;
import com.hujiayucc.fretlogic.core.audio.engine.AndroidAudioOutputKt;
import com.hujiayucc.fretlogic.core.audio.hifi.LosslessReader;
import com.hujiayucc.fretlogic.core.audio.hifi.NativeAudio;
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth;
import com.hujiayucc.fretlogic.core.audio.model.AudioOutputMode;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import kotlin.Unit;
import org.junit.Test;
import static org.junit.Assert.*;

public class HiFiDeviceTest {
    @Test public void packagedFlacDecodesExact24BitSamples() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        try (InputStream input = context.getAssets().open("hifi-stereo.flac")) {
            new LosslessReader(input, (format, bytes, count) -> {
                assertEquals(192000, format.getRate());
                assertEquals(AudioBitDepth.PCM24, format.getPcm());
                pcm.write(bytes, 0, count);
                return Unit.INSTANCE;
            }).play();
        }
        byte[] data = pcm.toByteArray();
        assertEquals(1536, data.length);
        for (int i = 0; i < 512; i++) {
            int sample = (data[3*i] & 255) | ((data[3*i+1] & 255) << 8) | (data[3*i+2] << 16);
            assertEquals(i * 1777 - 400000, sample);
        }
        assertTrue(NativeAudio.INSTANCE.speed(-1) < 0);
    }

    @Test public void restoringExclusiveModeDoesNotOpenTheSpeaker() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AndroidGuitarAudioEngine audio = new AndroidGuitarAudioEngine(context);
        try {
            audio.getHiFi().restoreMode(AudioOutputMode.USB);
            assertTrue(audio.getHiFi().getExclusive());
            assertNull(audio.getHiFi().getStatus().getValue().getNegotiated());
            assertFalse(audio.isPlaying().getValue());
        } finally { audio.release(); }
    }

    @Test public void retiringTrackCannotClearReplacementRoute() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AndroidGuitarAudioEngine engine = new AndroidGuitarAudioEngine(context);
        var hifi = engine.getHiFi();
        try (AudioOutput first = hifi.open$audio(48000, true, AudioBitDepth.PCM16)) {
            assertNotNull(first);
            first.play();
            try (AudioOutput second = hifi.open$audio(48000, true, AudioBitDepth.PCM16)) {
                assertNotNull(second);
                second.play();
                first.pause();
                assertNotNull(hifi.getStatus().getValue().getSystemRoutes());
            }
            assertNull(hifi.getStatus().getValue().getSystemRoutes());
        } finally { engine.release(); }
    }

    @Test public void silentPresetStreamsReportLiveRoutesOnlyWhilePlaying() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AndroidGuitarAudioEngine engine = new AndroidGuitarAudioEngine(context);
        try {
            for (int rate : new int[]{44100, 48000, 96000}) {
                AudioBitDepth depth = rate == 44100 ? AudioBitDepth.PCM16 : AudioBitDepth.PCM24;
                try (AudioOutput output = engine.getHiFi().open$audio(rate, true, depth)) {
                    var status = engine.getHiFi().getStatus();
                    assertNull(status.getValue().getSystemRoutes());
                    if (output == null) {
                        assertEquals(com.hujiayucc.fretlogic.core.audio.model.AudioProblem.UNSUPPORTED,
                                status.getValue().getProblem());
                        assertNull(status.getValue().getNegotiated());
                        assertTrue(rate != 44100);
                        continue;
                    }
                    assertEquals(rate, output.getSampleRate());
                    assertEquals(rate + " Hz / " + (depth.getBytes() * 8) + " bit", status.getValue().getNegotiated());
                    output.play();
                    double[] silence = new double[2048];
                    for (int i = 0; i < 80; i++) {
                        output.write(silence, 0, silence.length);
                        if (output.getPlaybackHeadPosition() > 0 && !status.getValue().getSystemRoutes().isEmpty()) break;
                    }
                    assertTrue(output.getPlaybackHeadPosition() > 0);
                    var routes = status.getValue().getSystemRoutes();
                    assertFalse(routes.isEmpty());
                    Log.i("HiFiCheck", "Preset " + rate + " " + depth + " route=" + routes.get(0).getKind());
                    output.pause();
                    assertNull(status.getValue().getSystemRoutes());
                }
            }
        } finally { engine.release(); }
    }

    @Test public void systemOutputAcceptsExactRatesOrReportsUnsupported() throws Exception {
        for (int rate : new int[]{48000, 192000, 384000, 768000}) {
            for (AudioBitDepth depth : new AudioBitDepth[]{AudioBitDepth.PCM16, AudioBitDepth.PCM24,
                    AudioBitDepth.PCM32, AudioBitDepth.FLOAT32}) {
                try (AudioOutput output = AndroidAudioOutputKt.systemOutput(rate, true, depth)) {
                    Log.i("HiFiCheck", rate + " " + depth + " opened=" + (output != null));
                    if (rate == 48000 && depth == AudioBitDepth.PCM16) assertNotNull(output);
                    if (output == null) continue;
                    assertEquals(rate, output.getSampleRate());
                    output.write(new double[2048], 0, 2048);
                    output.play();
                    output.drain();
                    long deadline = android.os.SystemClock.elapsedRealtime() + 1500;
                    while (output.getPlaybackHeadPosition() < 1024 &&
                            android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(10);
                    assertTrue(rate + " " + depth, output.getPlaybackHeadPosition() >= 1024);
                }
            }
        }
    }
}
