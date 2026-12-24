# R8 full-mode keep rules. Library consumer rules cover Compose, Media3,
# WorkManager, DataStore, OkHttp and Tink (security-crypto migration).
# DailyWorker is instantiated by WorkManager via reflection from its class
# name, so keep it explicitly.
-keep class com.sawtmasr.app.DailyWorker { *; }
-keep class com.sawtmasr.app.PlaybackService { *; }
