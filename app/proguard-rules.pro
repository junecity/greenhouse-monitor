# WebRTC native code looks up Java peers and callback methods by name.
-keep class org.webrtc.** { *; }

# CloudOnboardingScreen uses the provider exception names for account recovery.
-keepnames class com.amplifyframework.** extends java.lang.Throwable
-keepnames class aws.sdk.kotlin.services.cognitoidentityprovider.model.** extends java.lang.Throwable

# WorkManager persists worker class names across app updates.
-keepnames class studio.junecity.greenhouse.** extends androidx.work.ListenableWorker
