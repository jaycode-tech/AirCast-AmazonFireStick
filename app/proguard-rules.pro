# Keep jUPnP / UPnP service annotations & reflection classes
-keep class org.jupnp.** { *; }
-dontwarn org.jupnp.**

# Keep AirPlay JNI callback methods invoked from C++
-keep class com.aircast.firetv.airplay.AirPlayCallback { *; }
-keepclassmembers class com.aircast.firetv.airplay.AirPlayManager {
    native <methods>;
}
