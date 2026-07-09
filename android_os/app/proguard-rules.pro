# Keep DTOs / Moshi-annotated classes
-keep class com.getquick.posnative.api.** { *; }
-keepclassmembers class * {
    @com.squareup.moshi.JsonClass *;
}

# Retrofit
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclasseswithmembers class * { @retrofit2.http.* <methods>; }
