# JNI_OnLoad resolves app.yinxiang.darkroom.NativeEngine by name and binds
# its methods with RegisterNatives, so the class and method names must survive R8.
-keep class app.yinxiang.darkroom.NativeEngine { *; }
