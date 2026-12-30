-- Open one complete A13 ROM input at a time; verify its SHA-256/CRC first.
-- methods.method_kind IS NOT NULL excludes reference-only method IDs.
SELECT file_id, source_path, entry_name, class_count
FROM dex_files ORDER BY file_id;

-- miui-services.jar: MIUI 14 and HyperOS 1 expose different names for the same gestures.
SELECT d.source_path, d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor = 'Lcom/android/server/wm/MiuiFreeFormGestureController;'
       AND m.method_name IN ('notifyFullScreenWidnowModeStart', 'notifyFullScreenWindowModeStart'))
   OR (m.class_descriptor = 'Lcom/android/server/policy/BaseMiuiPhoneWindowManager;'
       AND m.method_name IN ('initInternal','closeApp','markShortcutTriggered','injectEvent',
                             'startedWakingUp','postKeyLongPress','removeKeyLongPress'))
   OR (m.class_descriptor = 'Lcom/android/server/policy/MiuiPhoneWindowManager;'
       AND m.method_name IN ('interceptKeyBeforeQueueing', 'processBackFingerprintDpcenterEvent',
                             'hasEnrolledFingerpirntForAuthentication'))
   OR (m.class_descriptor = 'Lcom/android/server/accessibility/AccessibilityManagerService;'
       AND m.method_name = '<init>')
   OR (m.class_descriptor = 'Lcom/android/server/policy/MiuiKeyShortcutManager;'
       AND m.method_name IN ('getVolumeKeyLaunchCamera', 'isEnableVolumeDownKeyLaunchCamera',
                             'getVolumeDownKeyLaunchCamera', 'getDoubleVolumeDownKeyFunction'))
   OR m.method_descriptor = 'Lcom/miui/server/input/util/ShortCutActionsUtils;->triggerFunction(Ljava/lang/String;Ljava/lang/String;Landroid/os/Bundle;Z)Z'
ORDER BY d.file_id, m.method_descriptor;

SELECT DISTINCT d.source_path, d.entry_name, c.method, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE (c.method LIKE 'Lcom/android/server/wm/MiuiFreeFormGestureController;->notifyFullScreen%'
       AND c.callee_name IN ('notifyFullScreenWidnowModeStart', 'notifyFullScreenWindowModeStart'))
   OR (c.method LIKE 'Lcom/android/server/policy/BaseMiuiPhoneWindowManager;->intercept%'
       AND c.callee IN (
          'Lcom/android/server/policy/MiuiKeyShortcutManager;->getVolumeKeyLaunchCamera()Z',
          'Lcom/android/server/policy/MiuiKeyShortcutManager;->isEnableVolumeDownKeyLaunchCamera()Z',
          'Lcom/android/server/policy/MiuiKeyShortcutManager;->getDoubleVolumeDownKeyFunction()Ljava/lang/String;',
          'Lcom/miui/server/input/util/ShortCutActionsUtils;->triggerFunction(Ljava/lang/String;Ljava/lang/String;Landroid/os/Bundle;Z)Z'))
ORDER BY d.source_path, d.entry_name, c.method, c.callee;

-- Floating windows: pair services with miui-services, then decode the boolean passed for split.
SELECT method_descriptor FROM class_methods
WHERE (class_descriptor = 'Lcom/android/server/wm/ActivityTaskManagerService;'
       AND method_name IN ('onSystemReady', 'resizeTask', 'launchSmallFreeFormWindow'))
   OR (class_descriptor = 'Lcom/android/server/wm/ConfigurationContainer;'
       AND method_name IN ('getRequestedOverrideBounds', 'inFreeformWindowingMode'))
   OR (class_descriptor = 'Lcom/android/server/wm/MiuiFreeFormActivityStack;'
       AND method_name IN ('getStackPackageName', 'getFreeFormScale'))
   OR method_descriptor = 'Lcom/android/server/wm/MiuiFreeFormManagerService;->getMiuiFreeFormActivityStack(I)Lcom/android/server/wm/MiuiFreeFormActivityStackStub;'
   OR (class_descriptor = 'Lcom/android/server/wm/MiuiFreeFormGesturePointerEventListener;'
       AND method_name IN ('startFullScreenFromFreeFormAnimation', 'startFullScreenFromSmallAnimation'))
   OR (class_descriptor = 'Lcom/android/server/wm/MiuiFreeFormWindowMotionHelper;' AND method_name = 'startGestureAnimation')
   OR (class_descriptor = 'Lcom/android/server/wm/MiuiFreeFormWindowController;' AND method_name = 'startContentAnimation')
ORDER BY method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor = 'Lcom/android/server/wm/ActivityTaskManagerService;'
       AND field_name IN ('mGlobalLock', 'mMiuiFreeFormManagerService'))
   OR field_descriptor = 'Lcom/android/server/wm/MiuiFreeFormActivityStack;->mTask:Lcom/android/server/wm/Task;'
ORDER BY field_descriptor;

-- Automatic transitions may be posted. A request can return before dispatching any animation.
SELECT DISTINCT method, callee FROM method_calls
WHERE (callee_class = 'Lcom/android/server/wm/MiuiFreeFormGesturePointerEventListener;'
       AND callee_name IN ('startFullScreenFromFreeFormAnimation', 'startFullScreenFromSmallAnimation',
                           'resetStateBeforEnterSplit'))
   OR (method_class IN ('Lcom/android/server/wm/MiuiFreeFormGesturePointerEventListener;',
                        'Lcom/android/server/wm/MiuiFreeFormSmallWindowMotionHelper;')
       AND method_name IN ('startFullScreenFromFreeFormAnimation', 'startFullScreenFromSmallAnimation',
                           'startShowFullScreenWindow', 'resetStateBeforEnterSplit')
       AND callee_name IN ('startGestureAnimation', 'startContentAnimation', 'startShowFullScreenWindow',
                           'notifyFullScreenWidnowModeStart', 'notifyFullScreenWindowModeStart'))
   OR (method = 'Lcom/android/server/wm/ActivityTaskManagerService;->resizeTask(ILandroid/graphics/Rect;I)Z'
       AND callee_name IN ('enforceTaskPermission', 'canResizeTask', 'resize'))
   OR (method = 'Lcom/android/server/wm/Task;->resize(Landroid/graphics/Rect;IZ)Z'
       AND callee_name IN ('setBounds', 'ensureActivityConfiguration', 'saveLaunchingStateIfNeeded'))
ORDER BY method, callee;

-- Screen-off keys: check inherited fields in both service jars, then decode the callers for flags and extras.
SELECT field_descriptor FROM class_fields
WHERE class_descriptor IN ('Lcom/android/server/policy/PhoneWindowManager;',
                           'Lcom/android/server/policy/BaseMiuiPhoneWindowManager;',
                           'Lcom/android/server/policy/MiuiPhoneWindowManager;')
  AND field_name IN ('mContext', 'mHandler', 'mPowerManager', 'mBroadcastWakeLock', 'SUPPORT_POWERFP')
ORDER BY field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method = 'Lcom/android/server/policy/MiuiPhoneWindowManager;->interceptKeyBeforeQueueing(Landroid/view/KeyEvent;I)I'
       AND callee_name = 'interceptKeyBeforeQueueingInternal')
   OR (method_class = 'Lcom/android/server/policy/MiuiPhoneWindowManager;'
       AND method_name IN ('processBackFingerprintDpcenterEvent', 'hasEnrolledFingerpirntForAuthentication')
       AND callee_name IN ('getLockoutModeForUser', 'hasEnrolledFingerpirntForAuthentication', 'canAuthenticate', 'wakeUp'))
   OR (method_class = 'Lcom/android/server/policy/BaseMiuiPhoneWindowManager;'
       AND callee_name IN ('postKeyLongPress', 'removeKeyLongPress'))
   OR (method_class = 'Lcom/android/server/power/PowerManagerService$BinderService;'
       AND method_name = 'wakeUp' AND callee_name LIKE '%wakePowerGroupLocked')
   OR (method_class = 'Lcom/android/keyguard/injector/KeyguardSensorInjector$mPickupSensorListener$1;'
       AND callee_name = 'wakeUp')
   OR (method IN ('Lcom/android/systemui/statusbar/policy/MiuiFlashlightControllerImpl;->setTorchState(Z)V',
                  'Lcom/android/systemui/controlcenter/policy/MiuiFlashlightControllerImpl;->setTorchState(Z)V')
       AND callee_name = 'putInt')
ORDER BY method, callee;

-- Fingerprint feedback: both face and fingerprint delegate to AuthenticationClient.
SELECT method_descriptor FROM class_methods
WHERE class_descriptor IN ('Lcom/android/server/biometrics/sensors/AuthenticationClient;',
                           'Lcom/android/server/biometrics/sensors/AcquisitionClient;')
  AND method_name IN ('onAuthenticated', 'vibrateError')
ORDER BY method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor = 'Lcom/android/server/biometrics/sensors/AuthenticationClient;' AND field_name = 'mAuthSuccess')
   OR (class_descriptor = 'Lcom/android/server/biometrics/sensors/BaseClientMonitor;' AND field_name = 'mContext')
ORDER BY field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE method_class LIKE 'Lcom/android/server/biometrics/sensors/%'
  AND (callee_name = 'vibrateError' OR (method_name = 'onAuthenticated' AND callee_name = 'onAuthenticated'))
ORDER BY method, callee;

-- services.jar: H03-H07 bundle definitions. Decode only the selected callers.
SELECT file_id, descriptor, method_kind
FROM methods WHERE method_kind IS NOT NULL AND (
  (class_descriptor = 'Lcom/android/server/display/DisplayPowerController;' AND name = 'initialize') OR
  (class_descriptor = 'Lcom/android/server/notification/NotificationManagerService;' AND name IN ('scheduleDurationReachedLocked', 'showNextToastLocked')) OR
  (class_descriptor = 'Lcom/android/server/wm/DisplayPolicy;' AND name = 'adjustWindowParamsLw') OR
  (class_descriptor = 'Lcom/android/server/vibrator/VibratorManagerService;' AND name IN ('systemReady', 'vibrate')) OR
  (class_descriptor = 'Lcom/android/server/audio/FocusRequester;' AND name IN ('handleFocusLoss', 'frameworkHandleFocusLoss')) OR
  (class_descriptor = 'Lcom/android/server/audio/AudioService$VolumeController;' AND name = 'suppressAdjustment')
) ORDER BY file_id, descriptor;

-- services.jar: retain the active audio alias array. Decode cacheParameters for identity checks.
SELECT DISTINCT method, using_type, field FROM method_field_accesses
WHERE method_class='Lcom/android/server/audio/AudioService;'
  AND method_name IN ('updateStreamVolumeAlias','cacheParameters','shouldZenMuteStream')
  AND field IN ('Lcom/android/server/audio/AudioService;->mStreamVolumeAlias:[I',
                'Lcom/android/server/audio/AudioService;->STREAM_VOLUME_ALIAS_VOICE:[I',
                'Lcom/android/server/audio/AudioService;->mNm:Landroid/app/NotificationManager;')
ORDER BY method, using_type, field;

SELECT DISTINCT method, callee FROM method_calls
WHERE method_class='Lcom/android/server/audio/AudioService;'
  AND ((method_name='muteRingerModeStreams' AND callee_name='shouldZenMuteStream')
    OR (method_name='shouldZenMuteStream' AND callee_name IN ('getZenMode','getConsolidatedNotificationPolicy')))
ORDER BY method, callee;

-- Home APK: leave native event ownership intact.
SELECT file_id, descriptor FROM methods WHERE method_kind IS NOT NULL AND (
  (class_descriptor = 'Lcom/miui/home/launcher/hotseats/HotSeats;' AND name = 'dispatchTouchEvent') OR
  (class_descriptor = 'Lcom/miui/home/launcher/overlay/assistant/AssistantOverlaySwipeController;' AND name = 'canInterceptTouch') OR
  (class_descriptor = 'Lcom/miui/home/launcher/Launcher;' AND name = 'getHotSeats')
) ORDER BY file_id, descriptor;

-- SecurityCenter: follow the handle to its sampler even when both classes are obfuscated.
SELECT DISTINCT a.file_id, f.field_descriptor, a.method, a.callee
FROM method_calls a
JOIN classes h ON h.file_id = a.file_id AND h.descriptor = a.method_class
JOIN class_fields f ON f.file_id = h.file_id AND f.class_descriptor = h.descriptor
WHERE h.superclass_descriptor = 'Landroid/widget/ImageView;'
  AND f.field_descriptor = h.descriptor || '->' || f.field_name || ':' || a.callee_class
  AND (a.callee LIKE '%-><init>(Landroid/view/View;L%;)V' OR a.callee LIKE '%(Landroid/graphics/Rect;)V')
  AND a.callee_class IN (
      SELECT c.descriptor FROM classes c JOIN class_interfaces i USING (file_id, class_idx)
      WHERE i.interface_descriptor IN ('Landroid/view/View$OnAttachStateChangeListener;', 'Landroid/view/View$OnLayoutChangeListener;')
      GROUP BY c.file_id, c.class_idx, c.descriptor HAVING COUNT(DISTINCT i.interface_descriptor) = 2
  )
ORDER BY a.file_id, f.field_descriptor, a.method;

-- SecurityCenter: bind the weak field and the handler's own message method in the same DEX.
SELECT DISTINCT c.file_id, c.descriptor, f.field_descriptor, m.method_descriptor
FROM classes c
JOIN class_fields f ON f.file_id = c.file_id AND f.class_idx = c.class_idx
JOIN class_methods m ON m.file_id = c.file_id AND m.class_descriptor = c.descriptor
JOIN method_field_accesses a ON a.file_id = c.file_id AND a.method = m.method_descriptor
                            AND a.field = f.field_descriptor AND a.using_type = 'get'
WHERE c.descriptor LIKE 'Lcom/miui/powercenter/BatteryFragment$%'
  AND c.superclass_descriptor = 'Landroid/os/Handler;'
  AND f.field_descriptor LIKE '%:Ljava/lang/ref/WeakReference;'
  AND m.method_descriptor = c.descriptor || '->handleMessage(Landroid/os/Message;)V'
ORDER BY c.file_id, c.descriptor, f.field_descriptor;

-- SystemUI APK: exact menu overload; never use incomplete veux SystemUI as absence evidence.
SELECT file_id, descriptor FROM methods
WHERE method_kind IS NOT NULL
  AND class_descriptor = 'Lcom/android/systemui/statusbar/notification/row/MiuiNotificationMenuRow;'
  AND name = 'onClickInfoItem'
ORDER BY file_id, descriptor;

-- SecurityCenter: distinguish the app list from the landing page and trace the app-info arguments.
SELECT DISTINCT method, value FROM method_strings
WHERE method_class LIKE 'Lcom/miui/appmanager/%'
  AND value IN ('current_sory_type','current_sort_type','am_app_pkgname','am_app_uid')
ORDER BY method, value;

SELECT d.entry_name, f.field_descriptor FROM class_fields f JOIN dex_files d USING (file_id)
WHERE (f.class_descriptor = 'Lcom/miui/appmanager/AppManagerMainActivity;' AND f.field_descriptor LIKE '%Fragment;')
   OR (f.class_descriptor = 'Lcom/miui/appmanager/fragment/AMAppInformationFragment;'
       AND f.field_descriptor LIKE '%:Landroid/content/pm/PackageInfo;')
ORDER BY d.entry_name, f.field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class = 'Lcom/miui/appmanager/fragment/ManageFragment;'
       AND method_name IN ('onActivityCreated','onSaveInstanceState') AND callee_name IN ('getInt','putInt'))
   OR (method_class = 'Lcom/miui/appmanager/AMAppInfomationActivity;' AND method_name = 'onCreate'
       AND callee_name IN ('getIntent','getIntExtra','getStringExtra','setArguments'))
   OR (method_class = 'Lcom/miui/appmanager/fragment/AMAppInformationFragment;'
       AND callee_name IN ('getArguments','getUserId','getKey','setKey','addPreference'))
ORDER BY method, callee;

-- SecurityCenter: the host resolves an app for a specific user before creating its menu.
SELECT DISTINCT method, value FROM method_strings
WHERE method_class = 'Lcom/miui/appmanager/ApplicationsDetailsActivity;'
  AND value IN ('package_name', 'miui.intent.extra.USER_ID')
ORDER BY method, value;

SELECT DISTINCT method, field FROM method_field_accesses
WHERE method_class = 'Lcom/miui/appmanager/ApplicationsDetailsActivity;' AND using_type = 'put'
  AND (field LIKE '%:Landroid/content/pm/PackageInfo;' OR field LIKE '%:Landroid/content/pm/ApplicationInfo;')
ORDER BY method, field;

-- Follow the page's own menu updates. Item 2 can be relabeled before the menu is returned.
SELECT DISTINCT a.callee AS menu_update, b.callee AS operation
FROM method_calls a JOIN method_calls b ON b.method = a.callee AND b.file_id = a.file_id
WHERE a.method_class = 'Lcom/miui/appmanager/ApplicationsDetailsActivity;'
  AND a.method_name = 'onCreateOptionsMenu' AND a.callee_class = a.method_class
  AND b.callee_class = 'Landroid/view/MenuItem;' AND b.callee_name IN ('setTitle','setEnabled','setVisible')
ORDER BY menu_update, operation;

-- Check the listener dispatch before the activity callback, including both performItemAction overloads.
SELECT DISTINCT method, callee FROM method_calls
WHERE EXISTS (SELECT 1 FROM classes WHERE descriptor = 'Lcom/miui/appmanager/ApplicationsDetailsActivity;')
  AND ((method_class = 'Lmiuix/appcompat/internal/view/menu/MenuBuilder;'
       AND method_name = 'performItemAction' AND callee_name = 'invoke')
   OR (method_class = 'Lmiuix/appcompat/internal/view/menu/MenuItemImpl;'
       AND method_name = 'invoke' AND callee_name IN ('onMenuItemClick','dispatchMenuItemSelected')))
ORDER BY method, callee;

-- services and miui-services: the second argument is the requested enabled state.
SELECT DISTINCT method, callee FROM method_calls
WHERE method_class = 'Lcom/android/server/pm/PackageManagerService;' AND method_name = 'setEnabledSettings'
  AND callee_name IN ('getEnabledState','canBeDisabled')
ORDER BY method, callee;

SELECT DISTINCT method, using_type, field FROM method_field_accesses
WHERE method_class = 'Lcom/android/server/pm/PackageManagerServiceImpl;'
  AND method_name IN ('<clinit>','canBeDisabled') AND field LIKE '%->MIUI_CORE_APPS:%'
ORDER BY method, using_type, field;

-- SecurityCenter: app details and battery handler. Compare only validated DEX entries.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor = 'Lcom/miui/appmanager/ApplicationsDetailsActivity;'
       AND m.method_name IN ('initView', 'onClick', 'onCreateOptionsMenu'))
   OR (m.class_descriptor = 'Lmiuix/appcompat/internal/view/menu/MenuItemImpl;'
       AND m.method_name = 'setOnMenuItemClickListener'
       AND EXISTS (SELECT 1 FROM classes WHERE descriptor = 'Lcom/miui/appmanager/ApplicationsDetailsActivity;'))
   OR (m.class_descriptor = 'Lcom/miui/appmanager/fragment/AMAppInformationFragment;'
       AND (m.method_name IN ('onCreatePreferences','onPreferenceTreeClick')
            OR m.method_descriptor LIKE '%(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V'))
   OR (m.class_descriptor = 'Landroidx/preference/PreferenceFragmentCompat;'
       AND m.method_name IN ('findPreference','getPreferenceScreen')
       AND EXISTS (SELECT 1 FROM classes WHERE descriptor = 'Lcom/miui/appmanager/fragment/AMAppInformationFragment;'))
   OR (m.class_descriptor LIKE 'Lcom/miui/powercenter/BatteryFragment$%;' AND m.method_name = 'handleMessage')
ORDER BY d.entry_name, m.method_descriptor;

-- SystemUI: #19 and #14 direct definitions. Keep the declaring DEX in the result.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor IN (
        'Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;',
        'Lcom/android/systemui/statusbar/phone/StatusBarIconControllerImpl;')
       AND m.method_name = 'setMobileIcons')
   OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/StatusBarMobileView;'
       AND m.method_name IN ('initViewState', 'updateState', 'applyDarknessInternal'))
   OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/MiuiStatusBarIconViewHelper;' AND m.method_name = 'transformResId')
   OR m.method_descriptor IN (
        'Lcom/miui/maml/util/ZipResourceLoader;-><init>(Ljava/lang/String;)V',
        'Lcom/android/systemui/plugins/PluginEnablerImpl;->isEnabled(Landroid/content/ComponentName;)Z')
ORDER BY d.entry_name, m.method_descriptor;

-- Confirm source-side wiring only from CRC- and header-verified defining entries.
SELECT DISTINCT d.entry_name, method, callee
FROM method_calls JOIN dex_files d USING (file_id)
WHERE (method_class = 'Lcom/android/systemui/statusbar/StatusBarMobileView;'
       AND method_name IN ('initViewState', 'updateState') AND callee = 'Landroid/widget/ImageView;->setImageResource(I)V')
   OR (method_class = 'Lcom/android/systemui/globalactions/MiuiGlobalActions;'
       AND callee = 'Lcom/miui/maml/util/ZipResourceLoader;-><init>(Ljava/lang/String;)V')
   OR (method_class LIKE 'Lcom/miui/powercenter/BatteryFragment$%;' AND method_name = 'handleMessage'
       AND callee = 'Landroid/os/Handler;->handleMessage(Landroid/os/Message;)V')
ORDER BY d.entry_name, method, callee;

-- SystemUI: no-auto-hide. Compare old declarations with the phone entry and
-- its parent. Decode the new targets to distinguish automatic and explicit removal.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
    'Lcom/android/systemui/statusbar/phone/HeadsUpManagerPhone$HeadsUpEntryPhone;->updateEntry(Z)V',
    'Lcom/android/systemui/statusbar/AlertingNotificationManager$AlertEntry;->updateEntry(Z)V',
    'Lcom/android/systemui/statusbar/AlertingNotificationManager$AlertEntry;->removeAutoRemovalCallbacks()V',
    'Lcom/android/systemui/statusbar/AlertingNotificationManager$AlertEntry;->removeAsSoonAsPossible()V',
    'Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;->isDozing()Z',
    'Lcom/android/systemui/statusbar/policy/HeadsUpManager$HeadsUpEntry;->updateEntry(Z)V'
) OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/policy/HeadsUpManager;'
    AND m.method_name IN ('removeHeadsUpNotification', 'removeOldHeadsUpNotification', 'onExpandingFinished'))
ORDER BY m.method_descriptor;

-- Home / Global Launcher: scope declarations to the actual host DEX.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor = 'Lcom/miui/home/launcher/shortcuts/ShortcutMenuManager;'
       AND m.method_name = 'startAppDetailsActivity')
   OR (m.class_descriptor = 'Lcom/miui/home/launcher/util/Utilities;'
       AND m.method_name = 'startDetailsActivityForInfo')
   OR (m.class_descriptor = 'Lcom/miui/home/launcher/Folder;'
       AND m.method_name IN ('updateViewsLayout', 'resetViewsLayoutParams'))
   OR (m.class_descriptor = 'Lcom/miui/home/launcher/DeviceConfig;'
       AND m.method_name IN ('calcHotSeatsHeight', 'calcHotSeatsMarginTop', 'calcHotSeatsMarginBottom'))
ORDER BY m.method_descriptor;

SELECT DISTINCT d.entry_name, method, callee
FROM method_calls JOIN dex_files d USING (file_id)
WHERE (callee_class = 'Lcom/miui/home/launcher/shortcuts/ShortcutMenuManager;'
       AND callee_name = 'startAppDetailsActivity')
   OR (callee_class = 'Lcom/miui/home/launcher/Folder;'
       AND callee_name = 'updateViewsLayout')
ORDER BY d.entry_name, method;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE f.field_descriptor IN (
    'Lcom/android/systemui/statusbar/AlertingNotificationManager$AlertEntry;->mEntry:Lcom/android/systemui/statusbar/notification/collection/NotificationEntry;',
    'Lcom/android/systemui/statusbar/notification/collection/NotificationEntry;->row:Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;'
) ORDER BY f.field_descriptor;

-- The original brightness slider can re-enable itself in onTouchEvent.
SELECT DISTINCT d.entry_name, method, callee
FROM method_calls JOIN dex_files d USING (file_id)
WHERE method = 'Lcom/android/systemui/settings/brightness/ToggleSeekBar;->onTouchEvent(Landroid/view/MotionEvent;)Z'
  AND callee IN ('Landroid/widget/SeekBar;->isEnabled()Z', 'Landroid/widget/SeekBar;->setEnabled(Z)V',
                 'Landroid/widget/SeekBar;->onTouchEvent(Landroid/view/MotionEvent;)Z')
ORDER BY callee;

-- Remembered windows: verify the recents launch result and safe options owner in services.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
    'Lcom/android/server/wm/ActivityTaskSupervisor;->startActivityFromRecents(IIILcom/android/server/wm/SafeActivityOptions;)I',
    'Lcom/android/server/wm/SafeActivityOptions;->getOptions(Lcom/android/server/wm/ActivityTaskSupervisor;)Landroid/app/ActivityOptions;',
    'Lcom/android/server/wm/RootWindowContainer;->anyTaskForId(II)Lcom/android/server/wm/Task;',
    'Lcom/android/server/wm/RootWindowContainer;->anyTaskForId(IILandroid/app/ActivityOptions;Z)Lcom/android/server/wm/Task;'
) ORDER BY m.method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor = 'Lcom/android/server/wm/SafeActivityOptions;'
       AND field_name IN ('mOriginalOptions', 'mCallerOptions'))
   OR (class_descriptor = 'Lcom/android/server/wm/ActivityTaskSupervisor;'
       AND field_name IN ('mService', 'mRootWindowContainer'))
   OR (class_descriptor = 'Lcom/android/server/wm/Task;' AND field_name = 'intent')
ORDER BY field_descriptor;

-- Decode anyTaskForId to distinguish lookup-only mode from restore and reparent.
SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class = 'Lcom/android/server/wm/RootWindowContainer;' AND method_name = 'anyTaskForId'
       AND callee_name IN ('getTask', 'restoreRecentTaskLocked', 'reparent'))
   OR (method_class = 'Lcom/android/server/wm/SafeActivityOptions;' AND method_name = 'getOptions'
       AND callee_name IN ('checkPermissions', 'setCallingPidUidForRemoteAnimationAdapter', 'mergeActivityOptions'))
   OR (method_class = 'Lcom/android/server/wm/ActivityTaskSupervisor;' AND method_name = 'startActivityFromRecents'
       AND callee_name IN ('getOptions', 'anyTaskForId'))
ORDER BY method, callee;

-- MIUI gestures: status bar and control center share the display controller, not touch state.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
    'Lcom/android/systemui/statusbar/phone/NotificationsQuickSettingsContainer;->onFinishInflate()V',
    'Lcom/android/systemui/statusbar/phone/CentralSurfacesImpl;->onTouchEvent(Landroid/view/MotionEvent;)V',
    'Lcom/android/systemui/controlcenter/policy/MiuiBrightnessController;->setBrightness(F)V'
) ORDER BY m.method_descriptor;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE (f.class_descriptor = 'Lcom/android/systemui/controlcenter/policy/MiuiBrightnessController;'
       AND f.field_name IN ('mDisplayId', 'mDisplayManager', 'mMinimumBacklight', 'mMaximumBacklight'))
   OR (f.class_descriptor = 'Lcom/android/systemui/controlcenter/policy/ControlCenterControllerImpl;'
       AND f.field_name = 'brightnessController')
ORDER BY f.field_descriptor;

SELECT DISTINCT d.entry_name, method, callee
FROM method_calls JOIN dex_files d USING (file_id)
WHERE method LIKE 'Lcom/android/systemui/controlcenter/policy/MiuiBrightnessController;->%'
  AND callee IN ('Landroid/hardware/display/DisplayManager;->getBrightness(I)F',
                 'Landroid/hardware/display/DisplayManager;->setTemporaryBrightness(IF)V',
                 'Landroid/hardware/display/DisplayManager;->setBrightness(IF)V')
ORDER BY method, callee;

-- Shade ownership: the dialog and mirror use the same factory. QSPanel reapplies margins.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
    'Lcom/android/systemui/qs/MiuiQSContainer;->addQSContent()V',
    'Lcom/android/systemui/qs/MiuiQSContainer;->getBrightnessView()Lcom/android/systemui/settings/brightness/BrightnessSliderView;',
    'Lcom/android/systemui/qs/QSPanel;->getBrightnessView()Landroid/view/View;',
    'Lcom/android/systemui/qs/QSPanel;->setBrightnessViewMargin()V',
    'Lcom/android/systemui/settings/brightness/BrightnessSliderView;->dispatchTouchEvent(Landroid/view/MotionEvent;)Z'
) ORDER BY m.method_descriptor;

SELECT d.entry_name, c.method, c.ordinal, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE c.callee = 'Lcom/android/systemui/qs/QSPanel;->setBrightnessViewMargin()V'
   OR (c.callee_class = 'Lcom/android/systemui/settings/brightness/BrightnessSliderController$Factory;'
       AND c.callee_name = 'create')
   OR (c.method = 'Lcom/android/systemui/settings/brightness/BrightnessSliderView;->dispatchTouchEvent(Landroid/view/MotionEvent;)Z'
       AND c.callee_name IN ('onDispatchTouchEvent', 'dispatchTouchEvent'))
ORDER BY c.method, c.ordinal;

-- Both shade sliders report the first value before showing their mirror.
SELECT d.entry_name, c.method, c.ordinal, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE c.method_class IN ('Lcom/android/systemui/settings/brightness/BrightnessSliderController$2;',
                         'Lcom/android/systemui/settings/brightness/MiuiBrightnessSlider$2;')
  AND c.method_name IN ('onStartTrackingTouch', 'onProgressChanged', 'onStopTrackingTouch')
  AND c.callee_name IN ('onChanged', 'showMirror', 'hideMirror')
ORDER BY c.method, c.ordinal;

SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor = 'Lcom/android/systemui/controlcenter/policy/MiuiBrightnessController;'
       AND m.method_name IN ('onStart', 'onChanged', 'onStop'))
   OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/policy/BrightnessMirrorController;'
       AND m.method_name IN ('showMirror', 'hideMirror'))
ORDER BY m.method_descriptor;

-- Host SystemUI APK: confirm the factory declaration and its real caller.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.class_descriptor = 'Lcom/android/systemui/shared/plugins/PluginInstance$Factory;'
  AND m.method_name IN ('create', 'getClassLoader')
ORDER BY m.method_descriptor;

SELECT DISTINCT d.entry_name, method, callee
FROM method_calls JOIN dex_files d USING (file_id)
WHERE callee_class = 'Lcom/android/systemui/shared/plugins/PluginInstance$Factory;'
  AND callee_name = 'getClassLoader'
ORDER BY d.entry_name, method;

-- MIUISystemUIPlugin.apk: decode computeTimeoutH for native flags and timing.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;'
       AND m.method_name IN ('addColumn', 'vibrateH', 'computeTimeoutH', 'rescheduleTimeoutH'))
   OR (m.class_descriptor = 'Lcom/android/systemui/miui/volume/Util;'
       AND m.method_name = 'isNotificationSingle')
   OR (m.class_descriptor = 'Lmiui/systemui/controlcenter/qs/QSPager;'
       AND m.method_name IN ('<init>', 'distributeTiles'))
   OR (m.class_descriptor = 'Lmiui/systemui/controlcenter/qs/tileview/StandardTileView;'
       AND m.method_name = 'createLabel')
   OR (m.class_descriptor = 'Lmiui/systemui/controlcenter/windowview/ControlCenterWindowViewImpl;'
       AND m.method_name = 'handleMotionEvent')
   OR (m.class_descriptor = 'Lmiui/systemui/controlcenter/windowview/MainPanelHeaderController;'
       AND m.method_name IN ('updateVisibility', 'updateConstraint', 'addClockViews', 'updateClocksAppearance'))
   OR (m.class_descriptor = 'Lmiui/systemui/dagger/PluginComponentFactory;'
       AND m.method_name = 'create')
ORDER BY m.method_descriptor;

-- miui-services.jar: four rotation factories and the native loader calls.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor = 'Lcom/android/server/wm/ScreenRotationAnimationImpl;'
       AND m.method_name LIKE 'createRotation%')
   OR (m.class_descriptor = 'Lcom/android/server/wm/AppTransitionInjector;'
       AND m.method_name = 'createAnimation')
ORDER BY m.method_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE callee_class = 'Lcom/android/server/wm/ScreenRotationAnimationImpl;'
  AND callee_name LIKE 'createRotation%'
ORDER BY method, callee;

-- services.jar: confirm the wake method, including the void return.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.class_descriptor = 'Lcom/android/server/power/PowerManagerService;'
  AND m.method_name IN ('wakePowerGroupLocked', 'updateIsPoweredLocked')
ORDER BY m.method_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE method_class = 'Lcom/android/server/power/PowerManagerService;'
  AND method_name = 'updateIsPoweredLocked'
  AND callee_name = 'wakePowerGroupLocked';

-- services.jar: status-bar configuration cache and rotated cutout geometry.
SELECT d.source_path, d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
 'Lcom/android/server/wm/DisplayPolicy;->getStatusBarHeight(Lcom/android/server/wm/DisplayFrames;)I',
 'Lcom/android/server/wm/DisplayPolicy;->getStatusBarHeightForRotation(I)I',
 'Lcom/android/server/wm/DisplayContent;->calculateDisplayCutoutForRotation(I)Lcom/android/server/wm/utils/WmDisplayCutout;',
 'Lcom/android/server/wm/utils/WmDisplayCutout;->getDisplayCutout()Landroid/view/DisplayCutout;')
ORDER BY d.file_id, m.method_descriptor;

SELECT d.source_path, d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE f.field_descriptor IN (
 'Lcom/android/server/wm/DisplayPolicy;->mStatusBarHeightForRotation:[I',
 'Lcom/android/server/wm/DisplayPolicy;->mUiContext:Landroid/content/Context;',
 'Lcom/android/server/wm/DisplayPolicy;->mDisplayContent:Lcom/android/server/wm/DisplayContent;')
ORDER BY d.file_id, f.field_descriptor;

SELECT DISTINCT d.source_path, d.entry_name, c.method, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE c.callee IN (
 'Lcom/android/server/wm/DisplayPolicy;->getStatusBarHeight(Lcom/android/server/wm/DisplayFrames;)I',
 'Lcom/android/server/wm/DisplayPolicy;->getStatusBarHeightForRotation(I)I')
ORDER BY d.source_path, d.entry_name, c.method, c.callee;

-- MiuiSystemUI.apk: both navigation containers exist before attachment. Check rotation and tint owners.
SELECT d.entry_name, m.descriptor
FROM methods m JOIN dex_files d USING (file_id)
WHERE m.method_kind IS NOT NULL AND (
  (m.class_descriptor = 'Lcom/android/systemui/navigationbar/NavigationBarView;'
   AND m.name IN ('updateOrientationViews', 'updateCurrentView', 'updateCurrentRotation', 'onConfigurationChanged'))
  OR (m.class_descriptor = 'Lcom/android/systemui/navigationbar/NavigationBarTransitions;' AND m.name = 'applyDarkIntensity')
  OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/phone/MiuiKeyButtonRipple;' AND m.name = '<init>')
) ORDER BY d.entry_name, m.descriptor;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE (f.class_descriptor = 'Lcom/android/systemui/navigationbar/NavigationBarView;'
       AND f.field_name IN ('mHorizontal', 'mVertical', 'mCurrentRotation'))
   OR (f.class_descriptor = 'Lcom/android/systemui/navigationbar/NavigationBarTransitions;' AND f.field_name = 'mView')
ORDER BY d.entry_name, f.field_descriptor;

-- MiuiSystemUI.apk: real status-bar window height uses the framework dimension.
SELECT DISTINCT method, callee FROM method_calls
WHERE method_class = 'Lcom/android/systemui/statusbar/window/StatusBarWindowController;'
  AND callee_class = 'Lcom/android/internal/policy/SystemBarUtils;'
  AND callee_name IN ('getStatusBarHeight', 'getStatusBarHeightForRotation')
ORDER BY method, callee;

-- MiuiSystemUI.apk: trace the native HeadsUp delay and accessibility conversion.
SELECT DISTINCT method, callee FROM method_calls
WHERE method_class IN (
  'Lcom/android/systemui/statusbar/policy/HeadsUpManager$HeadsUpEntry;',
  'Lcom/android/systemui/statusbar/phone/HeadsUpManagerPhone$HeadsUpEntryPhone;'
)
  AND callee_name IN ('calculateFinishTime', 'getRecommendedHeadsUpTimeoutMs',
                      'getMiuiFloatTime', 'getRecommendedTimeoutMillis')
ORDER BY method, callee;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE f.field_name IN ('mAutoDismissNotificationDecay', 'mHeadsUpNotificationDecay', 'mAccessibilityMgr',
                       'mMoreIcon', 'mForceHideMoreIcon', 'MAX_DOTS')
  AND f.class_descriptor LIKE 'Lcom/android/systemui/statusbar/%'
ORDER BY f.field_descriptor;

-- MiuiSystemUI.apk: distinguish status bar and notification shelf consumers.
SELECT DISTINCT method, callee FROM method_calls
WHERE callee_class = 'Lcom/android/systemui/statusbar/phone/NotificationIconContainer;'
  AND callee_name IN ('miuiShowNotificationIcons', 'hasMaxNumDot', 'setInNotificationIconShelf')
ORDER BY method, callee;

-- MiuiSystemUI.apk: verify initial and later setting delivery to the status-bar controller.
SELECT DISTINCT method, callee FROM method_calls
WHERE callee_class = 'Lcom/android/systemui/statusbar/policy/NotificationIconObserver$Callback;'
  AND callee_name = 'onNotificationIconChanged'
ORDER BY method, callee;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE (f.class_descriptor = 'Lcom/android/systemui/statusbar/phone/NotificationIconAreaController;'
       AND f.field_name = 'mNotificationIcons')
   OR (f.class_descriptor = 'Lcom/android/systemui/statusbar/phone/NotificationIconContainer;'
       AND f.field_name IN ('MAX_DOTS', 'MAX_STATIC_ICONS', 'MAX_ICONS_ON_LOCKSCREEN'))
ORDER BY f.field_descriptor;

-- MiuiSystemUI.apk: identify the exact peek decision and its full-screen caller.
SELECT DISTINCT method, callee FROM method_calls
WHERE method_class LIKE '%InterruptStateProviderImpl;'
  AND method_name IN ('shouldPeek', 'shouldHeadsUp', 'shouldLaunchFullScreenIntentWhenAdded')
  AND callee_name IN ('shouldPeek', 'shouldHeadsUp', 'shouldSend')
ORDER BY method, callee;

-- MiuiSystemUI.apk: confirm ringer state comes from the native policy update.
SELECT DISTINCT method, callee FROM method_calls
WHERE method_class LIKE '%PhoneStatusBarPolicy;'
  AND callee_name IN ('getRingerModeInternal', 'updateVolumeZen')
ORDER BY method, callee;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE f.class_descriptor = 'Lcom/android/systemui/statusbar/phone/PhoneStatusBarPolicy;'
  AND f.field_name = 'mMuteVisible';

-- MiuiSystemUI.apk: native expansion and timer transitions plus other sticky readers.
SELECT DISTINCT method, callee FROM method_calls
WHERE (callee_name = 'setExpanded' AND callee_class LIKE '%HeadsUpManager%')
   OR (callee_name IN ('removeAutoRemovalCallbacks', 'updateEntry')
       AND method_class LIKE '%HeadsUpManagerPhone%'
       AND method_name IN ('setExpanded', 'setRemoteInputActive', 'setMenuShownPinned'))
   OR (callee_name = 'isSticky' AND callee_class = 'Lcom/android/systemui/statusbar/AlertingNotificationManager$AlertEntry;')
ORDER BY method, callee;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE f.class_descriptor LIKE '%HeadsUpEntry%'
  AND f.field_name IN ('expanded', 'remoteInputActive', 'mMenuShownPinned', 'mGutsShownPinned')
ORDER BY f.field_descriptor;

-- MiuiSystemUI.apk: distinguish slide allow-list, native mini-window policy and drawer fallback.
SELECT DISTINCT method, callee FROM method_calls
WHERE (callee_name IN ('canSlide', 'canNotificationSlide', 'canSlidePackage', 'canSlideToMiniWindow',
                       'launchMiniWindowActivity') AND callee_class LIKE '%notification/%')
   OR (method_class LIKE '%HeadsUpTouchHelper;'
       AND callee_name IN ('onInterceptTouchEvent', 'startExpandMotion'))
ORDER BY method, callee;

-- MiuiSystemUI.apk: locate sizing consumers and repeated expansion triggers.
SELECT DISTINCT method, callee FROM method_calls
WHERE (callee_class = 'Lcom/android/systemui/statusbar/policy/HeadsUpManagerInjector;'
       AND callee_name = 'miuiHeadsUpInset')
   OR (callee_class = 'Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;'
       AND callee_name IN ('setHeadsUp', 'expandNotification'))
   OR (method_class = 'Lcom/android/systemui/statusbar/policy/HeadsUpManager;'
       AND method_name = 'onAlertEntryAdded'
       AND callee_name IN ('setHeadsUp', 'setEntryPinned', 'onHeadsUpStateChanged'))
ORDER BY method, callee;

-- MiuiSystemUI.apk: auto-expansion admission, recycling, and native click decisions.
SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class = 'Lcom/android/systemui/statusbar/AlertingNotificationManager;'
       AND method_name IN ('addAlertEntry', 'removeAlertEntry')
       AND callee_name IN ('setEntry', 'put', 'remove', 'onAlertEntryAdded', 'onAlertEntryRemoved', 'reset'))
   OR (method_class LIKE '%HeadsUpManagerPhone$HeadsUpEntryPhone;'
       AND method_name = 'setEntry' AND callee_name = 'setEntry')
   OR (method_class LIKE '%ExpandableNotificationRow$%;'
       AND method_name = 'onClick'
       AND callee_name IN ('isGroupSummary', 'isGroupExpanded', 'toggleGroupExpansion',
                           'isPinned', 'isExpanded', 'setUserExpanded'))
ORDER BY method, callee;

-- MiuiSystemUI.apk: shade expansion writes and feedback dispatch.
SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class = 'Lcom/android/systemui/statusbar/NotificationViewHierarchyManager;'
       AND method_name = 'updateRowStatesInternal'
       AND callee_name = 'setFeedbackIcon')
   OR (callee_class = 'Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;'
       AND callee_name = 'setSystemExpanded')
   OR (method_class = 'Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;'
       AND method_name = 'isExpanded'
       AND callee_name IN ('hasUserChangedExpansion', 'isUserExpanded', 'isSystemExpanded'))
ORDER BY method, callee;

-- MiuiSystemUI.apk: unlock retention policy, marker writes, and dismissal rebuild.
SELECT DISTINCT method, callee FROM method_calls
WHERE callee_name IN ('alwaysShowKeyguardNotifications', 'hasShownAfterUnlock', 'setHasShownAfterUnlock',
                     'isKeptOnKeyguard', 'needReadd')
   OR (callee_class = 'Lcom/android/systemui/statusbar/notification/policy/KeyguardNotificationController;'
       AND callee_name = 'clear')
ORDER BY method, callee;

-- MiuiSystemUI.apk: per-package notification overflow and ROM-specific candidate selection.
SELECT DISTINCT method, callee FROM method_calls
WHERE callee_name IN ('checkNotificationCountLimit', '-$$Nest$mcheckNotificationCountLimit')
   OR (method_class = 'Lcom/android/systemui/statusbar/notification/policy/NotificationCountLimitPolicy;'
       AND callee_name IN ('getAllNotifs', 'getPackageName', 'isMostImportantNotification',
                           'shouldRemove', 'isGroupSummary', 'isFold',
                           'performRemoveNotification', 'cancelNotification'))
ORDER BY method, callee;

-- MiuiSystemUI.apk: visibility writes and the distinct icon count and width readers.
SELECT DISTINCT method, field FROM method_field_accesses
WHERE field_class = 'Lcom/android/systemui/statusbar/phone/NotificationIconContainer;'
  AND field_name IN ('MAX_DOTS', 'MAX_STATIC_ICONS', 'MAX_ICONS_ON_LOCKSCREEN')
ORDER BY method, field;

-- MiuiSystemUI.apk: initial and repeat binding of low-priority notification rows.
SELECT DISTINCT method, callee FROM method_calls
WHERE callee_name IN ('shouldUseLowPriorityView', 'recheckLowPriorityViewAndInflate', 'setUseLowPriority')
   OR (method_class LIKE '%LowPriorityInflationHelper;' AND callee_name IN ('isAmbient', 'isChildInGroup'))
   OR (method_class LIKE '%NotificationContentInflater;' AND callee_name = 'makeLowPriorityContentView')
ORDER BY method, callee;

-- Clock placement uses the base clock and cutout in both layouts.
SELECT d.source_path, d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
 'Lcom/android/systemui/statusbar/phone/PhoneStatusBarView;->onFinishInflate()V',
 'Lcom/android/systemui/statusbar/phone/PhoneStatusBarView;->updateLayoutForCutout()V',
 'Lcom/android/systemui/statusbar/phone/PhoneStatusBarView;->updateSafeInsets()V',
 'Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;->onFinishInflate()V',
 'Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;->updateNotificationIconAreaInnnerParent()V')
ORDER BY d.source_path, d.entry_name, m.method_descriptor;

-- Verify the actual bindings. mMiuiClock and the left icon strip are version-specific.
SELECT DISTINCT d.source_path, d.entry_name, a.method, a.field
FROM method_field_accesses a JOIN dex_files d USING (file_id)
WHERE a.method IN (
 'Lcom/android/systemui/statusbar/phone/PhoneStatusBarView;->onFinishInflate()V',
 'Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;->onFinishInflate()V',
 'Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;->updateNotificationIconAreaInnnerParent()V')
  AND a.field_name IN ('mClock', 'mMiuiClock', 'mCutoutSpace', 'mSystemIconArea', 'mStatusBarLeftContainer',
                       'mDripStatusBarLeftStatusIconArea', 'mDripStatusBarNotificationIconArea', 'mCurrentStatusBarType')
ORDER BY d.source_path, d.entry_name, a.method, a.field;

-- SystemUI: check the native matrix and listener type before testing themed layouts.
SELECT field_descriptor FROM class_fields
WHERE (class_descriptor = 'Lcom/android/keyguard/KeyguardPINView;' AND field_name = 'mViews')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/policy/MiuiStatusBarClockController;'
       AND field_name = 'mClockListeners');

-- Keep framework defaults separate from the service calls and from remembered windows.
SELECT DISTINCT method, field FROM method_field_accesses
WHERE method_class = 'Landroid/util/MiuiMultiWindowAdapter;'
  AND method_name IN ('getFreeformBlackList', 'getFreeformBlackListFromCloud')
  AND field_name = 'FREEFORM_BLACK_LIST'
ORDER BY method, field;

-- miui-services references do not establish definitions in miui-framework.
SELECT descriptor, method_kind FROM methods
WHERE (class_descriptor = 'Landroid/util/MiuiMultiWindowAdapter;'
       AND name IN ('getFreeformBlackList', 'setFreeformBlackList', 'getFreeformBlackListFromCloud',
                    'getStartFromFreeformBlackListFromCloud', 'getListFromCloudData'))
   OR (class_descriptor = 'Landroid/util/MiuiMultiWindowUtils;'
       AND name IN ('isForceResizeable', 'isPkgMainActivityResizeable'))
ORDER BY descriptor;
