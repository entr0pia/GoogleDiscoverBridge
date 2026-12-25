package io.github.entr0pia.googlediscoverbridge

import android.util.Log
import io.github.entr0pia.googlediscoverbridge.hook.DrawerOverlayHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.util.concurrent.atomic.AtomicBoolean

class ModuleEntry : XposedModule() {
    private val installed = AtomicBoolean(false)

    @Volatile
    private var loadedProcess: String? = null

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        loadedProcess = param.processName
        log(
            Log.INFO,
            TAG,
            "event=module_loaded process=${param.processName} api=${getApiVersion()} framework=${getFrameworkName()}",
        )
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        val process = loadedProcess ?: return
        if (process != TARGET_OVERLAY_PROCESS && process != TARGET_PACKAGE) {
            log(
                Log.DEBUG,
                TAG,
                "event=route_skipped package=${param.packageName} process=$process reason=non_overlay_process",
            )
            return
        }

        if (!installed.compareAndSet(false, true)) {
            log(
                Log.INFO,
                TAG,
                "event=install_skipped package=${param.packageName} process=$process reason=already_installed",
            )
            return
        }

        val ok = DrawerOverlayHook.install(this, param.classLoader, process)
        if (!ok) {
            installed.set(false)
        }
    }

    companion object {
        const val TAG = "GoogleDiscoverBridge"
        const val TARGET_PACKAGE = "com.google.android.googlequicksearchbox"
        const val TARGET_OVERLAY_PROCESS = "com.google.android.googlequicksearchbox:googleapp"
    }
}
