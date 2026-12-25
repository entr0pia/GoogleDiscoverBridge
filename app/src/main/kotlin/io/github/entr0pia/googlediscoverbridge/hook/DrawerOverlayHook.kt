package io.github.entr0pia.googlediscoverbridge.hook

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import io.github.entr0pia.googlediscoverbridge.ModuleEntry
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable

internal object DrawerOverlayHook {
    private const val DRAWER_OVERLAY_SERVICE_CLASS =
        "com.google.android.apps.gsa.nowoverlayservice.DrawerOverlayService"
    private const val APPLICATION_PACKAGE_MANAGER_CLASS =
        "android.app.ApplicationPackageManager"

    private val activeBindPackage = ThreadLocal<String?>()
    private val inPolicyCheck = ThreadLocal<Boolean>()

    fun install(
        module: XposedModule,
        classLoader: ClassLoader,
        processName: String,
    ): Boolean {
        val handles = mutableListOf<XposedInterface.HookHandle>()
        try {
            val serviceClass = classLoader.loadClass(DRAWER_OVERLAY_SERVICE_CLASS)
            val onBindMethod = serviceClass.getDeclaredMethod("onBind", Intent::class.java)
            handles += registerHook(module, onBindMethod, "drawer_overlay_on_bind") { chain ->
                handleOnBind(module, processName, chain)
            }

            val apmClass = classLoader.loadClass(APPLICATION_PACKAGE_MANAGER_CLASS)
            val getAppInfoInt = apmClass.getDeclaredMethod(
                "getApplicationInfo",
                String::class.java,
                Int::class.javaPrimitiveType,
            )
            handles += registerHook(module, getAppInfoInt, "apm_get_app_info_int") { chain ->
                handleGetApplicationInfo(module, processName, chain)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    val getAppInfoFlags = apmClass.getDeclaredMethod(
                        "getApplicationInfo",
                        String::class.java,
                        PackageManager.ApplicationInfoFlags::class.java,
                    )
                    handles += registerHook(
                        module,
                        getAppInfoFlags,
                        "apm_get_app_info_flags",
                    ) { chain ->
                        handleGetApplicationInfo(module, processName, chain)
                    }
                } catch (t: NoSuchMethodException) {
                    module.log(
                        Log.WARN,
                        ModuleEntry.TAG,
                        "event=optional_hook_skipped process=$processName method=getApplicationInfo(ApplicationInfoFlags) reason=${t.javaClass.simpleName}",
                    )
                }
            }

            module.log(
                Log.INFO,
                ModuleEntry.TAG,
                "event=hooks_installed package=${ModuleEntry.TARGET_PACKAGE} process=$processName count=${handles.size}",
            )
            return true
        } catch (t: Throwable) {
            handles.forEach { runCatching { it.unhook() } }
            module.log(
                Log.ERROR,
                ModuleEntry.TAG,
                "event=install_failed package=${ModuleEntry.TARGET_PACKAGE} process=$processName",
                t,
            )
            return false
        }
    }

    private fun registerHook(
        module: XposedModule,
        executable: Executable,
        id: String,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle {
        val builder = module.hook(executable)
            .setPriority(XposedInterface.PRIORITY_DEFAULT)
            .setExceptionMode(XposedInterface.ExceptionMode.DEFAULT)
        if (module.getApiVersion() >= 102) {
            builder.setId(id)
        }
        return builder.intercept(hooker)
    }

    private fun handleOnBind(
        module: XposedModule,
        processName: String,
        chain: XposedInterface.Chain,
    ): Any? {
        val intent = chain.getArg(0) as? Intent
        val callerPkg = intent?.data?.host
        if (callerPkg.isNullOrEmpty()) {
            return chain.proceed()
        }

        val previous = activeBindPackage.get()
        activeBindPackage.set(callerPkg)
        return try {
            val binder = chain.proceed()
            module.log(
                Log.INFO,
                ModuleEntry.TAG,
                "event=on_bind_done process=$processName caller=$callerPkg bound=${binder != null}",
            )
            binder
        } finally {
            if (previous == null) {
                activeBindPackage.remove()
            } else {
                activeBindPackage.set(previous)
            }
        }
    }

    private fun handleGetApplicationInfo(
        module: XposedModule,
        processName: String,
        chain: XposedInterface.Chain,
    ): Any? {
        val targetPkg = activeBindPackage.get() ?: return chain.proceed()
        if (inPolicyCheck.get() == true) {
            return chain.proceed()
        }

        val queryPkg = chain.getArg(0) as? String ?: return chain.proceed()
        if (queryPkg != targetPkg) {
            return chain.proceed()
        }

        val original = chain.proceed() as? ApplicationInfo ?: return null

        val decision = try {
            inPolicyCheck.set(true)
            CallerPolicy.evaluate(
                packageManager = chain.getThisObject() as? PackageManager,
                packageName = queryPkg,
                appInfo = original,
            )
        } finally {
            inPolicyCheck.remove()
        }

        if (!decision.shouldGrantSystemFlag) {
            if (decision == CallerPolicy.Decision.DENY) {
                module.log(
                    Log.INFO,
                    ModuleEntry.TAG,
                    "event=caller_denied process=$processName caller=$queryPkg reason=${decision.reason}",
                )
            }
            return original
        }

        val patched = ApplicationInfo(original)
        patched.flags = patched.flags or ApplicationInfo.FLAG_SYSTEM
        module.log(
            Log.INFO,
            ModuleEntry.TAG,
            "event=caller_allowed process=$processName caller=$queryPkg reason=${decision.reason}",
        )
        return patched
    }
}
