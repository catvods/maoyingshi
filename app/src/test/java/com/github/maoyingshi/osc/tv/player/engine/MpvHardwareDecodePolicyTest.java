package com.github.maoyingshi.osc.tv.player.engine;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28, application = MpvHardwareDecodePolicyTest.TestApp.class)
public final class MpvHardwareDecodePolicyTest {
    public static class TestApp extends com.github.maoyingshi.osc.tv.App {
        @Override public void onCreate() { com.github.catvod.Init.set(this); }
    }

    // 上游 830944a4：终端解码恢复失败（ERROR_VIDEO_DECODE_RECOVERY）应显示本地化解码失败文案。
    @Test public void exhaustedInitialVideoRecoveryUsesLocalizedDecodeFailure() throws Exception {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        var singleton = type.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        var engine = (MpvPlayerEngine) type.getMethod("allocateInstance", Class.class)
                .invoke(singleton.get(null), MpvPlayerEngine.class);
        var error = new androidx.media3.common.PlaybackException("MPV_VIDEO_DECODE_RECOVERY: NO_VIDEO_OUTPUT",
                null, androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED);
        assertEquals(com.github.maoyingshi.osc.tv.utils.ResUtil.getString(
                com.github.maoyingshi.osc.tv.R.string.error_play_mpv_decode_failed), engine.getErrorMessage(error));
    }

    @Test
    public void hardwareModeDisablesAutomaticSoftwareFallback() {
        assertEquals("hwdec-software-fallback",
                MpvPlayerEngine.HWDEC_SOFTWARE_FALLBACK_OPTION);
        assertEquals("no", MpvPlayerEngine.hardwareDecodeSoftwareFallbackOption(PlayerEngine.HARD));
    }

    @Test
    public void explicitSoftwareModeAllowsSoftwareDecoder() {
        assertEquals("yes", MpvPlayerEngine.hardwareDecodeSoftwareFallbackOption(PlayerEngine.SOFT));
    }
}
