package com.hujiayucc.fretlogic;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.SystemClock;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine;
import com.hujiayucc.fretlogic.core.audio.engine.AudioOutput;
import com.hujiayucc.fretlogic.core.audio.hifi.UsbProfile;
import com.hujiayucc.fretlogic.core.audio.hifi.UsbSession;
import com.hujiayucc.fretlogic.core.audio.hifi.Wire;
import com.hujiayucc.fretlogic.core.audio.model.AudioOutputStatus;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt in with -e usbDacTest true after granting permission. Only zero-valued integer PCM is sent. */
public class UsbDacDeviceTest {
    private Context context;
    private UsbManager manager;
    private UsbDevice device;

    @Before public void findAuthorizedDac() {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("usbDacTest")));
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        manager = context.getSystemService(UsbManager.class);
        for (UsbDevice d : manager.getDeviceList().values()) {
            if (d.getVendorId() == 0x3302 && d.getProductId() == 0x4383 && "TP55".equals(d.getProductName()))
                device = d;
        }
        assertNotNull("Connect TP55", device);
        assertTrue("Grant USB permission in HiFi settings", manager.hasPermission(device));
    }

    @Test public void tp55NegotiatesStereoPcm() throws Exception {
        UsbDeviceConnection conn = manager.openDevice(device);
        assertNotNull("openDevice", conn);
        UsbSession opened;
        try {
            opened = new UsbSession(conn, device);
        } catch (Exception e) {
            conn.close();
            throw e;
        }
        try (UsbSession session = opened) {
            assertEquals(27, session.getFormats().size());
            for (int[] pair : new int[][]{{44100, 16}, {48000, 16}, {192000, 24}, {384000, 32},
                    {768000, 16}, {768000, 24}, {768000, 32}, {48000, 24}}) {
                UsbProfile selected = null;
                for (UsbProfile p : session.getFormats()) {
                    if (p.getWire() == Wire.PCM && p.getRate() == pair[0] && p.getBits() == pair[1])
                        selected = p;
                }
                assertNotNull("PCM " + pair[0] + "/" + pair[1], selected);
                int block = selected.getRate() / 50;
                int blocks = selected.getRate() >= 192000 ? 30 : 3;
                int frames = block * blocks;
                byte[] silence = new byte[block * selected.getSlot() * 2];
                try (AudioOutput out = session.open(selected, true)) {
                    out.play();
                    for (int i = 0; i < blocks; i++) out.writeBytes(silence, silence.length);
                    out.drain();
                    assertEquals(frames, out.getPlaybackHeadPosition());
                    assertEquals(0, out.getUnderrunCount());
                    Log.i("DacCheck", selected.getDescription() + " silence frames=" + frames);
                }
            }
        }
    }

    @Test public void tp55ConnectAndReconnectThroughApp() throws Exception {
        AndroidGuitarAudioEngine engine = new AndroidGuitarAudioEngine(context);
        try {
            for (int i = 0; i < 2; i++) {
                InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> engine.getHiFi().connect(device));
                long deadline = SystemClock.elapsedRealtime() + 5000;
                AudioOutputStatus status;
                do {
                    Thread.sleep(30);
                    status = engine.getHiFi().getStatus().getValue();
                } while (status.getDevice() == null && status.getProblem() == null &&
                        SystemClock.elapsedRealtime() < deadline);
                assertNull(status.getProblem());
                assertEquals("TP55", status.getDevice());
                assertEquals(27, status.getOptions().size());
                assertFalse(engine.isPlaying().getValue());
                Log.i("DacCheck", "TP55 connected, formats=" + status.getOptions().size());
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(engine::release);
        }
    }
}
