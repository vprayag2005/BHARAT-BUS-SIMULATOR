# ProGuard / R8 rules for Bharat Bus Simulator (Thrissur Edition)
# Optimizes DEX startup size & ART JIT/AOT performance while preserving Compose, ViewModels, and GL/reflection hooks.

-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod

# Keep MainActivity and ViewModels instantiated by AndroidX Lifecycle
-keep public class com.bharatbussim.game.MainActivity { *; }
-keep class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}

# Keep GLES 3.0 & OpenGL renderer classes and callbacks
-keep class com.bharatbussim.game.ui.ThrissurGlWorldRenderer { *; }
-keep class com.bharatbussim.game.scenery.GlShaderProgramCache { *; }
-keep class com.bharatbussim.game.scenery.StartupProfiler { *; }

# Keep AndroidX Compose runtime stability annotations & state classes
-keep class com.bharatbussim.game.viewmodel.SimUiState { *; }
-keep class com.bharatbussim.game.model.** { *; }

# Avoid warnings for optional JVM management classes referenced safely inside try/catch in StartupProfiler
-dontwarn java.lang.management.**
-dontwarn javax.management.**
