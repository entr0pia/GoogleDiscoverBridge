package io.github.entr0pia.googlediscoverbridge.hook

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

internal object CallerPolicy {
    private const val SYSTEM_FLAGS_MASK =
        ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP

    enum class Decision(val reason: String, val shouldGrantSystemFlag: Boolean) {
        ALREADY_SYSTEM("already_system", false),
        ALLOW_DEBUGGABLE_BRIDGE("debuggable_bridge", true),
        ALLOW_HOME_LAUNCHER("home_launcher", true),
        DENY("not_eligible", false),
    }

    fun evaluate(
        packageManager: PackageManager?,
        packageName: String,
        appInfo: ApplicationInfo,
    ): Decision {
        if ((appInfo.flags and SYSTEM_FLAGS_MASK) != 0) {
            return Decision.ALREADY_SYSTEM
        }
        if ((appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            return Decision.ALLOW_DEBUGGABLE_BRIDGE
        }
        if (packageManager != null && isHomeLauncher(packageManager, packageName)) {
            return Decision.ALLOW_HOME_LAUNCHER
        }
        return Decision.DENY
    }

    @Suppress("DEPRECATION")
    private fun isHomeLauncher(
        packageManager: PackageManager,
        packageName: String,
    ): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .setPackage(packageName)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                packageManager.queryIntentActivities(intent, 0)
            }
            resolved.isNotEmpty()
        } catch (_: Throwable) {
            false
        }
    }
}
