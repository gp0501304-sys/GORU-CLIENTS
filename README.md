# GORU CLIENTS

Android multi-tab browser starter project written in Kotlin.

## Included in this first version
- Multiple tabs, each backed by a WebView.
- Rename a tab by long-pressing it or using the floating panel.
- Floating address panel to open a website and lock/unlock the current tab's saved address.
- Save tab names, URLs, lock flags, and active tab across app restarts.
- Separate WebView profiles when the installed Android System WebView supports AndroidX WebKit MULTI_PROFILE.
- Clear cookies and website storage for the selected profile, then reload that tab.

## Important platform limitation
AndroidX WebKit documents that multi-profile WebViews have separate profile cookies and WebStorage. The app checks MULTI_PROFILE at runtime. If the device's installed Android System WebView does not support it, independent login sessions and profile-scoped clearing cannot be guaranteed.

This first version does not yet clear the HTTP cache per tab. The legacy WebView.clearCache() API is deliberately not used because it can affect other WebViews in the app. A profile-scoped HTTP cache API is available only on newer WebView/library combinations and will be added with a compatible feature check.

## Build
Open the repository in Android Studio, allow Gradle sync, and build the app module. Uses Android Gradle Plugin 8.7.3, Kotlin 2.0.21, compile SDK 35, and AndroidX WebKit 1.17.1.

Application ID: com.goru.clients
