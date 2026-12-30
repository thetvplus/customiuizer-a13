package tv.withaibuild.customiuizer.mods.catalog

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.CombinedVibration
import android.os.IBinder
import android.os.VibrationAttributes
import android.view.SurfaceControl
import android.view.View
import tv.withaibuild.customiuizer.mods.utils.AnyOfRequirement
import tv.withaibuild.customiuizer.mods.utils.Criticality
import tv.withaibuild.customiuizer.mods.utils.HookOperation
import tv.withaibuild.customiuizer.mods.diagnostics.DiagnosticIds
import tv.withaibuild.customiuizer.mods.utils.HookTargetResolver
import tv.withaibuild.customiuizer.mods.utils.HookTargetContract
import tv.withaibuild.customiuizer.mods.utils.HookTargetSpec
import tv.withaibuild.customiuizer.mods.utils.SingleTargetRequirement

/**
 * Typed target contracts for the first catalog expansion batch.
 *
 * Each contract is derived from the real `ModuleHelper` calls in the legacy
 * installer. They are used by [tv.withaibuild.customiuizer.mods.utils.HookTargetResolver]
 * for compatibility probing and by [tv.withaibuild.customiuizer.mods.utils.HookInstaller]
 * for real install evidence.
 */
object CatalogContracts {

    private val INT = Int::class.javaPrimitiveType!!
    private val BOOLEAN = Boolean::class.javaPrimitiveType!!
    private val LONG = Long::class.javaPrimitiveType!!
    private val STRING = String::class.java
    private val BUNDLE = Bundle::class.java

    val screenDimTime: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "screenDimTime",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PowerManagerService.readConfigurationLocked",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.power.PowerManagerService",
                    memberName = "readConfigurationLocked",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    val firstVolumePress: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "firstVolumePress",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.VolumeController.suppressAdjustment",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.audio.AudioService\$VolumeController",
                    memberName = "suppressAdjustment",
                    parameterTypes = listOf(INT, INT, BOOLEAN)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.VolumeController.mController",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.audio.AudioService\$VolumeController",
                    memberName = "mController"
                )
            )
        )
    )
    }

    val networkIndicatorWifi: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "networkIndicatorWifi",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "StatusBarWifiView.applyWifiState",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.systemui.statusbar.StatusBarWifiView",
                    memberName = "applyWifiState"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "StatusBarWifiView.mWifiActivityView",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.systemui.statusbar.StatusBarWifiView",
                    memberName = "mWifiActivityView"
                )
            )
        )
    )
    }

    val muteVisibleNotifications: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "muteVisibleNotifications",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NotificationAlertController.buzzBeepBlink",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.systemui.statusbar.notification.policy.NotificationAlertController",
                    memberName = "buzzBeepBlink"
                )
            )
        )
    )
    }

    val hideLauncherTitles: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "hideLauncherTitles",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ItemIcon.onFinishInflate",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.home.launcher.ItemIcon",
                    memberName = "onFinishInflate",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    fun fixAppInfoLaunch(shortcutItem: Class<*>?, allowLegacy: Boolean): HookTargetContract? {
        val candidates = buildList {
            if (shortcutItem != null) add(
                HookTargetSpec(
                    id = "ShortcutMenuManager.startAppDetailsActivity",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.home.launcher.shortcuts.ShortcutMenuManager",
                    memberName = "startAppDetailsActivity",
                    parameterTypes = listOf(shortcutItem, View::class.java)
                )
            )
            if (allowLegacy) add(
                HookTargetSpec(
                    id = "Utilities.startDetailsActivityForInfo",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.miui.home.launcher.util.Utilities",
                    memberName = "startDetailsActivityForInfo"
                )
            )
        }
        if (candidates.isEmpty()) return null
        return HookTargetContract(
            featureId = "fixAppInfoLaunch",
            requirements = listOf(AnyOfRequirement(candidates, id = "fixAppInfoLaunch.launcher"))
        )
    }

    // Catalog expansion batch 2: system_server
    val volumeSteps: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "volumeSteps",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.createStreamStates",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.audio.AudioService",
                    memberName = "createStreamStates",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    val toastTime: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "toastTime",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NotificationManagerService.scheduleDurationReachedLocked",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.notification.NotificationManagerService",
                    memberName = "scheduleDurationReachedLocked"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayPolicy.adjustWindowParamsLw",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.DisplayPolicy",
                    memberName = "adjustWindowParamsLw"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AccessibilityManager.getRecommendedTimeoutMillis",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.view.accessibility.AccessibilityManager",
                    memberName = "getRecommendedTimeoutMillis",
                    parameterTypes = listOf(INT, INT)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NotificationManagerService.mAccessibilityManager",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.notification.NotificationManagerService",
                    memberName = "mAccessibilityManager"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayPolicy.mAccessibilityManager",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.wm.DisplayPolicy",
                    memberName = "mAccessibilityManager"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WindowManager.LayoutParams.hideTimeoutMilliseconds",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "android.view.WindowManager\$LayoutParams",
                    memberName = "hideTimeoutMilliseconds"
                )
            )
        )
    )
    }

    val hideProximityWarning: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "hideProximityWarning",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiScreenOnProximityLock.showHint",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.policy.MiuiScreenOnProximityLock",
                    memberName = "showHint",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiScreenOnProximityLock.prepareHintWindow",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.policy.MiuiScreenOnProximityLock",
                    memberName = "prepareHintWindow",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    val clearAllTasks: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "clearAllTasks",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WindowProcessUtils.getPerceptibleRecentAppList",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.WindowProcessUtils",
                    memberName = "getPerceptibleRecentAppList"
                )
            )
        )
    )
    }

    // Catalog expansion batch 2: SystemUI
    val hideDismissView: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "hideDismissView",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiNotificationPanelViewController.updateDismissView",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.systemui.statusbar.phone.MiuiNotificationPanelViewController",
                    memberName = "updateDismissView",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    val hideLockScreenHint: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "hideLockScreenHint",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "KeyguardIndicationRotateTextViewController.hasIndicationsExceptResting",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.systemui.keyguard.KeyguardIndicationRotateTextViewController",
                    memberName = "hasIndicationsExceptResting",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    // Catalog expansion batch 2: Launcher
    val folderColumns: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "folderColumns",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "Folder.onFinishInflate",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.home.launcher.Folder",
                    memberName = "onFinishInflate",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "Folder.onLayout",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.miui.home.launcher.Folder",
                    memberName = "onLayout"
                )
            ),
            AnyOfRequirement(
                candidates = listOf(
                    HookTargetSpec(
                        id = "Folder.updateViewsLayout",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.miui.home.launcher.Folder",
                        memberName = "updateViewsLayout"
                    ),
                    HookTargetSpec(
                        id = "Folder.resetViewsLayoutParams",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.miui.home.launcher.Folder",
                        memberName = "resetViewsLayoutParams"
                    )
                ),
                criticality = Criticality.OPTIONAL,
                id = "Folder.layoutUpdate"
            )
        )
    )
    }

    val titleTopMargin: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "titleTopMargin",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ItemIcon.onFinishInflate.titleTopMargin",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.home.launcher.ItemIcon",
                    memberName = "onFinishInflate",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    // Catalog expansion batch 3: system_server
    val noLightUpOnCharge: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noLightUpOnCharge",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PowerManagerService.wakePowerGroupLocked",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.power.PowerManagerService",
                    memberName = "wakePowerGroupLocked"
                )
            )
        )
    )
    }

    val allRotations: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "allRotations",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayRotation.<init>",
                    operation = HookOperation.ALL_CONSTRUCTORS,
                    className = "com.android.server.wm.DisplayRotation",
                    memberName = "<init>"
                )
            )
        )
    )
    }

    // Catalog expansion batch 3: SystemUI
    val noNetworkSpeedSeparator: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noNetworkSpeedSeparator",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NetworkSpeedSplitter.onClockVisibilityChanged",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.systemui.statusbar.views.NetworkSpeedSplitter",
                    memberName = "onClockVisibilityChanged",
                    parameterTypes = listOf(INT)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NetworkSpeedSplitter.onNetworkSpeedVisibilityChanged",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.systemui.statusbar.views.NetworkSpeedSplitter",
                    memberName = "onNetworkSpeedVisibilityChanged",
                    parameterTypes = listOf(INT)
                )
            )
        )
    )
    }

    val hideIconsClock: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "hideIconsClock",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiCollapsedStatusBarFragment.showClock",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment",
                    memberName = "showClock",
                    parameterTypes = listOf(BOOLEAN)
                )
            )
        )
    )
    }

    // Catalog expansion batch 3: Launcher
    val noUnlockAnimation: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noUnlockAnimation",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiSettingsUtils.isSystemAnimationOpen",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.launcher.utils.MiuiSettingsUtils",
                    memberName = "isSystemAnimationOpen",
                    parameterTypes = listOf(Context::class.java, BOOLEAN)
                )
            )
        )
    )
    }

    // Catalog expansion batch 4: SystemUI screenshot
    val tempHideOverlaySystemUI: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "tempHideOverlaySystemUI",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PipTaskOrganizer.onTaskAppeared",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.wm.shell.pip.PipTaskOrganizer",
                    memberName = "onTaskAppeared",
                    parameterTypes = listOf(ActivityManager.RunningTaskInfo::class.java, SurfaceControl::class.java)
                )
            )
        )
    )
    }

    val hideStatusBarBeforeScreenshot: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "hideStatusBarBeforeScreenshot",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiCollapsedStatusBarFragment.initMiuiViewsOnViewCreated",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment",
                    memberName = "initMiuiViewsOnViewCreated",
                    parameterTypes = listOf(View::class.java)
                )
            )
        )
    )
    }

    val hideNavBarBeforeScreenshot: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "hideNavBarBeforeScreenshot",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NavigationBar.onInit",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.systemui.navigationbar.NavigationBar",
                    memberName = "onInit"
                )
            )
        )
    )
    }

    val cleanShareMenu: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "cleanShareMenu",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ResolverActivityRunner.run",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "miui.securityspace.XSpaceResolverActivityHelper.ResolverActivityRunner",
                    memberName = "run"
                )
            )
        )
    )
    }

    val cleanShareMenuService: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "cleanShareMenuService",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ComputerEngine.queryIntentActivitiesInternal",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.pm.ComputerEngine",
                    memberName = "queryIntentActivitiesInternal"
                )
            )
        )
    )
    }

    val cleanOpenWithMenu: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "cleanOpenWithMenu",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ResolverActivityRunner.run",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "miui.securityspace.XSpaceResolverActivityHelper.ResolverActivityRunner",
                    memberName = "run"
                )
            )
        )
    )
    }

    val cleanOpenWithMenuService: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "cleanOpenWithMenuService",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ComputerEngine.queryIntentActivitiesInternal",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.pm.ComputerEngine",
                    memberName = "queryIntentActivitiesInternal"
                )
            )
        )
    )
    }

    val chargingInfo: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "chargingInfo",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ChargeUtils.getChargingHintText",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.keyguard.charge.ChargeUtils",
                    memberName = "getChargingHintText"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "KeyguardIndicationTextView.constructors",
                    operation = HookOperation.ALL_CONSTRUCTORS,
                    className = "com.android.systemui.statusbar.phone.KeyguardIndicationTextView"
                )
            )
        )
    )
    }

    val setLockscreenWallpaper: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "setLockscreenWallpaper",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WallpaperManagerService.setWallpaper",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wallpaper.WallpaperManagerService",
                    memberName = "setWallpaper"
                )
            )
        )
    )
    }

    val noVersionCheck: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noVersionCheck",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PackageManagerServiceUtils.checkDowngrade",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.pm.PackageManagerServiceUtils",
                    memberName = "checkDowngrade"
                )
            )
        )
    )
    }

    val removeActStartConfirm: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "removeActStartConfirm",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "SecurityManagerService.checkAllowStartActivity",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.miui.server.SecurityManagerService",
                    memberName = "checkAllowStartActivity"
                )
            )
        )
    )
    }

    val forceClose: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "forceClose",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "BaseMiuiPhoneWindowManager.constructors",
                    operation = HookOperation.ALL_CONSTRUCTORS,
                    className = "com.android.server.policy.BaseMiuiPhoneWindowManager"
                )
            )
        )
    )
    }

    val disableSystemIntegrity: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "disableSystemIntegrity",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ApkSignatureVerifier.getMinimumSignatureSchemeVersionForTargetSdk",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.util.apk.ApkSignatureVerifier",
                    memberName = "getMinimumSignatureSchemeVersionForTargetSdk",
                    parameterTypes = listOf(INT)
                )
            )
        )
    )
    }

    val orientationLock: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "orientationLock",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayRotation.rotationForOrientation",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.DisplayRotation",
                    memberName = "rotationForOrientation"
                )
            )
        )
    )
    }

    val noDucking: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noDucking",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "FocusRequester.frameworkHandleFocusLoss",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.audio.FocusRequester",
                    memberName = "frameworkHandleFocusLoss"
                )
            )
        )
    )
    }

    val disable72hStrongAuth: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "disable72hStrongAuth",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "LockSettingsStrongAuth.rescheduleStrongAuthTimeoutAlarm",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.locksettings.LockSettingsStrongAuth",
                    memberName = "rescheduleStrongAuthTimeoutAlarm",
                    parameterTypes = listOf(LONG, INT)
                )
            )
        )
    )
    }

    val disableAnyNotificationBlock: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "disableAnyNotificationBlock",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NotificationChannel.isBlockable",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.app.NotificationChannel",
                    memberName = "isBlockable",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NotificationChannel.setBlockable",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.app.NotificationChannel",
                    memberName = "setBlockable",
                    parameterTypes = listOf(BOOLEAN)
                )
            )
        )
    )
    }

    val enhancedSecurity: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "enhancedSecurity",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PhoneWindowManager.interceptPowerKeyDown",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.policy.PhoneWindowManager",
                    memberName = "interceptPowerKeyDown"
                ),
                criticality = Criticality.OPTIONAL
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PhoneWindowManager.powerLongPress",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.policy.PhoneWindowManager",
                    memberName = "powerLongPress"
                ),
                criticality = Criticality.OPTIONAL
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PhoneWindowManager.showGlobalActions",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.policy.PhoneWindowManager",
                    memberName = "showGlobalActions",
                    parameterTypes = emptyList()
                ),
                criticality = Criticality.OPTIONAL
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PhoneWindowManager.showGlobalActionsInternal",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.policy.PhoneWindowManager",
                    memberName = "showGlobalActionsInternal",
                    parameterTypes = emptyList()
                ),
                criticality = Criticality.OPTIONAL
            )
        )
    )
    }

    val appLock: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "appLock",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "SecurityManagerService.removeAccessControlPassLocked",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.miui.server.SecurityManagerService",
                    memberName = "removeAccessControlPassLocked"
                )
            )
        )
    )
    }

    val skipAppLock: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "skipAppLock",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AccessController.skipActivity",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.miui.server.AccessController",
                    memberName = "skipActivity"
                )
            )
        )
    )
    }

    val noCallInterruption: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noCallInterruption",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.requestAudioFocus",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.audio.AudioService",
                    memberName = "requestAudioFocus"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "TelephonyRegistry.Record.matchTelephonyCallbackEvent",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.TelephonyRegistry\$Record",
                    memberName = "matchTelephonyCallbackEvent",
                    parameterTypes = listOf(INT)
                )
            )
        )
    )
    }

    val removeSecure: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "removeSecure",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WindowState.isSecureLocked",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.WindowState",
                    memberName = "isSecureLocked",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WindowSurfaceController.setSecure",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.WindowSurfaceController",
                    memberName = "setSecure",
                    parameterTypes = listOf(BOOLEAN)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WindowSurfaceController.constructors",
                    operation = HookOperation.ALL_CONSTRUCTORS,
                    className = "com.android.server.wm.WindowSurfaceController"
                )
            )
        )
    )
    }

    val noSignatureVerify: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noSignatureVerify",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "SigningDetails.checkCapability",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "android.content.pm.SigningDetails",
                    memberName = "checkCapability"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "StrictJarVerifier.constructors",
                    operation = HookOperation.ALL_CONSTRUCTORS,
                    className = "android.util.jar.StrictJarVerifier"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "StrictJarVerifier.verifyMessageDigest",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "android.util.jar.StrictJarVerifier",
                    memberName = "verifyMessageDigest"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "StrictJarVerifier.verify",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "android.util.jar.StrictJarVerifier",
                    memberName = "verify"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PackageManagerServiceUtils.verifySignatures",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.pm.PackageManagerServiceUtils",
                    memberName = "verifySignatures"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "InstallPackageHelper.doesSignatureMatchForPermissions",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.pm.InstallPackageHelper",
                    memberName = "doesSignatureMatchForPermissions"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "InstallPackageHelper.cannotInstallWithBadPermissionGroups",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.pm.InstallPackageHelper",
                    memberName = "cannotInstallWithBadPermissionGroups"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PermissionManagerServiceImpl.shouldGrantPermissionBySignature",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.pm.permission.PermissionManagerServiceImpl",
                    memberName = "shouldGrantPermissionBySignature"
                )
            )
        )
    )
    }

    val noDarkForce: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noDarkForce",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "UiModeManagerService.setForceDark",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.UiModeManagerService",
                    memberName = "setForceDark",
                    parameterTypes = listOf(Context::class.java)
                ),
                criticality = Criticality.OPTIONAL
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "SecurityManagerService.getAppDarkModeForUser",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.server.SecurityManagerService",
                    memberName = "getAppDarkModeForUser",
                    parameterTypes = listOf(STRING, INT)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DarkModeAppSettingsInfo.getOverrideEnableValue",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.DarkModeAppSettingsInfo",
                    memberName = "getOverrideEnableValue",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }

    val stickyFloatingWindows: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "stickyFloatingWindows",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityStarterInjector.modifyLaunchActivityOptionIfNeed",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.ActivityStarterInjector",
                    memberName = "modifyLaunchActivityOptionIfNeed"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityTaskSupervisor.startActivityFromRecents",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.ActivityTaskSupervisor",
                    memberName = "startActivityFromRecents"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiFreeFormGesturePointerEventListener.startFullScreenFromFreeFormAnimation",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.MiuiFreeFormGesturePointerEventListener",
                    memberName = "startFullScreenFromFreeFormAnimation"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiFreeFormGesturePointerEventListener.startFullScreenFromSmallAnimation",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.MiuiFreeFormGesturePointerEventListener",
                    memberName = "startFullScreenFromSmallAnimation"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiFreeFormWindowMotionHelper.startGestureAnimation",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.MiuiFreeFormWindowMotionHelper",
                    memberName = "startGestureAnimation"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiFreeFormWindowController.startContentAnimation",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.MiuiFreeFormWindowController",
                    memberName = "startContentAnimation"
                )
            ),
            AnyOfRequirement(
                candidates = listOf(
                    HookTargetSpec(
                        id = "MiuiFreeFormGestureController.notifyFullScreenWidnowModeStart",
                        operation = HookOperation.ALL_METHODS_BY_NAME,
                        className = "com.android.server.wm.MiuiFreeFormGestureController",
                        memberName = "notifyFullScreenWidnowModeStart"
                    ),
                    HookTargetSpec(
                        id = "MiuiFreeFormGestureController.notifyFullScreenWindowModeStart",
                        operation = HookOperation.ALL_METHODS_BY_NAME,
                        className = "com.android.server.wm.MiuiFreeFormGestureController",
                        memberName = "notifyFullScreenWindowModeStart"
                    )
                ),
                id = "MiuiFreeFormGestureController.fullscreen"
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityTaskManagerService.launchSmallFreeFormWindow",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.wm.ActivityTaskManagerService",
                    memberName = "launchSmallFreeFormWindow"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityTaskManagerService.onSystemReady",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.ActivityTaskManagerService",
                    memberName = "onSystemReady"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityTaskManagerService.resizeTask",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.ActivityTaskManagerService",
                    memberName = "resizeTask",
                    parameterTypes = listOf(INT, Rect::class.java, INT)
                )
            )
        )
    )
    }

    val screenAnim: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "screenAnim",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayPowerController.initialize",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.display.DisplayPowerController",
                    memberName = "initialize",
                    parameterTypes = listOf(INT)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayPowerController.mColorFadeEnabled",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.display.DisplayPowerController",
                    memberName = "mColorFadeEnabled"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayPowerController.mColorFadeFadesConfig",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.display.DisplayPowerController",
                    memberName = "mColorFadeFadesConfig"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "DisplayPowerController.mColorFadeOffAnimator",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.display.DisplayPowerController",
                    memberName = "mColorFadeOffAnimator"
                )
            )
        )
    )
    }

    val rotationAnimation: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) {
        val factoryClass = "com.android.server.wm.ScreenRotationAnimationImpl"
        val quarterTurn = List(4) { INT }
        HookTargetContract(
            featureId = "rotationAnimation",
            requirements = listOf(
                "createRotation180Enter" to emptyList(),
                "createRotation180Exit" to emptyList(),
                "createRotationEnterAnimation" to quarterTurn,
                "createRotationExitAnimation" to quarterTurn
            ).map { (name, parameters) ->
                SingleTargetRequirement(HookTargetSpec(
                    id = "ScreenRotationAnimationImpl.$name",
                    operation = HookOperation.EXACT_METHOD,
                    className = factoryClass,
                    memberName = name,
                    parameterTypes = parameters
                ))
            } + SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AppTransitionInjector.QUART_EASE_OUT_INTERPOLATOR",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.wm.AppTransitionInjector",
                    memberName = "QUART_EASE_OUT_INTERPOLATOR"
                ),
                criticality = Criticality.OPTIONAL
            )
        )
    }

    val notificationVolume: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "notificationVolume",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.updateStreamVolumeAlias",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.audio.AudioService",
                    memberName = "updateStreamVolumeAlias",
                    parameterTypes = listOf(BOOLEAN, STRING)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.mStreamVolumeAlias",
                    operation = HookOperation.FIELD_RESOLUTION,
                    className = "com.android.server.audio.AudioService",
                    memberName = "mStreamVolumeAlias"
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.shouldZenMuteStream",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.audio.AudioService",
                    memberName = "shouldZenMuteStream",
                    parameterTypes = listOf(INT)
                ),
                criticality = Criticality.OPTIONAL
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "AudioService.VolumeStreamState.readSettings",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.audio.AudioService\$VolumeStreamState",
                    memberName = "readSettings",
                    parameterTypes = emptyList()
                ),
                criticality = Criticality.OPTIONAL
            )
        )
    )
    }

    val selectiveVibration: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "selectiveVibration",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "VibratorManagerService.systemReady",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.vibrator.VibratorManagerService",
                    memberName = "systemReady",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "VibratorManagerService.vibrate",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.vibrator.VibratorManagerService",
                    memberName = "vibrate",
                    parameterTypes = listOf(INT, STRING, CombinedVibration::class.java, VibrationAttributes::class.java, STRING, IBinder::class.java)
                )
            )
        )
    )
    }

    val wallpaperScaleLevel: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "wallpaperScaleLevel",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WallpaperController.constructors",
                    operation = HookOperation.ALL_CONSTRUCTORS,
                    className = "com.android.server.wm.WallpaperController"
                )
            )
        )
    )
    }

    val appsDisableService: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "appsDisableService",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "PackageManagerServiceImpl.canBeDisabled",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.pm.PackageManagerServiceImpl",
                    memberName = "canBeDisabled",
                    parameterTypes = listOf(STRING, INT)
                )
            )
        )
    )
    }

    val noAccessDeviceLogsRequest: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noAccessDeviceLogsRequest",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "LogcatManagerService.onLogAccessRequested",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.logcat.LogcatManagerService",
                    memberName = "onLogAccessRequested"
                )
            )
        )
    )
    }

    val autoGroupNotifications: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "autoGroupNotifications",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "GroupHelper.adjustAutogroupingSummary",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.notification.GroupHelper",
                    memberName = "adjustAutogroupingSummary",
                    parameterTypes = listOf(INT, STRING, STRING, BOOLEAN)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "GroupHelper.adjustNotificationBundling",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.notification.GroupHelper",
                    memberName = "adjustNotificationBundling",
                    parameterTypes = listOf(List::class.java, BOOLEAN)
                )
            )
        )
    )
    }

    val appLockTimeout: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "appLockTimeout",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "SecurityManagerService.addAccessControlPassForUser",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.server.SecurityManagerService",
                    memberName = "addAccessControlPassForUser",
                    parameterTypes = listOf(STRING, INT)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "SecurityManagerService.checkAccessControlPassLocked",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.server.SecurityManagerService",
                    memberName = "checkAccessControlPassLocked",
                    parameterTypes = listOf(STRING, Intent::class.java, INT)
                )
            )
        )
    )
    }

    val tempHideOverlayApp: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "tempHideOverlayApp",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "WindowSurfaceController.constructors",
                    operation = HookOperation.ALL_CONSTRUCTORS,
                    className = "com.android.server.wm.WindowSurfaceController"
                )
            )
        )
    )
    }

    fun openAppInFreeForm(resolver: HookTargetResolver): HookTargetContract? {
        val request = resolver.resolveClass("com.android.server.wm.ActivityStarter\$Request", DiagnosticIds.OPEN_APP_IN_FREE_FORM)
            ?: return null
        return HookTargetContract(
            featureId = "openAppInFreeForm",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "ActivityStarter.executeRequest",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.android.server.wm.ActivityStarter",
                        memberName = "executeRequest",
                        parameterTypes = listOf(request)
                    )
                )
            )
        )
    }

    val selectiveToasts: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "selectiveToasts",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "NotificationManagerService.tryShowToast",
                    operation = HookOperation.ALL_METHODS_BY_NAME,
                    className = "com.android.server.notification.NotificationManagerService",
                    memberName = "tryShowToast"
                )
            )
        )
    )
    }

    val navBarActions: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "navBarActions",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "BaseMiuiPhoneWindowManager.postKeyLongPress",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.policy.BaseMiuiPhoneWindowManager",
                    memberName = "postKeyLongPress",
                    parameterTypes = listOf(INT, BOOLEAN)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "BaseMiuiPhoneWindowManager.removeKeyLongPress",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.policy.BaseMiuiPhoneWindowManager",
                    memberName = "removeKeyLongPress",
                    parameterTypes = listOf(INT)
                )
            )
        )
    )
    }

    val powerDoubleTapAction: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "powerDoubleTapAction",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ShortCutActionsUtils.triggerFunction",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.miui.server.input.util.ShortCutActionsUtils",
                    memberName = "triggerFunction",
                    parameterTypes = listOf(STRING, STRING, BUNDLE, BOOLEAN)
                )
            ),
            AnyOfRequirement(
                candidates = listOf(
                    HookTargetSpec(
                        id = "MiuiKeyShortcutManager.getVolumeKeyLaunchCamera",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.android.server.policy.MiuiKeyShortcutManager",
                        memberName = "getVolumeKeyLaunchCamera"
                    ),
                    HookTargetSpec(
                        id = "MiuiKeyShortcutManager.isEnableVolumeDownKeyLaunchCamera",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.android.server.policy.MiuiKeyShortcutManager",
                        memberName = "isEnableVolumeDownKeyLaunchCamera"
                    )
                ),
                criticality = Criticality.OPTIONAL,
                id = "MiuiKeyShortcutManager.volumeDown"
            )
        )
    )
    }

    val multiWindowPlus: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "multiWindowPlus",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityTaskManagerServiceImpl.updateResizeBlackList",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.ActivityTaskManagerServiceImpl",
                    memberName = "updateResizeBlackList",
                    parameterTypes = listOf(Context::class.java)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityTaskManagerServiceImpl.getSplitScreenBlackListFromXml",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.ActivityTaskManagerServiceImpl",
                    memberName = "getSplitScreenBlackListFromXml",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "ActivityTaskManagerServiceImpl.inResizeBlackList",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.ActivityTaskManagerServiceImpl",
                    memberName = "inResizeBlackList",
                    parameterTypes = listOf(String::class.java)
                )
            )
        )
    )
    }

    val noFloatingWindowBlacklist: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
        featureId = "noFloatingWindowBlacklist",
        requirements = listOf(
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiMultiWindowAdapter.getStartFromFreeformBlackListFromCloud",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.util.MiuiMultiWindowAdapter",
                    memberName = "getStartFromFreeformBlackListFromCloud",
                    parameterTypes = listOf(Context::class.java)
                ),
                criticality = Criticality.OPTIONAL
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiMultiWindowAdapter.getFreeformBlackList",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.util.MiuiMultiWindowAdapter",
                    memberName = "getFreeformBlackList",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiMultiWindowAdapter.getFreeformBlackListFromCloud",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.util.MiuiMultiWindowAdapter",
                    memberName = "getFreeformBlackListFromCloud",
                    parameterTypes = listOf(Context::class.java)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiMultiWindowAdapter.setFreeformBlackList",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.util.MiuiMultiWindowAdapter",
                    memberName = "setFreeformBlackList",
                    parameterTypes = listOf(List::class.java)
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiMultiWindowUtils.isForceResizeable",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.util.MiuiMultiWindowUtils",
                    memberName = "isForceResizeable",
                    parameterTypes = emptyList()
                )
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiMultiWindowUtils.isPkgMainActivityResizeable",
                    operation = HookOperation.EXACT_METHOD,
                    className = "android.util.MiuiMultiWindowUtils",
                    memberName = "isPkgMainActivityResizeable",
                    parameterTypes = listOf(Context::class.java, String::class.java)
                ),
                criticality = Criticality.OPTIONAL
            ),
            SingleTargetRequirement(
                target = HookTargetSpec(
                    id = "MiuiFreeformServicesUtils.supportsFreeform",
                    operation = HookOperation.EXACT_METHOD,
                    className = "com.android.server.wm.MiuiFreeformServicesUtils",
                    memberName = "supportsFreeform",
                    parameterTypes = emptyList()
                )
            )
        )
    )
    }
}
