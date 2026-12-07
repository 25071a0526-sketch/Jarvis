-keepclasseswithmembernames class * {
    native <methods>;
}

-keep class com.jarvis.whisper.** { *; }
-keep class com.jarvis.llama.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.rementia.openwakeword.** { *; }
-keep class ai.onnxruntime.** { *; }
-keep class com.jarvis.assistant.engine.** { *; }
-keep class com.jarvis.assistant.accessibility.JarvisAccessibilityService { *; }
-keep class com.jarvis.assistant.wake.WakeWordService { *; }

# Keep AndroidX / Compose / Coroutines annotations & Parcelables referenced by R8
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn javax.lang.model.element.Modifier
-keep class androidx.tracing.** { *; }
-keep class kotlin.LazyKt { *; }
-keep class kotlin.Lazy { *; }
-keep class com.jarvis.assistant.** { *; }
-keep class androidx.test.** { *; }
-keep class androidx.compose.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.activity.ComponentActivity { *; }
-keep class com.google.common.util.concurrent.** { *; }
-keep class org.junit.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**
