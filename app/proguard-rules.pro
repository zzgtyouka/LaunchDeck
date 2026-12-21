# Shizuku 按类名反射加载后台服务，服务类和 AIDL 接口不能被缩减或改名。
-keep class com.gregg.launchdeck.shell.** { *; }

# Shizuku 库自身的反射入口。
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**