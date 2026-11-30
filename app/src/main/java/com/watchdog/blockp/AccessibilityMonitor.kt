package com.watchdog.blockp

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

data class ServiceStatus(
    val componentName: String,
    val packageName: String,
    val label: String,
    val enabledInSettings: Boolean,
    val binderAlive: Boolean
) {
    val stateLabel: String
        get() = when {
            enabledInSettings && binderAlive -> "ACTIVE (Binder Alive)"
            enabledInSettings && !binderAlive -> "MALFUNCTIONING (Binder Dropped)"
            else -> "DISABLED"
        }
}

object AccessibilityMonitor {
    const val TARGET_PACKAGE = "com.blocking.sites"

    fun getEnabledSettingsComponents(context: Context): Set<String> {
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return raw.split(":")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun getBoundServices(context: Context): List<AccessibilityServiceInfo> {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    }

    fun getInstalledAccessibilityServices(context: Context): List<ServiceStatus> {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val pm = context.packageManager
        val enabledInSettings = getEnabledSettingsComponents(context)
        val boundIds = getBoundServices(context).map { it.id }.toSet()

        return am.installedAccessibilityServiceList.map { info ->
            val resolveInfo = info.resolveInfo
            val comp = ComponentName(
                resolveInfo.serviceInfo.packageName,
                resolveInfo.serviceInfo.name
            )
            val flattened = comp.flattenToString()
            val shortFlattened = comp.flattenToShortString()
            val label = try {
                resolveInfo.loadLabel(pm).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                resolveInfo.serviceInfo.packageName
            }
            val isEnabled = enabledInSettings.any {
                it == flattened || it == shortFlattened ||
                    ComponentName.unflattenFromString(it) == comp
            }
            val isBound = boundIds.any {
                it == info.id || it == flattened || it == shortFlattened ||
                    ComponentName.unflattenFromString(it) == comp
            }
            ServiceStatus(
                componentName = flattened,
                packageName = resolveInfo.serviceInfo.packageName,
                label = label,
                enabledInSettings = isEnabled,
                binderAlive = isBound
            )
        }.sortedBy { it.label.lowercase() }
    }

    fun findTargetStatus(context: Context): ServiceStatus? {
        return getInstalledAccessibilityServices(context)
            .firstOrNull { it.packageName == TARGET_PACKAGE }
    }

    fun hasWriteSecureSettings(context: Context): Boolean {
        return context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun toggleViaSecureSettings(context: Context, targetComponent: String): Boolean {
        if (!hasWriteSecureSettings(context)) return false
        val targetComp = ComponentName.unflattenFromString(targetComponent) ?: return false
        val current = getEnabledSettingsComponents(context).toMutableList()
        val withoutTarget = current.filterNot {
            ComponentName.unflattenFromString(it) == targetComp
        }
        val resolver = context.contentResolver
        Settings.Secure.putString(
            resolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            withoutTarget.joinToString(":")
        )
        Thread.sleep(600)
        val restored = withoutTarget + targetComp.flattenToString()
        Settings.Secure.putString(
            resolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            restored.joinToString(":")
        )
        Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        return true
    }
}
