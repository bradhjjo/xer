# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.jeffarese.rexmobile.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.jeffarese.rexmobile.**$$serializer { *; }
# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# ML Kit (the pairing-code scanner) finds its components by reflection: ComponentDiscovery makes each
# registrar the manifest names with its no-argument constructor. Without this, R8 drops the constructor,
# ML Kit starts with no components, and GmsBarcodeScanning.getClient fails with a NullPointerException.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
# ONNX Runtime resolves Java classes and members by name from native code.
-keep class ai.onnxruntime.** { *; }
