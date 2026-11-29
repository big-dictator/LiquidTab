package io.github.offlineglass.hook.adapters.apple_music;

import android.content.Context;
import android.content.om.OverlayIdentifier;
import android.content.om.OverlayManagerTransaction;
import android.os.IBinder;
import android.os.Process;
import android.system.Os;
import android.util.Log;
import java.util.concurrent.TimeUnit;

/** Removes the retired trial overlay once on devices that registered it. */
public final class RetiredAppleMusicIconOverlay {
    private static final String TAG = "LiquidTabAppleMusicCleanup";

    private RetiredAppleMusicIconOverlay() {}

    public static void schedule(Context context) {
        var prefs = context.getSharedPreferences("apple_music_system_icon", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("registered", false)) return;
        Thread worker = new Thread(() -> {
            java.lang.Process child = null;
            try {
                String apk = context.getApplicationInfo().sourceDir.replace("'", "'\"'\"'");
                String command = "CLASSPATH='" + apk + "' /system/bin/app_process /system/bin "
                        + RetiredAppleMusicIconOverlay.class.getName() + " " + Process.myUid();
                child = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
                if (!child.waitFor(20, TimeUnit.SECONDS) || child.exitValue() != 0) {
                    throw new IllegalStateException("Could not remove the trial overlay");
                }
                if (!prefs.edit().remove("registered").commit()) {
                    throw new IllegalStateException("Could not clear the trial overlay marker");
                }
            } catch (Exception error) {
                Log.w(TAG, "Retired trial overlay cleanup failed", error);
            } finally {
                if (child != null) child.destroy();
            }
        }, "LiquidTab-AppleMusicOverlayCleanup");
        worker.setDaemon(true);
        worker.start();
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1 || Os.getuid() != 0) throw new SecurityException("Root cleanup required");
        int user = (int) Class.forName("android.os.UserHandle").getMethod("getUserId", int.class)
                .invoke(null, Integer.parseInt(args[0]));
        OverlayIdentifier overlay = OverlayIdentifier.class.getConstructor(String.class, String.class)
                .newInstance("com.android.shell", "LiquidTabAppleMusicClassicIconU" + user);
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "overlay");
        Class<?> api = Class.forName("android.content.om.IOverlayManager");
        Object manager = Class.forName(api.getName() + "$Stub").getMethod("asInterface", IBinder.class)
                .invoke(null, binder);
        var query = api.getMethod("getOverlayInfoByIdentifier", OverlayIdentifier.class, int.class);
        Object info = query.invoke(manager, overlay, user);
        if (info == null) return;
        Class<?> overlayInfo = info.getClass();
        if (!"com.apple.android.music".equals(overlayInfo.getField("targetPackageName").get(info))
                || !(boolean) overlayInfo.getField("isFabricated").get(info)) {
            throw new SecurityException("Unexpected overlay owner or target");
        }
        Class<?> builderType = Class.forName(OverlayManagerTransaction.class.getName() + "$Builder");
        Object builder = builderType.getConstructor().newInstance();
        builderType.getMethod("unregisterFabricatedOverlay", OverlayIdentifier.class).invoke(builder, overlay);
        api.getMethod("commit", OverlayManagerTransaction.class)
                .invoke(manager, builderType.getMethod("build").invoke(builder));
        if (query.invoke(manager, overlay, user) != null) {
            throw new IllegalStateException("Trial overlay is still registered");
        }
    }
}
