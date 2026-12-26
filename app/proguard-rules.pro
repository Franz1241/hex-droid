# libhexspeech, libhexnpu and libhexenglish resolve these classes and methods by their JNI names.
-keep class com.hex.droid.speech.Whisper {
    native <methods>;
}
-keep class com.hex.droid.speech.WhisperNpu {
    native <methods>;
}
-keep class com.hex.droid.speech.Parakeet {
    native <methods>;
}
# libhexspeech calls this one back by its name.
-keep class com.hex.droid.speech.LanguageRule {
    int choose(float[], int);
}

# Drop diagnostic calls from managed release code, including dependencies.
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int) return false;
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
    public static int println(...);
}
