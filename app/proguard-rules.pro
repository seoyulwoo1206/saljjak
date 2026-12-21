# 릴리스 빌드에서 모든 android.util.Log 호출을 제거해 메시지 내용이 Logcat에 남지 않도록 한다.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
    public static int println(...);
    public static boolean isLoggable(...);
}

# SQLCipher는 JNI에서 Java 클래스를 이름으로 찾는다.
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.database.sqlcipher.** { *; }

# 스택트레이스에 소스 파일 이름을 남기지 않는다.
-renamesourcefileattribute SourceFile
