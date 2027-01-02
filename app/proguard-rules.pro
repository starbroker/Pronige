# pronige keeps R8 off by default (isMinifyEnabled = false).
# Add project-specific keep rules here if you ever enable minification.
-dontwarn kotlinx.**

# Keep the accessibility service entry points.
-keep class com.pronige.app.access.PronigeAccessibilityService { *; }

# Belt and braces in case minification is ever switched on (e.g. for an
# F-Droid -1 build): the service entry points, the store that serializes
# app state to JSON, and the data models must survive shrinking.
-keep class com.pronige.app.service.SentinelService { *; }
-keep class com.pronige.app.service.PermissionActor { *; }
-keep class com.pronige.app.service.PronigeTileService { *; }
-keep class com.pronige.app.data.** { *; }
-keep class com.pronige.app.PronigeViewModel { *; }
