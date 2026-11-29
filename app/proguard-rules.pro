# kotlinx.serialization keeps its generated serializers on the annotated classes.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class io.github.ryoko15.shukkinalarm.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.ryoko15.shukkinalarm.** {
    kotlinx.serialization.KSerializer serializer(...);
}
