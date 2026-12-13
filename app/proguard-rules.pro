-keep class io.github.offlineglass.hook.HookEntry { *; }
-keep class !io.github.offlineglass.hook.adapters.systemui.**,!io.github.offlineglass.hook.adapters.bilibili_island.**,io.github.offlineglass.hook.** { *; }
-keep class io.github.offlineglass.config.SettingsProvider { *; }
-keepattributes *Annotation*
-keep class io.github.offlineglass.hook.ModernHookEntry { public <init>(); *; }

-keep class io.github.offlineglass.hook.adapters.mi_home.HomeRootHost { public static void main(java.lang.String[]); }
